/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.fightsystem.ai.crew;

import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.ai.nav.Stand;
import de.steamwar.fightsystem.states.FightState;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Does the {@link Job}s of a station one at a time. Hands out their actions and gives up jobs which do not work anymore.
 */
@RequiredArgsConstructor
public class StationRun implements Task.Source {

    private static final Logger LOGGER = Logger.getLogger("CrewAI");

    private static final int MAX_ATTEMPTS = 3;
    /** How many slices of a box a bot may be ahead of the others, so that they still get to theirs */
    private static final int MAX_LEAD = 1;
    /** How often in a row the TNT may stay in the cannon until the mode is given up */
    private static final int MAX_MISFIRES = 2;
    /** How long a cannon belongs to a player after the last thing they did to it */
    private static final int PLAYER_TICKS = 600;
    /** How much earlier bots begin with something scheduled, to be there in time */
    private static final int LEAD_TICKS = 60;
    /** How long a bot still counts after it began with its last task, and nobody else loads its box of TNT */
    private static final int SHARE_TICKS = 60;
    /** When to look again whether a requirement is fulfilled */
    private static final int REQUIRE_TICKS = 200;
    /** The same if there is nothing else to do at the station */
    private static final int ONLY_REQUIRE_TICKS = 40;

    @Getter
    private final List<Job> jobs;
    private final Random random;
    /** Tells whether a shot is worth it, others are never done */
    private final Predicate<Job> useful;
    private final ShotLimits limits;

    private boolean abandoned = false;
    /** Not working anymore, unless somebody repairs the station */
    private final Set<Job> broken = new HashSet<>();
    /** Shots of the bots since the TNT has left the cannon the last time */
    private final Map<Job, Integer> misfires = new HashMap<>();
    /** States of the blocks the bots changed */
    private final Map<Cell, String> settings = new HashMap<>();

    /** Everything next to the TNT of any mode */
    @Getter(lazy = true)
    private final Set<Cell> walls = jobs.stream().flatMap(job -> job.cells(Action.Kind.PLACE_TNT).stream()).flatMap(Cell::neighbours).collect(Collectors.toSet());

    /** Every block used by any mode */
    @Getter(lazy = true)
    private final Set<Cell> used = actions().flatMap(Action::cells).collect(Collectors.toSet());

    /** Corners of the box around everything the bots place or click for any mode */
    @Getter(value = AccessLevel.PRIVATE, lazy = true)
    private final Cell lowest = touched().reduce((a, b) -> new Cell(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()))).orElseThrow();
    @Getter(value = AccessLevel.PRIVATE, lazy = true)
    private final Cell highest = touched().reduce((a, b) -> new Cell(Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()))).orElseThrow();

    @Getter(value = AccessLevel.PRIVATE, lazy = true)
    private final Set<Cell> triggers = jobs.stream().flatMap(job -> job.cells(Action.Kind.TRIGGER).stream()).collect(Collectors.toSet());

    /** TNT the bots know to be in the cannon */
    @Getter
    private final Set<Cell> loaded = new LinkedHashSet<>();
    /** How often the bots began with a mode */
    @Getter
    private int runs = 0;
    /** Whether the bots have already taken out what was in the way of the rest */
    private boolean reloaded = false;
    /** Mode the cannon is loaded with, null if unknown */
    private Job loadedWith = null;
    private boolean canUnload = true;

    /** Nobody looked yet whether its TNT has left the cannon, null if there is no such shot */
    private Job fired = null;
    private long firedAt = 0;
    /** TNT of the last shot somebody looked for while checking it */
    private final Set<Cell> gone = new HashSet<>();
    private final Set<Cell> remaining = new HashSet<>();

    /** What is still to be done after the last shot, null if there is nothing */
    private Job cleanup = null;
    /** With what to begin the fight, null if nobody has chosen yet */
    private Job opening = null;
    /** Settings of the first shot, null if they were not started before the fight */
    private Job preparation = null;
    private boolean opened = false;
    /** End of the timeout of the cannon */
    private long readyAt = 0;
    /** When the requirements of jobs were not fulfilled */
    private final Map<Job, Long> postponed = new HashMap<>();
    /** Mode whose TNT did not leave and which is fired again, null if there is none */
    private Job retry = null;

    @Getter
    private Job job;
    /** Those of the job, and unloading if it is necessary */
    private List<Job.Step> steps = List.of();
    private int step;
    /** Of the blocks placed for the job, null if nobody thought about it yet */
    private LoadOrder order = null;
    private int round = 0;
    /** Beginning of the phase */
    private long begin = Long.MAX_VALUE;
    private long notBefore = 0;
    private long reservedUntil = 0;

    private final List<Task> open = new ArrayList<>();
    private final Set<Task> claimed = new HashSet<>();
    /** Those of the next step, bots already get ready for them while others finish the current one */
    private final Set<Task> upcoming = new HashSet<>();
    private final Map<Cell, Integer> attempts = new HashMap<>();
    /** Settings of this run which can only be reached while standing on the TNT of certain chambers */
    private final Map<Cell, Set<TntBoxes.Box>> elevated = new HashMap<>();
    /** Which of the blocks to place touch each other */
    private TntBoxes boxes;
    /** Boxes of the blocks to place, or parts of them. Every bot works on its own one */
    private final Map<Cell, Integer> groups = new HashMap<>();
    /** TNT the bots leave to those they were in the way of */
    private final Map<Object, GivenWay> givenWays = new HashMap<>();
    /** Those which more than one bot loads */
    private final Set<TntBoxes.Box> split = new HashSet<>();
    /** Those in which nobody gets past a finished strip */
    private final Set<TntBoxes.Box> narrow = new HashSet<>();
    /** What the bots here work on */
    private final Map<Object, Share> shares = new HashMap<>();
    private final Map<Job, Integer> capacities = new HashMap<>();
    /** Failed attempts since something was placed the last time */
    private int failures = 0;
    /** How often bots could not go on with a block, which was not its fault */
    private final Map<Cell, Integer> releases = new HashMap<>();

    @Override
    public String toString() {
        return jobs.getFirst().station();
    }

    public FightState getPhase() {
        return jobs.getFirst().phase();
    }

    /**
     * Has to be called at the beginning of the phase, calling it again changes nothing.
     */
    public void start(long now) {
        begin = Math.min(begin, now);
    }

    public boolean isFinished() {
        return jobs.stream().allMatch(job -> isEnded(job) || broken.contains(job));
    }

    /**
     * @return whether the job is done often enough, or the station cannot be used anymore
     */
    private boolean isEnded(Job candidate) {
        return abandoned || limits.isReached(candidate);
    }

    /**
     * @param counter of the job, see {@link Job#counter()}
     * @return whether the bots are working on such a shot, or nobody has checked it yet
     */
    boolean isUnderway(Object counter) {
        Job current = job != null && jobs.contains(job) ? job : fired;
        return current != null && current.counter().equals(counter);
    }

    /**
     * @return everything done to its blocks
     */
    public Stream<Action> actions() {
        return jobs.stream().flatMap(job -> Stream.concat(job.actions(), job.cleanup().actions()));
    }

    private Stream<Cell> touched() {
        List<Action> touching = actions().filter(action -> !action.isLook()).toList();
        return (touching.isEmpty() ? actions() : touching.stream()).map(Action::cell);
    }

    /**
     * @return false while a shot is on its way out, or if the station will not be used anymore anyway
     */
    public boolean isRepairable(long now) {
        return (fired == null || now >= notBefore) && !jobs.stream().allMatch(job -> isUsedUp(job, now));
    }

    /**
     * A block against which the TNT is placed is missing, so the whole cannon is given up.
     */
    public void destroyed(Cell wall) {
        if (broken.containsAll(jobs)) return;

        broken.addAll(jobs);
        retry = null;
        abandon();
        LOGGER.info(() -> "Bots gave up " + this + ": the block at " + wall + " next to the TNT is gone");
    }

    /**
     * @return whether any mode has to click the block
     */
    boolean isTrigger(Cell cell) {
        return getTriggers().contains(cell);
    }

    /**
     * Only the modes using it are given up.
     */
    void triggerDestroyed(Cell trigger) {
        List<Job> affected = jobs.stream().filter(candidate -> !broken.contains(candidate) && candidate.cells(Action.Kind.TRIGGER).contains(trigger)).toList();
        if (affected.isEmpty()) return;

        broken.addAll(affected);
        if (affected.contains(retry)) retry = null;
        if (affected.contains(job)) abandon();
        LOGGER.info(() -> "Bots gave up " + this + " / " + affected.stream().map(Job::name).collect(Collectors.joining(", ")) + ": the trigger at " + trigger + " is gone");
    }

    /**
     * Everything which did not work gets another chance.
     */
    public void repaired() {
        broken.clear();
        misfires.clear();
        attempts.clear();
    }

    public boolean inProgress() {
        return job != null;
    }

    /**
     * @return whether the only thing missing is a bot with TNT
     */
    public boolean needsTnt() {
        return available(false, claimed.isEmpty()).isEmpty() && !available(true, claimed.isEmpty()).isEmpty();
    }

    /**
     * @return the current or next job, empty if there is nothing to do at the moment
     */
    public Optional<Job> next(long now) {
        return job != null ? Optional.of(job) : candidates(now).stream().findFirst();
    }

    /**
     * @return what will be done first in the fight, a random one of the most urgent. Empty if this is no cannon or it is not worth it
     */
    public Optional<Job> opening() {
        if (opening == null && getPhase() == FightState.RUNNING) {
            List<Job> shuffled = new ArrayList<>(jobs);
            Collections.shuffle(shuffled, random);
            opening = shuffled.stream().filter(useful).min(Job.OPENING).orElse(null);
        }
        return Optional.ofNullable(opening);
    }

    /**
     * @return whether its phase has begun
     */
    public boolean isStarted() {
        return begin != Long.MAX_VALUE;
    }

    /**
     * @return those of the jobs with the highest priority which need the fewest changes, empty if none can be started now
     */
    private List<Job> candidates(long now) {
        if (now < begin || now < notBefore || now < reservedUntil) return List.of();

        if (fired != null) return List.of(checking(now));
        if (cleanup != null) return List.of(cleanup);
        if (jobs.stream().allMatch(over -> isOver(over, now))) return loaded.isEmpty() || !canUnload ? List.of() : List.of(unloading());
        if (now < readyAt) return List.of();
        // Everything is already set for it
        if (retry != null && isPossible(retry, now, 0)) return List.of(retry);

        List<Job> possible = possible(now, REQUIRE_TICKS);
        if (possible.isEmpty()) possible = possible(now, ONLY_REQUIRE_TICKS);
        List<Job> changed = possible.stream().filter(candidate -> !limits.isRepeated(candidate, this)).toList();
        List<Job> urgent = lowest(changed.isEmpty() ? possible : changed, candidate -> -candidate.priority());
        return !opened && loaded.isEmpty() && urgent.contains(opening) ? List.of(opening) : lowest(urgent, this::changes);
    }

    /**
     * @param pause how long not to try jobs again whose requirements were not fulfilled
     */
    private List<Job> possible(long now, int pause) {
        // A cannon which cannot be unloaded can only be loaded further
        return jobs.stream().filter(candidate -> isPossible(candidate, now, pause) && (canUnload || unneeded(candidate).isEmpty())).toList();
    }

    /**
     * @return whether the job will not be done again as long as nothing is repaired
     */
    private boolean isOver(Job candidate, long now) {
        return broken.contains(candidate) || isUsedUp(candidate, now);
    }

    private boolean isUsedUp(Job candidate, long now) {
        return isEnded(candidate) || now > begin + candidate.end() || !useful.test(candidate);
    }

    private boolean isPossible(Job candidate, long now, int pause) {
        return !isOver(candidate, now)
                && !limits.isReserved(candidate, this)
                && now >= begin + candidate.start()
                && (!postponed.containsKey(candidate) || now >= postponed.get(candidate) + pause);
    }

    private static List<Job> lowest(List<Job> jobs, ToLongFunction<Job> value) {
        long lowest = jobs.stream().mapToLong(value).min().orElse(0);
        return jobs.stream().filter(candidate -> value.applyAsLong(candidate) == lowest).toList();
    }

    /**
     * @return loaded TNT which has to be removed before the job, all of it if changing the settings is dangerous
     */
    private List<Cell> unneeded(Job candidate) {
        if ((candidate.dangerous() || isLoadedDangerously()) && (loadedWith == null || !candidate.hasSameSettings(loadedWith))) return List.copyOf(loaded);

        if (loaded.isEmpty()) return List.of();

        Set<Cell> needed = Set.copyOf(candidate.cells(Action.Kind.PLACE_TNT));
        return loaded.stream().filter(cell -> !needed.contains(cell)).toList();
    }

    private boolean isLoadedDangerously() {
        return loadedWith != null && loadedWith.dangerous();
    }

    /**
     * @return how many blocks have to be placed, removed or set until the job can be triggered
     */
    private long changes(Job candidate) {
        List<Cell> unneeded = unneeded(candidate);
        return unneeded.size() + candidate.actions()
                .filter(action -> !action.isLook() && (action.kind() != Action.Kind.TRIGGER || action.until() != null))
                .filter(action -> !isDone(action, unneeded))
                .count();
    }

    private boolean isDone(Action action, List<Cell> unneeded) {
        return switch (action.kind()) {
            case PLACE_TNT -> loaded.contains(action.cell()) && !unneeded.contains(action.cell());
            case CHANGE -> action.state().equals(settings.get(action.cell()));
            case TRIGGER -> action.until().state().equals(settings.get(action.until().cell()));
            default -> false;
        };
    }

    /**
     * Looks at the TNT of the last shot, one after another. As urgent as the next shot as soon as that is possible.
     */
    private Job checking(long now) {
        int priority = fired.checkPriority();
        if (fired.cannonTimeout() != Job.NEVER && now >= firedAt + fired.cannonTimeout()) {
            priority = Math.max(priority, jobs.stream().filter(next -> !isOver(next, now)).mapToInt(Job::priority).max().orElse(priority));
        }
        List<Job.Step> looks = loaded.stream().map(cell -> Job.Step.of(Action.Kind.CHECK, List.of(cell))).toList();
        return only("Check", priority, looks);
    }

    /**
     * Nothing works anymore, but the TNT would make every hit worse.
     */
    private Job unloading() {
        return only("Unload", -Integer.MAX_VALUE, List.of(Job.Step.of(Action.Kind.UNLOAD, loaded)));
    }

    private Job only(String name, int priority, List<Job.Step> steps) {
        return Job.builder().station(jobs.getFirst().station()).name(name).phase(getPhase()).priority(priority).steps(steps).build();
    }

    /**
     * @param worker the asking bot
     * @param near position of the asking bot
     * @param hasTnt whether the asking bot carries TNT
     * @param orders finds out in which order the blocks of a job should be placed
     * @return a task now reserved for the asking bot or null if there is nothing it could do
     */
    public Task claim(long now, Object worker, Cell near, boolean hasTnt, Function<Job, LoadOrder> orders) {
        if (job == null && !begin(now)) return null;
        if (now < notBefore - LEAD_TICKS) return null;

        if (order == null && Stream.concat(open.stream(), next().stream()).anyMatch(t -> t.action().isPlacing())) {
            order = orders.apply(job);
            // Still planned
            if (order == null) return null;
            List<Cell> cells = steps.stream().flatMap(next -> next.actions().stream()).filter(Action::isPlacing).map(Action::cell).toList();
            // As good as possible without knowing from where the cannon is triggered
            boxes = new TntBoxes(cells, getStart() != null ? getStart() : new Stand(job.trigger().orElse(near), near.y()), order.getRoofed());
            groups.clear();
            split.clear();
            cells.forEach(cell -> groups.put(cell, boxes.get(cell).id()));
            narrow.clear();
            cells.stream().map(boxes::get).distinct().filter(this::isNarrow).forEach(narrow::add);
        }

        Integer own = shares.containsKey(worker) ? shares.get(worker).group() : null;
        Set<Integer> others = others(worker, now).map(Share::group).filter(Objects::nonNull).collect(Collectors.toSet());
        boolean alone = others.isEmpty() && claimed.isEmpty() && upcoming.isEmpty();
        if (alone && !split.isEmpty()) {
            groups.replaceAll((cell, group) -> boxes.get(cell).id());
            split.clear();
        }
        if (hasTnt && open.stream().filter(next -> !isHiding(next)).allMatch(next -> next.action().isPlacing() && others.contains(group(next)))) split();
        List<Task> available = available(hasTnt, alone);
        Task task = available.stream()
                .filter(next -> !isTaken(next, others) && (others.isEmpty() || !hasGivenWay(worker, next.cell(), now)))
                .min(nextFor(near, available, own, others))
                .orElse(null);
        if (task != null) {
            // Whoever sets something in between goes on with its own chamber afterwards
            Integer group = own;
            if (task.action().isPlacing()) group = group(task);
            shares.put(worker, new Share(task, group, near, now + SHARE_TICKS));
            if (open.remove(task)) {
                claimed.add(task);
            } else {
                upcoming.add(task);
            }
        }
        return task;
    }

    /**
     * The bot stands where somebody else wants to place TNT, so it goes on with something else.
     */
    void giveWay(Object worker, Cell cell, long now) {
        givenWays.put(worker, new GivenWay(cell, now + SHARE_TICKS));
    }

    /**
     * The bot cannot get away, so it has to place the TNT below itself.
     */
    void cannotGiveWay(Object worker) {
        givenWays.remove(worker);
    }

    boolean hasGivenWay(Object worker, Cell cell, long now) {
        GivenWay given = givenWays.get(worker);
        return given != null && now <= given.until() && given.cell().equals(cell);
    }

    /**
     * @return whether as many others as can load the current mode at the same time already work here
     */
    boolean isFull(Object worker, long now) {
        return job != null && others(worker, now).count() >= capacity(job);
    }

    /**
     * @return how many bots can load the job without getting in the way of each other
     */
    int capacity(Job of) {
        return capacities.computeIfAbsent(of, key -> {
            List<Cell> tnt = key.cells(Action.Kind.PLACE_TNT);
            return tnt.isEmpty() ? Job.UNLIMITED : new TntBoxes(tnt, new Stand(tnt.getFirst(), 0), Set.of()).capacity();
        });
    }

    private Stream<Share> others(Object worker, long now) {
        shares.values().removeIf(share -> now > share.until() && !claimed.contains(share.task()) && !upcoming.contains(share.task()));
        return shares.entrySet().stream().filter(share -> !share.getKey().equals(worker)).map(Map.Entry::getValue);
    }

    /**
     * The bot does something else, so nobody has to leave its part to it.
     */
    void leave(Object worker) {
        shares.remove(worker);
    }

    /**
     * Somebody else does the last task of the bot.
     */
    void passOn(Object worker, Object other) {
        shares.put(other, shares.remove(worker));
    }

    /**
     * Cuts the biggest part of a box in two along the axis with the bigger slices, so that another bot can work next to the one
     * already there.
     */
    private void split() {
        List<Cell> part = open.stream().filter(task -> !isHiding(task)).map(Task::cell)
                .collect(Collectors.groupingBy(groups::get)).values().stream()
                .filter(cells -> cells.size() >= TntBoxes.MIN_SPLIT && cells.stream().map(boxes.get(cells.getFirst())::slice).distinct().count() > 1)
                .max(Comparator.comparingInt(List::size))
                .orElse(List.of());
        if (part.isEmpty() || !attempts.isEmpty()) return;

        int group = groups.get(part.getFirst());
        TntBoxes.Box box = boxes.get(part.getFirst());
        int[] sorted = part.stream().mapToInt(box::slice).sorted().toArray();
        int middle = Arrays.stream(sorted).filter(slice -> slice > sorted[0] && slice >= sorted[sorted.length / 2]).findFirst().orElseThrow();
        // The one who is already there stays on its side
        boolean upper = shares.values().stream().noneMatch(share -> Objects.equals(share.group(), group) && box.slice(share.place()) >= middle);
        int other = Collections.max(groups.values()) + 1;
        split.add(box);
        // Also what somebody is about to place there, the rest of that side has to wait for it
        pending().map(Task::cell)
                .filter(cell -> Objects.equals(groups.get(cell), group) && box.slice(cell) >= middle == upper)
                .toList()
                .forEach(cell -> groups.put(cell, other));
    }

    /**
     * Nobody gets to the setting of the task yet, so the TNT below the feet in the nearest chamber is loaded first. All other
     * chambers are loaded as usual, and one more is tried if that was not enough.
     *
     * @return false if that would not help
     */
    boolean loadFirst(Task task) {
        if (!task.action().isSetting() || !claimed.contains(task)) return false;

        Cell nearest = pending().filter(this::isBelow).map(Task::cell).min(Comparator.comparingDouble(task.cell()::distanceSquared)).orElse(null);
        if (nearest == null) return false;

        elevated.computeIfAbsent(task.cell(), key -> new HashSet<>()).add(boxes.get(nearest));
        shares.values().removeIf(share -> share.task().equals(task));
        putBack(task);
        return true;
    }

    /**
     * Nobody gets to the setting of the task because of loaded TNT, for example of another mode. Only what has to be is taken
     * out, beginning with what is placed last, and nothing is placed again before all settings are done.
     *
     * @param reachable whether the bot gets to a block without certain TNT
     * @return false if that would not help
     */
    boolean unloadFirst(Task task, BiPredicate<Cell, Set<Cell>> reachable, long now) {
        if (!task.action().isSetting() || !claimed.contains(task) || !jobs.contains(job) || reloaded || !canUnload) return false;
        if (!reachable.test(task.cell(), loaded) || reachable.test(task.cell(), Set.of())) return false;

        List<Cell> tnt = loaded.stream().sorted(Comparator.comparingInt(cell -> order == null ? 0 : order.layer(cell))).toList();
        List<Action> settings = pending().map(Task::action).filter(action -> action.isSetting() && reachable.test(action.cell(), loaded)).toList();
        int amount = tnt.size();
        for (int enough = 0; amount - enough > 1; ) {
            int middle = (enough + amount) / 2;
            Set<Cell> removed = Set.copyOf(tnt.subList(0, middle));
            if (settings.stream().allMatch(setting -> reachable.test(setting.cell(), removed))) {
                amount = middle;
            } else {
                enough = middle;
            }
        }
        reloaded = true;
        steps.addAll(step, List.of(Job.Step.of(Action.Kind.UNLOAD, tnt.subList(0, amount)), new Job.Step(0, settings)));
        enter(step, now);
        return true;
    }

    /**
     * @return whether the TNT would close the way to what is still missing in another chamber
     */
    private boolean isHiding(Task task) {
        if (order == null || !task.action().isPlacing()) return false;

        Set<Cell> hidden = order.getHidden(task.cell());
        return !hidden.isEmpty() && pending().map(Task::cell).anyMatch(cell -> hidden.contains(cell) && order.layer(cell) > order.layer(task.cell()));
    }

    /**
     * The TNT below the feet, then the settings only reachable from there, and then the rest which would be in the way. Also
     * nothing which would be in the way of another chamber.
     */
    private boolean isTooEarly(Task task) {
        if (isHiding(task)) return true;

        Set<TntBoxes.Box> floors = task.action().isSetting() ? elevated.get(task.cell()) : null;
        if (floors != null) return pending().anyMatch(other -> isBelow(other) && floors.contains(boxes.get(other.cell())));
        if (elevated.isEmpty() || !task.action().isPlacing() || isBelow(task)) return false;

        TntBoxes.Box box = boxes.get(task.cell());
        return pending().anyMatch(other -> other.action().isSetting() && elevated.getOrDefault(other.cell(), Set.of()).contains(box));
    }

    private Stream<Task> pending() {
        return Stream.concat(open.stream(), claimed.stream());
    }

    private boolean isBelow(Task task) {
        return task.action().isPlacing() && getStart() != null && boxes.isBelow(task.cell());
    }

    /**
     * Several bots at the same place are only in the way of each other. If there is just one, or something failed, everybody may try it.
     */
    private boolean isTaken(Task task, Set<Integer> others) {
        return task.action().isPlacing() && attempts.isEmpty() && groups.values().stream().distinct().count() > 1
                && (others.contains(group(task)) || isClosing(task));
    }

    /**
     * @return whether the TNT would close the way to what is still missing further away in the next slice of the box
     */
    private boolean isClosing(Task task) {
        Cell cell = task.cell();
        if (getStart() == null || boxes.isBelow(cell)) return false;

        TntBoxes.Box box = boxes.get(cell);
        // Nobody can get past a strip there, so all of them grow together
        boolean together = narrow.contains(box);
        if (!together && claimed.isEmpty()) return false;

        int depth = boxes.depth(cell);
        return Stream.concat(open.stream(), claimed.stream())
                .filter(other -> group(other) != group(task) && box.cells().contains(other.cell()))
                .anyMatch(other -> boxes.depth(other.cell()) > depth + (together ? 0 : MAX_LEAD) || (together && isBehind(other.cell(), cell)));
    }

    /**
     * @return whether TNT next to each other cannot be placed at the same time, because the way to one goes past the other
     */
    private boolean isBehind(Cell other, Cell cell) {
        LoadOrder shared = order.getShared();
        return other.y() == cell.y() && !boxes.isBelow(cell) && boxes.depth(other) == boxes.depth(cell) && shared.layer(other) > shared.layer(cell);
    }

    /**
     * @return whether a strip of the chamber blocks the way to the next one, because it hangs from the ceiling or the chamber is
     *         entered from the side
     */
    private boolean isNarrow(TntBoxes.Box box) {
        return boxes.isHanging(box) || box.cells().stream().anyMatch(cell -> box.cells().stream().anyMatch(other -> isBehind(other, cell)));
    }

    /**
     * Loaded TNT could be in the way of everything else, so it comes last: below the feet away from the trigger, and then back towards it.
     */
    private Comparator<Task> nextFor(Cell bot, List<Task> available, Integer own, Set<Integer> others) {
        Map<Integer, Double> distances = available.stream().collect(Collectors.toMap(this::group, task -> task.cell().distanceSquared(bot), Math::min));
        Comparator<Cell> columns = boxes == null ? null : boxes.order(!split.isEmpty());
        return Comparator.<Task, Boolean>comparing(task -> task.action().isPlacing())
                .thenComparing(task -> attempts.getOrDefault(task.cell(), 0))
                .thenComparing(task -> releases.getOrDefault(task.cell(), 0))
                // Everybody finishes their own box as long as there are enough of them
                .thenComparing(task -> task.action().isPlacing() && !others.isEmpty() && !Objects.equals(group(task), own))
                .thenComparing(task -> task.action().isPlacing() && !others.isEmpty() ? distances.get(group(task)) : 0)
                .thenComparing((first, second) -> first.action().isPlacing() && second.action().isPlacing() ? columns.compare(first.cell(), second.cell()) : 0)
                .thenComparing(task -> task.cell().distanceSquared(bot));
    }

    /**
     * @param alone whether nobody else works here, somebody alone does everything in the best order
     * @return what can be done next without getting in the way of the rest, or what somebody can get ready for meanwhile
     */
    private List<Task> available(boolean hasTnt, boolean alone) {
        List<Task> tasks = (open.isEmpty() ? next() : open).stream().filter(task -> !isTooEarly(task)).toList();
        // Nobody gets ready next to the last blocks of a cannon firing on its own
        Stream<Task> dangerous = dangerZone().isEmpty() ? Stream.empty() : claimed.stream();
        ToIntFunction<Task> group = task -> alone ? 0 : group(task);
        Map<Integer, Integer> layers = Stream.concat(tasks.stream(), dangerous)
                .filter(task -> task.action().isPlacing())
                .collect(Collectors.toMap(group::applyAsInt, this::layer, Math::max));
        List<Task> next = tasks.stream()
                .filter(task -> hasTnt || task.kind() != Action.Kind.PLACE_TNT)
                .filter(task -> !task.action().isPlacing() || layer(task) == layers.get(group.applyAsInt(task)))
                .toList();
        LoadOrder known = order == null ? LoadOrder.ANY : order;
        Set<Cell> earlier = claimed.stream().filter(task -> task.action().isPlacing() && layer(task) > layers.getOrDefault(group.applyAsInt(task), 0)).map(Task::cell).collect(Collectors.toSet());
        boolean loose = next.stream().anyMatch(task -> task.action().isPlacing() && !known.isHeld(task.cell(), cell -> false));
        if (loose) earlier.addAll(getPlaced());
        List<Task> held = next.stream().filter(task -> !task.action().isPlacing() || known.isHeld(task.cell(), earlier::contains)).toList();
        // If nobody is about to place something to hold them, trying shows what is wrong
        return held.isEmpty() && claimed.stream().noneMatch(task -> task.action().isPlacing()) ? next : held;
    }

    /**
     * @return the same number for all blocks touching each other. Also for the others after something failed, then the best
     *         order is more important than being fast
     */
    private int group(Task task) {
        return attempts.isEmpty() ? groups.getOrDefault(task.cell(), 0) : 0;
    }

    /**
     * @return the one for several bots as long as they work next to each other in the box of the block. After something failed
     *         all boxes are loaded as one, then it has to be the same for all of them
     */
    private LoadOrder order(Cell cell) {
        boolean shared = attempts.isEmpty() ? split.contains(boxes.get(cell)) : !split.isEmpty();
        return shared ? order.getShared() : order;
    }

    private int layer(Task task) {
        return order == null ? 0 : order(task.cell()).layer(task.cell());
    }

    /**
     * @return what nobody gets ready for yet in the next step, empty if it has to begin first or the cannon is about to fire
     */
    private List<Task> next() {
        if (!open.isEmpty() || claimed.isEmpty() || !(jobs.contains(job) || job == preparation) || step + 1 >= steps.size()) return List.of();
        if (isFiring(step) || isFiring(step + 1)) return List.of();

        return steps.get(step + 1).actions().stream()
                .filter(action -> !action.isLook())
                .map(action -> new Task(this, action, round + 1))
                .filter(task -> !upcoming.contains(task))
                .toList();
    }

    /**
     * @return whether the cannon already fires, but only does the rest if it is triggered again
     */
    boolean isTriggeredAgain() {
        return job != null && contains(Action.Kind.TRIGGER, steps.subList(0, step)) && contains(Action.Kind.TRIGGER, steps.subList(step, steps.size()));
    }

    /**
     * @return whether the cannon fires with the step, those without a trigger do that with the last block
     */
    private boolean isFiring(int step) {
        return step + 1 == steps.size() || contains(Action.Kind.TRIGGER, steps.subList(step, step + 1));
    }

    /**
     * @return whether the bot can only get ready for its task, because others have to finish something else first
     */
    boolean isAhead(Task task) {
        return upcoming.contains(task) || (task.action().isPlacing() && Stream.concat(open.stream(), claimed.stream()).anyMatch(other -> isEarlier(other, task)));
    }

    private boolean isEarlier(Task other, Task task) {
        return upcoming.contains(task) || (other.action().isPlacing() && group(other) == group(task) && layer(other) > layer(task) && !isTooEarly(other));
    }

    /**
     * @return whether somebody has left behind what has to be done before the task
     */
    boolean isSomethingLeftBefore(Task task, boolean hasTnt) {
        return open.stream().anyMatch(other -> (hasTnt || other.kind() != Action.Kind.PLACE_TNT) && isEarlier(other, task));
    }

    /**
     * @return where something is placed before the task, or by somebody else at the same time
     */
    Set<Cell> getPlacedMeanwhile(Task task) {
        return Stream.concat(open.stream(), claimed.stream())
                .filter(other -> other.action().isPlacing() && (isEarlier(other, task) || (claimed.contains(other) && !other.equals(task) && (layer(other) == layer(task) || group(other) != group(task)))))
                .map(Task::cell)
                .collect(Collectors.toSet());
    }

    /**
     * @return whether somebody already did not get there or could not do it
     */
    boolean isTriedAgain(Task task) {
        return attempts.containsKey(task.cell());
    }

    /**
     * The bot has only got ready for the task and does something else first.
     */
    void putBack(Task task) {
        if (!upcoming.remove(task) && claimed.remove(task)) open.add(task);
    }

    /**
     * @return TNT of the current job nobody has placed yet
     */
    public Set<Cell> getMissing() {
        if (job == null) return Set.of();

        Set<Cell> missing = new HashSet<>(job.cells(Action.Kind.PLACE_TNT));
        missing.removeAll(getPlaced());
        return missing;
    }

    /**
     * @return the TNT and blocks the bot is going to place, in the order it does that if nothing changes. Everything if nobody
     *         else is here, or if all of them follow the same order after a failure
     */
    List<Cell> getPlan(Object worker) {
        Share share = shares.get(worker);
        if (job == null || share == null || order == null) return List.of();

        boolean everything = shares.size() == 1 || !attempts.isEmpty();
        Predicate<Task> own = task -> task.action().isPlacing() && (everything || Objects.equals(group(task), share.group()));
        Set<Task> early = pending().filter(this::isTooEarly).collect(Collectors.toSet());
        // The one it is doing now comes first, and what would be in the way of others last
        Comparator<Task> next = Comparator.<Task, Boolean>comparing(task -> !task.equals(share.task()))
                .thenComparing(early::contains)
                .thenComparing(task -> -layer(task))
                .thenComparing(task -> attempts.getOrDefault(task.cell(), 0))
                .thenComparing(task -> releases.getOrDefault(task.cell(), 0))
                .thenComparing(Task::cell, boxes.order(!split.isEmpty()))
                .thenComparing(task -> task.cell().distanceSquared(share.place()));
        Stream<Task> current = pending().filter(task -> task.equals(share.task()) || !claimed.contains(task)).filter(own).sorted(next);
        Stream<Task> later = steps.subList(step + 1, steps.size()).stream()
                .flatMap(following -> following.actions().stream().map(action -> new Task(this, action, round)).filter(own).sorted(next));
        return Stream.concat(current, later).map(Task::cell).filter(cell -> !loaded.contains(cell)).distinct().toList();
    }

    /**
     * @return whether everything left has to wait until another chamber is loaded
     */
    boolean isWaitingForChamber() {
        return !open.isEmpty() && open.stream().allMatch(this::isHiding);
    }

    /**
     * @return the name of the current mode, null if there is none
     */
    String getMode() {
        return job == null ? null : job.name();
    }

    int getTotalTnt() {
        return job == null ? 0 : job.cells(Action.Kind.PLACE_TNT).size();
    }

    int getPlacedTnt() {
        return getTotalTnt() - getMissing().size();
    }

    /**
     * @return the trigger of the current job, empty if there is none
     */
    public Optional<Cell> getTrigger() {
        return Optional.ofNullable(job).flatMap(Job::trigger);
    }

    /**
     * @return where bots have to get back to, also while they only look after the last shot or unload it. Empty if there is no TNT
     */
    Optional<Cell> getExit() {
        return Stream.of(Optional.ofNullable(job), Optional.ofNullable(loadedWith), Optional.of(jobs.getFirst()))
                .flatMap(Optional::stream)
                .flatMap(candidate -> candidate.exit().stream())
                .findFirst();
    }

    /**
     * @return where to stand for the trigger of the current job, null if that is unknown
     */
    public Stand getStart() {
        return order == null ? null : order.getStart();
    }

    /**
     * @return how much is still to be done for the current job
     */
    int getRemaining() {
        if (job == null) return 0;

        Stream<Action> current = Stream.concat(open.stream(), claimed.stream()).map(Task::action);
        Stream<Action> later = steps.subList(step + 1, steps.size()).stream().flatMap(next -> next.actions().stream());
        return (int) Stream.concat(current, later).filter(action -> action.kind() != Action.Kind.PLACE_TNT || !loaded.contains(action.cell())).count();
    }

    /**
     * @return whether nobody had to leave the task to somebody else yet, otherwise bots could take it from each other forever
     */
    boolean isFresh(Task task) {
        return !attempts.containsKey(task.cell()) && !releases.containsKey(task.cell());
    }

    /**
     * @return all blocks which are already there, looked up for every single one that is placed
     */
    private Set<Cell> getPlaced() {
        if (job == null) return Set.copyOf(loaded);

        Set<Cell> placed = new HashSet<>();
        for (Job.Step done : steps.subList(0, step + 1)) {
            for (Action action : done.actions()) {
                if (action.isPlacing()) placed.add(action.cell());
            }
        }
        open.forEach(task -> placed.remove(task.cell()));
        claimed.forEach(task -> placed.remove(task.cell()));
        placed.addAll(loaded);
        return placed;
    }

    /**
     * @return whether there are better places for the task. If the bot does not get there, it can try it from anywhere.
     */
    public boolean isDiscouraged(Task task, Cell stand) {
        return order != null && task.action().isPlacing() && !attempts.containsKey(task.cell()) && !order(task.cell()).allows(task.cell(), stand);
    }

    private boolean begin(long now) {
        order = null;
        shares.clear();
        if (!isStarted()) return prepare(now);

        List<Job> candidates = candidates(now);
        if (candidates.isEmpty()) return false;

        job = candidates.get(random.nextInt(candidates.size()));
        steps = new ArrayList<>(job.steps());
        reloaded = false;
        elevated.clear();
        if (jobs.contains(job)) {
            // Not before it is certain that this mode can be used
            int first = 0;
            while (steps.get(first).actions().stream().allMatch(Action::isLook)) {
                first++;
            }
            List<Cell> unneeded = unneeded(job);
            if (!unneeded.isEmpty()) steps.add(first, Job.Step.of(Action.Kind.UNLOAD, unneeded));
        }
        enter(0, now);
        return true;
    }

    /**
     * Before the fight only the settings can be made, and only once.
     */
    private boolean prepare(long now) {
        if (preparation != null || opening().isEmpty()) return false;

        preparation = opening.preparation();
        if (preparation.steps().isEmpty()) return false;

        job = preparation;
        steps = job.steps();
        enter(0, now);
        return true;
    }

    private void enter(int step, long now) {
        Set<Task> ready = step == this.step + 1 ? Set.copyOf(upcoming) : Set.of();
        clear();
        if (step == 0) runs++;
        this.step = step;
        Job.Step next = steps.get(step);
        notBefore = now + next.delayTicks();
        for (Action action : next.actions()) {
            Task task = new Task(this, action, round);
            if (ready.contains(task)) {
                claimed.add(task);
            } else {
                open.add(task);
            }
        }
    }

    /**
     * Another mode may have needed the same TNT. With the rest around it nobody could reach it anymore, but everybody at the
     * cannon knows what is loaded. The last step fires the cannon, so the bots have to go there.
     *
     * @param present whether the TNT is really there
     * @return whether there was any
     */
    boolean skipLoaded(Predicate<Cell> present, long now) {
        if (job == null || step + 1 >= steps.size()) return false;
        if (!open.removeIf(task -> task.kind() == Action.Kind.PLACE_TNT && loaded.contains(task.cell()) && present.test(task.cell()))) return false;

        proceed(now);
        return true;
    }

    private void clear() {
        round++;
        open.clear();
        claimed.clear();
        upcoming.clear();
        attempts.clear();
        failures = 0;
        releases.clear();
    }

    /**
     * Stops the current job, what is already loaded stays.
     */
    void abandon() {
        clear();
        gone.clear();
        remaining.clear();
        job = null;
    }

    @Override
    public void report(Task task, Action.Outcome outcome, long now) {
        if (!claimed.remove(task)) return;

        if (task.kind() == Action.Kind.CHECK && (outcome != Action.Outcome.FAILED || hasLooked())) {
            looked(task.cell(), outcome, now);
            return;
        }
        if (outcome == Action.Outcome.FAILED) {
            // A mode whose requirement is not fulfilled makes way for the next one at once
            if (!isCondition(task) && task.kind() != Action.Kind.INSPECT && isWorthAnotherAttempt(task)) {
                open.add(task);
            } else {
                failed(task, now);
            }
            return;
        }

        if (task.action().isPlacing()) failures = 0;
        switch (task.kind()) {
            case PLACE_TNT -> {
                loaded.add(task.cell());
                loadedWith = job;
            }
            case UNLOAD -> loaded.remove(task.cell());
            case CHANGE -> settings.put(task.cell(), task.action().state());
            case TRIGGER -> {
                settings.remove(task.cell());
                // Every mode can have its own lamp, and another one may be lit now
                jobs.stream().flatMap(Job::actions)
                        .filter(action -> action.until() != null && action.cell().equals(task.cell()))
                        .forEach(action -> settings.remove(action.until().cell()));
                Action.Until until = task.action().until();
                if (until != null) settings.put(until.cell(), until.state());
            }
            default -> {
                // Nothing to remember
            }
        }
        proceed(now);
    }

    /**
     * As long as the others can still place something, that may change what is in the way or can be stood on.
     */
    private boolean isWorthAnotherAttempt(Task task) {
        failures++;
        return attempts.merge(task.cell(), 1, Integer::sum) < MAX_ATTEMPTS || (task.action().isPlacing() && failures < MAX_ATTEMPTS);
    }

    /**
     * @return whether the mode cannot be used at the moment if the task fails, everywhere else it is only skipped
     */
    private boolean isCondition(Task task) {
        return (task.kind() == Action.Kind.REQUIRE || task.action().until() != null) && getPhase() == FightState.RUNNING && job != cleanup;
    }

    private void failed(Task task, long now) {
        settings.remove(task.cell());
        boolean unload = task.kind() == Action.Kind.UNLOAD;
        if (task.kind() == Action.Kind.CHECK) {
            // Loading it again shows what is wrong
            checked(false);
        } else if (task.kind() == Action.Kind.INSPECT) {
            // The cannon may still contain the TNT of another mode
            broken.add(job);
            LOGGER.info(() -> "Bots gave up " + job.station() + " / " + job.name() + ": the trigger at " + task.cell() + " is gone");
            abandon();
        } else if (isCondition(task)) {
            postponed.put(job, now);
            retry = null;
            abandon();
        } else if (unload && isLoadedDangerously()) {
            // Better no shot than an explosion
            LOGGER.info(() -> "Bots cannot unload " + job.station() + ", it is left alone while it is loaded");
            canUnload = false;
            abandon();
        } else if (unload || job == cleanup || job == preparation || getPhase() != FightState.RUNNING) {
            // Everything else is still useful
            loaded.remove(task.cell());
            LOGGER.info(() -> "Bots skipped " + task.kind() + " at " + task.cell() + " in " + job.name());
            proceed(now);
        } else if (!reloaded && canUnload && !inTheWayOf(task).isEmpty()) {
            reloaded = true;
            steps.add(step, Job.Step.of(Action.Kind.UNLOAD, inTheWayOf(task)));
            enter(step, now);
        } else {
            giveUp(job, "could not " + task.kind() + " at " + task.cell());
        }
    }

    /**
     * @return what was placed before the TNT of the task although it should come later, for example because a bot left its half.
     *         Without it a single bot gets to the rest in any case
     */
    private List<Cell> inTheWayOf(Task task) {
        if (task.kind() != Action.Kind.PLACE_TNT || order == null) return List.of();

        return steps.get(step).actions().stream()
                .map(Action::cell)
                .filter(cell -> loaded.contains(cell) && order.layer(cell) < order.layer(task.cell()))
                .toList();
    }

    /**
     * Continues with the next step if the current one is complete.
     */
    private void proceed(long now) {
        if (!open.isEmpty() || !claimed.isEmpty()) return;

        if (step + 1 < steps.size()) {
            enter(step + 1, now);
            return;
        }
        Job done = job;
        if (done == cleanup) {
            cleanup = null;
            abandon();
            return;
        }
        abandon();
        if (done == preparation) return;

        misfires.merge(done, 1, Integer::sum);
        fire(done, now);
    }

    private void fire(Job shot, long now) {
        opened = true;
        fired = shot;
        firedAt = now;
        notBefore = now + shot.shotTimeout();
        // Somebody already saw it, or there never was any TNT
        if (loaded.isEmpty()) checked(false);
    }

    /**
     * @return whether somebody has already seen some of the places of the last shot, the others do not need a way of their own
     */
    public boolean hasLooked() {
        return !gone.isEmpty() || !remaining.isEmpty();
    }

    /**
     * A few TNT may stay in the cannon, the shot has only failed if most of it did not leave.
     */
    private void looked(Cell cell, Action.Outcome outcome, long now) {
        if (outcome == Action.Outcome.DONE) remaining.add(cell);
        if (outcome == Action.Outcome.UNNECESSARY) gone.add(cell);
        if (step + 1 < steps.size()) {
            enter(step + 1, now);
            return;
        }

        Job shot = fired;
        Set<Cell> left = Set.copyOf(remaining);
        loaded.removeAll(gone);
        checked(remaining.size() >= gone.size());
        if (loaded.isEmpty() && !left.isEmpty()) {
            // Other modes may have to remove it
            loaded.addAll(left);
            loadedWith = shot;
        }
    }

    /**
     * @param stillLoaded whether the TNT of the last shot is still in the cannon
     */
    private void checked(boolean stillLoaded) {
        Job shot = fired;
        abandon();
        if (!stillLoaded) {
            // Shots of players do not count
            if (misfires.remove(shot) != null) limits.count(shot, jobs);
            if (!shot.afterShot().isEmpty()) cleanup = shot.cleanup();
            rest(shot, firedAt);
            return;
        }

        fired = null;
        retry = shot;
        if (misfires.getOrDefault(shot, 0) >= MAX_MISFIRES) giveUp(shot, "the TNT did not leave the cannon");
    }

    /**
     * The cannon is empty, but may still have to move back.
     */
    private void rest(Job shot, long firedAt) {
        setEmpty();
        fired = null;
        if (shot.cannonTimeout() == Job.NEVER) abandoned = true;
        readyAt = firedAt + shot.cannonTimeout();
    }

    private void setEmpty() {
        loaded.clear();
        loadedWith = null;
        retry = null;
        canUnload = true;
    }

    private void giveUp(Job failed, String reason) {
        broken.add(failed);
        retry = null;
        loadedWith = failed;
        abandon();
        LOGGER.info(() -> "Bots gave up " + failed.station() + " / " + failed.name() + ": " + reason);
    }

    /**
     * @return the TNT positions of the loaded shot if a trigger or the last block is next
     */
    public List<Cell> dangerZone() {
        if (job == null || !hasTntUpTo(step - 1)) return List.of();
        if (step + 1 < steps.size() && !contains(Action.Kind.TRIGGER, steps.subList(step, step + 1))) return List.of();
        return job.cells(Action.Kind.PLACE_TNT);
    }

    /**
     * @return whether any mode of the cannon has something to do in the range of the ignited TNT
     */
    public boolean isNear(Collection<Cell> ignited, double range) {
        return ignited.stream().anyMatch(tnt -> tnt.distanceSquared(tnt.nearestIn(getLowest(), getHighest())) < range * range);
    }

    private boolean hasTntUpTo(int step) {
        return contains(Action.Kind.PLACE_TNT, steps.subList(0, step + 1));
    }

    /**
     * Clicking something until it is as wanted prepares the cannon and does not fire it.
     */
    private static boolean contains(Action.Kind kind, List<Job.Step> steps) {
        return steps.stream().flatMap(step -> step.actions().stream()).anyMatch(action -> action.kind() == kind && action.until() == null);
    }

    /**
     * A player placed TNT. If the bots are already loading they gladly accept the help, otherwise the cannon is left to the player.
     */
    public void loadedByPlayer(Cell cell, long now) {
        if (jobs.stream().noneMatch(j -> j.cells(Action.Kind.PLACE_TNT).contains(cell))) return;

        // There is only space for it if the last shot has left
        if (fired != null && loaded.contains(cell)) checked(false);
        // Would get in the way of the player
        cleanup = null;
        retry = null;
        loaded.add(cell);
        if (job != null && !hasTntUpTo(step)) abandon();
        if (job == null && loadedWith == null) {
            loadedWith = jobs.stream().filter(Job::dangerous).filter(j -> j.cells(Action.Kind.PLACE_TNT).contains(cell)).findFirst().orElse(null);
        }
        if (job == null) reservedUntil = now + PLAYER_TICKS;
    }

    public void unloadedByPlayer(Cell cell) {
        loaded.remove(cell);
        if (!loaded.isEmpty()) return;

        if (fired == null) {
            setEmpty();
        } else {
            checked(false);
        }
    }

    /**
     * A bot had to remove the TNT there, it has to be placed again before the shot.
     */
    public void takenOut(Cell cell, long now) {
        if (!loaded.contains(cell)) return;

        unloadedByPlayer(cell);
        if (job == null) return;

        for (int i = 0; i <= step; i++) {
            if (steps.get(i).actions().stream().noneMatch(action -> action.kind() == Action.Kind.PLACE_TNT && action.cell().equals(cell))) continue;

            enter(i, now);
            open.removeIf(task -> task.kind() == Action.Kind.PLACE_TNT && loaded.contains(task.cell()));
            return;
        }
    }

    /**
     * A bot saw the TNT there ignite, so nobody has to look whether the cannon is empty.
     */
    public void ignited(Cell cell, long now) {
        // Cannons firing on their own are loaded then, that can already happen while the TNT is placed
        if (job != null && jobs.contains(job) && job.trigger().isEmpty() && (loaded.contains(cell) || claimed.stream().anyMatch(task -> task.kind() == Action.Kind.PLACE_TNT && task.cell().equals(cell)))) {
            Job shot = job;
            setEmpty();
            abandon();
            misfires.merge(shot, 1, Integer::sum);
            fire(shot, now);
            return;
        }
        if (!loaded.contains(cell)) return;

        if (fired != null) {
            checked(false);
            return;
        }
        Job shot = Stream.concat(Stream.ofNullable(loadedWith), jobs.stream())
                .filter(candidate -> candidate.cells(Action.Kind.PLACE_TNT).contains(cell))
                .findFirst()
                .orElseThrow();
        setEmpty();
        // The bots are just firing it themselves
        if (job != null && (step + 1 == steps.size() || contains(Action.Kind.TRIGGER, steps.subList(0, step + 1)))) return;

        // It can also be a late shot of the bots
        if (job == null && now < reservedUntil) reservedUntil = now + PLAYER_TICKS;
        abandon();
        fire(shot, now);
    }

    @Override
    public boolean isWanted(Task task) {
        return claimed.contains(task) || upcoming.contains(task);
    }

    @Override
    public boolean isDue(long now) {
        return now >= notBefore;
    }

    @Override
    public void release(Task task) {
        shares.values().removeIf(share -> share.task().equals(task));
        upcoming.remove(task);
        if (!claimed.remove(task)) return;

        open.add(task);
        releases.merge(task.cell(), 1, Integer::sum);
    }

    /**
     * @param until when the bot may place it after all, the other one may be gone
     */
    private record GivenWay(Cell cell, long until) {
    }

    /**
     * @param task what the bot began with at last
     * @param group the TNT it works on, null if it does something else
     * @param place where it was at that time
     * @param until when others may take it if the bot does not go on
     */
    private record Share(Task task, Integer group, Cell place, long until) {
    }
}
