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

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.ai.nav.ArenaBlocks;
import de.steamwar.fightsystem.ai.nav.BlockShape;
import de.steamwar.fightsystem.ai.nav.BlockView;
import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.ai.nav.MachineMap;
import de.steamwar.fightsystem.ai.nav.Stand;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightPlayer;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.utils.DevWatchers;
import de.steamwar.fightsystem.utils.Region;
import lombok.Getter;
import net.md_5.bungee.api.ChatMessageType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Distributes the work on a machine between its bots. The bots tell each other what they did, but not what they see.
 * Players of the same team are not told what to do, the bots work around them.
 */
public class Crew {

    /** One after another, so that enough is left for the server */
    private static final Executor PLANNER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Crew planner");
        thread.setDaemon(true);
        return thread;
    });

    private static final int EVACUATION_TICKS = 40;
    /** The same for bots in the cannon */
    private static final int WALK_OFF_TICKS = 200;
    private static final int PLAYER_EVACUATION_TICKS = 200;
    private static final int CHEST_TICKS = 600;
    private static final double EVACUATION_DISTANCE = 3;
    /** How far the space below a cannon can go on beside the TNT */
    private static final int CANNON_WIDTH = 4;

    private final Random random = new Random();
    private final FightTeam team;
    private final Set<CrewAI> bots = new LinkedHashSet<>();

    @Getter
    private final Clipboard clipboard;
    @Getter
    private final MachineMap machine;
    private final List<Cell> posts;
    private final List<Cell> chests;
    /** When to look again into chests which were empty or out of reach */
    private final Map<Cell, Long> emptyChests = new HashMap<>();
    @Getter
    private final List<StationRun> stations;
    private final Gunners<CrewAI> gunners;
    @Getter
    private final Repairs repairs;
    private final Set<Cell> cannonTnt = new HashSet<>();
    /** In the cannons and where they shoot, building blocks would be in the way there */
    private final Set<Cell> cannonArea = new HashSet<>();
    /** The highest TNT in and next to every column of the cannons, bots should not walk around below it */
    private final Map<Cell, Integer> pits = new HashMap<>();
    /** Where bots choose the nearest one of */
    @Getter
    private final Set<Cell> destinations = new HashSet<>();
    /** Everything the recipe uses, nothing else may be done to these blocks */
    private final Set<Cell> operated = new HashSet<>();
    /** Triggers which are stepped on instead of clicked */
    private final Set<Cell> plates = new HashSet<>();
    /** Neither the machines nor the recorded flights change during the fight */
    private final Map<Job, Boolean> hits = new HashMap<>();
    private final Map<StationRun, Long> evacuations = new HashMap<>();
    private final Map<Job, Chamber> chambers = new IdentityHashMap<>();
    /** How to load, does not depend on the bot */
    private final Map<Job, CompletableFuture<LoadOrder>> orders = new IdentityHashMap<>();
    private boolean planned = false;
    /** Where the bots are waiting */
    private final Map<CrewAI, Cell> occupiedPosts = new HashMap<>();

    public Crew(FightTeam team, Clipboard clipboard, CrewRecipe recipe) {
        this.team = team;
        this.clipboard = clipboard;
        this.machine = new MachineMap(team.getExtendRegion(), ArenaBlocks.INSTANCE);

        UnaryOperator<Cell> transform = team.getFightSchematic().getTransform();
        this.posts = recipe.posts().stream().map(transform).toList();
        this.chests = recipe.chests().stream().map(transform).toList();
        operated.addAll(chests);

        Map<String, List<Job>> jobs = new LinkedHashMap<>();
        for (Job local : recipe.jobs()) {
            Job mapped = withoutOccupied(local.map(transform));
            // Some triggers only appear when the cannon is set
            Job job = mapped.phase() != FightState.RUNNING ? mapped : mapped.trigger().filter(cell -> !BlockHands.block(cell).isReplaceable()).map(mapped::inspecting).orElse(mapped);
            jobs.computeIfAbsent(job.station(), station -> new ArrayList<>()).add(job);
            job.area().stream().filter(this::isOnMachine).forEach(cannonArea::add);
            cannonTnt.addAll(job.cells(Action.Kind.PLACE_TNT));
            for (Job part : List.of(job, job.cleanup())) {
                part.actions().flatMap(Action::cells).forEach(operated::add);
                part.cells(Action.Kind.TRIGGER).stream().filter(cell -> BlockHands.isPlate(BlockHands.block(cell))).forEach(plates::add);
            }
        }
        for (Cell tnt : cannonTnt) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    pits.merge(new Cell(tnt.x() + x, 0, tnt.z() + z), tnt.y(), Math::max);
                }
            }
        }
        ShotLimits limits = new ShotLimits();
        this.stations = jobs.values().stream().map(station -> new StationRun(station, random, this::isUseful, limits)).toList();
        limits.watch(stations);
        this.gunners = new Gunners<>(stations, random);
        destinations.addAll(chests);
        stations.stream().filter(station -> station.getPhase() == FightState.RUNNING).flatMap(station -> station.getJobs().stream()).map(Gunners::place).forEach(destinations::add);
        this.repairs = new Repairs(stations.stream().filter(station -> station.getPhase() == FightState.RUNNING).toList());
        repairs.remember(this::isOnMachine);
    }

    /**
     * Mistakes in the recipe should not make the whole mode useless.
     */
    private static Job withoutOccupied(Job job) {
        List<Cell> cleared = job.cells(Action.Kind.PLACE_AIR);
        Set<Cell> occupied = job.cells(Action.Kind.PLACE_TNT).stream()
                .filter(cell -> BlockHands.isOccupied(BlockHands.block(cell)) && !cleared.contains(cell))
                .collect(Collectors.toSet());
        if (occupied.isEmpty() || occupied.containsAll(job.cells(Action.Kind.PLACE_TNT))) return job;

        occupied.forEach(cell -> FightSystem.getPlugin().getLogger().warning(() -> "Bots leave out the TNT of " + job.station() + " / " + job.name() + " at " + cell + ", there is " + BlockHands.block(cell).getType()));
        return job.withoutTnt(occupied);
    }

    /**
     * Only uses what everybody can see from outside, the size of the enemy machine. Unknown flights are always worth a try.
     */
    private boolean isUseful(Job job) {
        if (job.mayMiss() || job.flight().isEmpty()) return true;

        return hits.computeIfAbsent(job, unknown -> {
            Region enemy = Fight.getOpposite(team).getFightSchematic().getPasteBounds();
            boolean hit = job.crosses(cell -> enemy.inRegion(center(cell)));
            if (!hit) FightSystem.getPlugin().getLogger().info(() -> "Bots do not use " + job.station() + " / " + job.name() + ": it would miss the enemy machine");
            return hit;
        });
    }

    private static Location center(Cell cell) {
        return new Location(null, cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5);
    }

    public boolean isPlate(Cell cell) {
        return plates.contains(cell);
    }

    /**
     * @return whether a bot may open or build something there on its way without disturbing the machine
     */
    public boolean isChangeable(Cell cell) {
        if (!isOnMachine(cell) || operated.contains(cell)) return false;
        // Doors may be opened everywhere, but the blocks of the bots would get into the way of a shot or a piston
        return !cannonArea.contains(cell) || machine.get(cell).toggled() != null;
    }

    /**
     * @return whether a bot may place TNT there to get out of a cannon
     */
    public boolean isClimbable(Cell cell) {
        return isOnMachine(cell) && (!operated.contains(cell) || cannonTnt.contains(cell));
    }

    /**
     * @return whether it is in a cannon, or below it
     */
    boolean isInPit(Cell feet) {
        return feet.y() <= pits.getOrDefault(new Cell(feet.x(), 0, feet.z()), Integer.MIN_VALUE);
    }

    /**
     * @return whether somebody who fell down in a cannon could be there
     */
    boolean isBelowCannon(Cell feet) {
        return cannonTnt.stream().anyMatch(tnt -> tnt.y() >= feet.y() && Math.abs(tnt.x() - feet.x()) <= CANNON_WIDTH && Math.abs(tnt.z() - feet.z()) <= CANNON_WIDTH);
    }

    /**
     * @return where the others work or go to, those who have nothing to do are not in the way
     */
    Set<Cell> occupiedBy(CrewAI asking) {
        return bots.stream().filter(bot -> bot != asking && bot.getTask() != null).map(CrewAI::getDestination).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    boolean isAlone(CrewAI bot, StationRun station) {
        return bots.stream().noneMatch(other -> other != bot && gunners.own(other) == station);
    }

    /**
     * @return where to stand for the trigger the station uses now, null if that is not known yet
     */
    Stand start(StationRun station) {
        if (station.getStart() != null) return station.getStart();

        return station.getJobs().stream()
                .filter(job -> job.exit().equals(station.getExit()))
                .map(orders::get)
                .filter(order -> order != null && order.isDone())
                .map(order -> order.join().getStart())
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * @return whether somebody there is in the cannon when it fires, except for the only place to trigger it from
     */
    boolean isInside(StationRun station, Cell feet) {
        Job job = station.getJob();
        if (job == null || job.cells(Action.Kind.PLACE_TNT).isEmpty()) return false;
        if (!chambers.computeIfAbsent(job, loaded -> new Chamber(loaded.cells(Action.Kind.PLACE_TNT))).contains(feet)) return false;

        Stand start = start(station);
        return start == null || !start.feetCell().equals(feet);
    }

    /**
     * @return TNT the bot can still place at its cannon to get up
     */
    Set<Cell> missingTnt(CrewAI bot) {
        StationRun own = gunners.own(bot);
        return own == null || bot.getTnt() == 0 ? Set.of() : own.getMissing();
    }

    /**
     * @return whether the TNT there belongs into a cannon now
     */
    boolean isLoading(Cell cell) {
        return stations.stream().anyMatch(station -> station.getLoaded().contains(cell) || station.getMissing().contains(cell));
    }

    /**
     * TNT ignited there, which only matters if a bot sees it.
     */
    public void ignited(Cell cell, long now) {
        if (cannonTnt.contains(cell) && bots.stream().anyMatch(bot -> bot.sees(cell))) stations.forEach(station -> station.ignited(cell, now));
    }

    public boolean isCannonTnt(Cell cell) {
        return cannonTnt.contains(cell);
    }

    /**
     * @return where no cannon contains TNT anymore as far as the bots know
     */
    Set<Cell> emptyTnt() {
        Set<Cell> empty = new HashSet<>(cannonTnt);
        stations.forEach(station -> empty.removeAll(station.getLoaded()));
        return empty;
    }

    /**
     * A bot took TNT out of a cannon because it was in its way.
     */
    public void takenOut(Cell cell, long now) {
        stations.forEach(station -> station.takenOut(cell, now));
    }

    public boolean isOnMachine(Cell cell) {
        return machine.contains(cell.x(), cell.y(), cell.z());
    }

    public boolean isInTheWay(Cell cell) {
        return isNear(cannonTnt, cell);
    }

    private static boolean isNear(Collection<Cell> tnt, Cell cell) {
        return tnt.stream().anyMatch(position -> position.distanceSquared(cell) < EVACUATION_DISTANCE * EVACUATION_DISTANCE);
    }

    /**
     * Those who stand where a block has to be placed go to where they are not in the way of the others.
     */
    public void makeWay(CrewAI placing, Cell cell, Set<Cell> missing) {
        bots.stream().filter(bot -> bot != placing && bot.isInside(cell)).forEach(bot -> {
            stations.forEach(station -> station.giveWay(bot, cell, Bukkit.getCurrentTick()));
            bot.makeWay(cell, missing);
        });
    }

    void cannotGiveWay(CrewAI bot) {
        stations.forEach(station -> station.cannotGiveWay(bot));
    }

    boolean isStillFiring(CrewAI bot) {
        StationRun own = gunners.own(bot);
        return own != null && own.isTriggeredAgain();
    }

    /**
     * @return in the order they joined
     */
    List<CrewAI> getBots() {
        return List.copyOf(bots);
    }

    /**
     * @return where the bot is in the middle of a job, null if there is none
     */
    StationRun getStation(CrewAI bot) {
        return gunners.own(bot);
    }

    /**
     * @return whether the cannon is not fired yet because somebody is still next to it
     */
    boolean isEvacuating(StationRun cannon) {
        return evacuations.containsKey(cannon);
    }

    int size() {
        return bots.size();
    }

    public void join(CrewAI bot) {
        bots.add(bot);
    }

    public void leave(CrewAI bot) {
        bots.remove(bot);
        occupiedPosts.remove(bot);
        gunners.remove(bot);
        stations.forEach(station -> station.leave(bot));
    }

    /**
     * Has to be called continuously, scheduled jobs count from the first call in their phase.
     */
    public void tick(long now) {
        if (!planned) planAll();
        stations.stream().filter(station -> FightState.getFightState().compareTo(station.getPhase()) >= 0).forEach(station -> station.start(now));
    }

    /**
     * The bot notices which cannons in sight cannot be used anymore, also while it is working on something.
     */
    public void inspect(CrewAI bot, long now) {
        if (!FightState.infight()) return;
        StationRun own = gunners.own(bot);
        // One after another, looking at everything at once would take too long
        StationRun next = stations.get((int) (now / CrewAI.GLANCE_INTERVAL % stations.size()));
        Stream.of(Optional.ofNullable(own).orElse(next), next).distinct()
                .filter(station -> station.getPhase() == FightState.RUNNING)
                .forEach(station -> repairs.inspect(station, cell -> BlockHands.block(cell).isReplaceable() && bot.sees(cell), bot::canRepair, now));
    }

    public boolean isSetupCompleted() {
        return stations.stream().filter(station -> station.getPhase() == FightState.POST_SCHEM_SETUP).allMatch(StationRun::isFinished);
    }

    public Task claim(CrewAI bot, long now) {
        boolean running = FightState.infight();
        boolean hasTnt = running && bot.getTnt() > 0;

        // The others may only have nothing to do because they are broken
        Set<StationRun> order = new LinkedHashSet<>(running ? gunners.order(bot, now, bot::way) : gunners.preparing(bot, now, bot::way, isSetupCompleted()));
        if (running) order.addAll(stations);
        order.removeIf(station -> !bot.mayReach(station, now));
        for (StationRun station : order) {
            Task task = running ? repairs.claim(station, bot.getCell(), bot::canRepair, now) : null;
            if (task == null) task = claim(station, bot, now, hasTnt);
            if (task != null) return task;
            // About to fire, the others only have to get away
            if (isAtTrigger(bot, station)) return null;
            if (station != gunners.own(bot) || !gunners.isNeeded(bot)) continue;

            // Leaving now would only delay the shot
            if (hasTnt || !station.needsTnt()) return null;
            task = refill(bot, now);
            if (task != null) return task;
        }

        boolean refill = bot.isLowOnTnt() || (!hasTnt && stations.stream().anyMatch(StationRun::needsTnt));
        return running && refill ? refill(bot, now) : null;
    }

    /**
     * Takes the chest with the shortest way, one behind a wall can be close and still take long.
     */
    private Task refill(CrewAI bot, long now) {
        Task refill = chests.stream()
                .filter(chest -> now >= emptyChests.getOrDefault(chest, 0L) && bot.isSafe(chest))
                .min(Comparator.<Cell>comparingInt(bot::way).thenComparingDouble(chest -> chest.distanceSquared(bot.getCell())))
                .map(chest -> new Task(this::refilled, new Action(Action.Kind.TAKE_TNT, chest), 0))
                .orElse(null);
        if (refill != null) {
            gunners.left(bot);
            stations.forEach(station -> station.leave(bot));
        }
        return refill;
    }

    private void refilled(Task task, Action.Outcome outcome, long now) {
        if (outcome == Action.Outcome.FAILED) emptyChests.put(task.cell(), now + CHEST_TICKS);
    }

    private Task claim(StationRun station, CrewAI bot, long now, boolean hasTnt) {
        if (gunners.own(bot) != station && !isHelpful(bot, station)) return null;
        // Whoever is already there fires, everybody else would only have to walk there
        if (!isAtTrigger(bot, station) && bots.stream().anyMatch(other -> other != bot && other.getTask() == null && isAtTrigger(other, station))) return null;
        if (isOccupied(station, bot, now)) return null;

        Task task = station.isFull(bot, now) ? null : station.claim(now, bot, bot.getCell(), hasTnt, job -> loadOrder(bot, job));
        if ((task == null || station.isAhead(task)) && isWorkingAt(bot, station)) {
            CrewAI slower = slower(bot, station);
            if (slower != null) {
                if (task != null) station.putBack(task);
                slower.handOver();
                task = station.claim(now, bot, bot.getCell(), hasTnt, job -> loadOrder(bot, job));
            }
        }
        if (task == null) return null;
        if (task.kind() == Action.Kind.PLACE_TNT && station.getLoaded().contains(task.cell())) {
            station.putBack(task);
            if (station.skipLoaded(cell -> BlockHands.block(cell).getType() == Material.TNT, now)) return claim(station, bot, now, hasTnt);

            task = station.claim(now, bot, bot.getCell(), hasTnt, job -> loadOrder(bot, job));
            if (task == null) return null;
        }

        Task claimed = task;
        CrewAI waiting = bots.stream()
                .filter(other -> !station.isAhead(claimed) && other != bot && (other.getTask() == null || other.isGettingReady()) && isWorkingAt(other, station) && isQuicker(other, bot, claimed, station))
                .findFirst()
                .orElse(null);
        if (waiting != null) {
            waiting.takeOver(task);
            station.passOn(bot, waiting);
            return claim(station, bot, now, hasTnt);
        }

        gunners.assign(bot, station);
        stations.stream().filter(other -> other != station).forEach(other -> other.leave(bot));
        boolean check = task.kind() == Action.Kind.CHECK && station.isDue(now);
        boolean visible = bot.sees(task.cell());
        if ((!check && task.kind() != Action.Kind.INSPECT) || !(visible || (check && station.hasLooked()))) return task;

        // One look is enough, that takes no time
        station.report(task, visible ? task.action().run(bot) : Action.Outcome.FAILED, now);
        return claim(station, bot, now, hasTnt);
    }

    /**
     * @return who has to walk first to do something the bot could already do, null if there is nobody
     */
    private CrewAI slower(CrewAI bot, StationRun station) {
        return bots.stream()
                .filter(other -> other != bot && !other.isGettingReady() && isQuicker(bot, other, other.getTask(), station))
                .findFirst()
                .orElse(null);
    }

    /**
     * @return whether the bot is at the station and only waits for somebody who is still on the way
     */
    boolean isWaitingInVain(CrewAI bot, StationRun station) {
        return isWorkingAt(bot, station) && slower(bot, station) != null;
    }

    /**
     * @return false if those working at the station are faster without the bot, because it would have to walk there first
     */
    private boolean isHelpful(CrewAI bot, StationRun station) {
        int others = (int) bots.stream().filter(other -> other != bot && isWorkingAt(other, station) && (other.getTnt() > 0 || !station.needsTnt())).count();
        if (others == 0) return true;

        Cell place = station.next(0).map(Gunners::place).orElseThrow();
        return bot.canTouch(place) || bot.isWorthTheWay(place, station.getRemaining() / others);
    }

    boolean isWorkingAt(CrewAI bot, StationRun station) {
        return gunners.own(bot) == station && gunners.isPresent(bot);
    }

    /**
     * @return whether the bot only has to click to fire the loaded cannon
     */
    private boolean isAtTrigger(CrewAI bot, StationRun station) {
        return isWorkingAt(bot, station) && !station.dangerZone().isEmpty() && !station.needsTnt() && !isInside(station, bot.getCell()) && station.getTrigger().filter(bot::canTouch).isPresent();
    }

    /**
     * @param bot working at the station
     * @param other who has the task, or is about to get it
     * @param task null if there is none
     * @return whether the bot can do it from where it is or is at least already there, and the other one still has to walk
     */
    private boolean isQuicker(CrewAI bot, CrewAI other, Task task, StationRun station) {
        if (task == null || task.source() != station || task.action().isLook() || !station.isFresh(task)) return false;
        if (task.kind() == Action.Kind.PLACE_TNT && bot.getTnt() == 0) return false;
        // It would have to go away first
        if (task.action().isPlacing() && (bot.isInTheWayOf(task.cell()) || station.hasGivenWay(bot, task.cell(), Bukkit.getCurrentTick()))) return false;
        return !other.canTouch(task.cell()) && (bot.canTouch(task.cell()) || !isWorkingAt(other, station));
    }

    /**
     * @return null as long as it is still planned
     */
    private LoadOrder loadOrder(CrewAI bot, Job job) {
        CompletableFuture<LoadOrder> order = orders.computeIfAbsent(job, key -> plan(key, bot.getStand()));
        return order.isDone() ? order.join() : null;
    }

    /**
     * Takes too long for a single tick, so only what never changes may be used in the background.
     *
     * @param from where to look for the shortest way to the trigger, can be null
     */
    private CompletableFuture<LoadOrder> plan(Job job, Stand from) {
        List<Set<Cell>> steps = job.steps().stream()
                .map(step -> step.actions().stream().filter(Action::isPlacing).map(Action::cell).collect(Collectors.<Cell, Set<Cell>>toCollection(LinkedHashSet::new)))
                .filter(cells -> !cells.isEmpty())
                .toList();
        if (steps.isEmpty()) return CompletableFuture.completedFuture(LoadOrder.ANY);

        Set<Cell> placed = steps.stream().flatMap(Set::stream).collect(Collectors.toSet());
        Set<Cell> held = placed.stream().filter(cell -> BlockHands.isHeld(BlockHands.block(cell), neighbour -> !placed.contains(neighbour))).collect(Collectors.toSet());
        BlockView empty = (x, y, z) -> placed.contains(new Cell(x, y, z)) ? BlockShape.EMPTY : machine.get(x, y, z);
        Cell target = job.exit().orElseGet(() -> steps.getLast().iterator().next());
        return CompletableFuture
                .supplyAsync(() -> LoadPlanner.plan(empty, this::isChangeable, held::contains, LoadPlanner.start(empty, this::isChangeable, placed, target, from), steps), PLANNER)
                .exceptionally(e -> {
                    FightSystem.getPlugin().getLogger().log(Level.WARNING, e, () -> "Could not plan " + job.station() + " / " + job.name());
                    return LoadOrder.ANY;
                });
    }

    /**
     * Plans all cannons as soon as the first bot is on the still undamaged machine.
     */
    private void planAll() {
        Stand from = bots.stream().map(CrewAI::getStand).filter(stand -> stand != null && isOnMachine(stand.cell())).findFirst().orElse(null);
        if (from == null) return;

        planned = true;
        stations.stream().flatMap(station -> station.getJobs().stream()).forEach(job -> orders.computeIfAbsent(job, key -> plan(key, from)));
    }

    /**
     * The bot reached its station, others may leave it now.
     */
    void arrived(CrewAI bot) {
        gunners.arrived(bot);
    }

    /**
     * A bot in the fight knows no way to its next cannon.
     *
     * @param stuck whether it does not even get to the trigger
     * @return false if it already was there, then something is wrong with the cannon
     */
    boolean leaveUnreached(CrewAI bot, StationRun station, Task task, boolean stuck) {
        if (!FightState.infight() || (gunners.isPresent(bot) && !stuck)) return false;

        station.release(task);
        if (gunners.leave(bot)) station.abandon();
        return true;
    }

    /**
     * @return whether the bot next to ignited TNT may go on with something else. It always may if its own station is far away
     */
    boolean mayMoveOn(CrewAI bot, long now) {
        StationRun own = gunners.own(bot);
        return own == null || bot.mayReach(own, now) || gunners.leaveUnloaded(bot);
    }

    /**
     * @return whether the bot should stay close, its station only needs a moment
     */
    public boolean isWaitingForStation(CrewAI bot) {
        StationRun own = gunners.own(bot);
        return gunners.isNeeded(bot) || (own != null && isAtTrigger(bot, own));
    }

    /**
     * @return whether the station of the bot is in the middle of a job, there may be something to do for it at any moment
     */
    public boolean isAtWork(CrewAI bot) {
        return gunners.own(bot) != null;
    }

    /**
     * @return whether another cannon is about to be triggered next to the bot
     */
    public boolean isEndangered(CrewAI bot) {
        StationRun own = gunners.own(bot);
        return stations.stream().anyMatch(cannon -> cannon != own && isNear(cannon.dangerZone(), bot.getCell()));
    }

    /**
     * Gives everybody some time to leave a loaded cannon before it is triggered.
     */
    boolean isOccupied(StationRun cannon, CrewAI triggering, long now) {
        List<Cell> danger = cannon.dangerZone();
        List<FightPlayer> players = team.getPlayers().stream()
                .filter(player -> player.getEntity() instanceof Player person && !player.isBot() && player.isLiving() && !DevWatchers.isOnlyWatching(person) && isNear(danger, Cell.of(player.getEntity().getLocation())))
                .toList();
        List<Cell> near = bots.stream().filter(bot -> bot != triggering && !isAtTrigger(bot, cannon)).map(CrewAI::getCell).filter(cell -> isNear(danger, cell)).toList();
        boolean occupied = !players.isEmpty() || !near.isEmpty();
        if (!occupied) {
            evacuations.remove(cannon);
            return false;
        }
        int patience = near.stream().anyMatch(cell -> isInside(cannon, cell)) ? WALK_OFF_TICKS : EVACUATION_TICKS;
        if (!players.isEmpty()) patience = PLAYER_EVACUATION_TICKS;
        if (now - evacuations.computeIfAbsent(cannon, c -> now) >= patience) return false;

        players.forEach(fightPlayer -> fightPlayer.ifPlayer(player -> FightSystem.getMessage().sendPrefixless("CREW_STAND_BACK", player, ChatMessageType.ACTION_BAR, triggering.getEntity().getName())));
        return true;
    }

    /**
     * @return a block of the cannon the bot will probably work at next, null if there is none
     */
    public Cell cannon(CrewAI bot) {
        StationRun cannon = gunners.cannon(bot);
        if (cannon == null) return null;
        return cannon.opening().stream().flatMap(Job::actions)
                .filter(Action::isPlacing)
                .map(Action::cell)
                .findFirst()
                .orElse(null);
    }

    /**
     * @return where the bot should wait, as close to its next cannon as possible, or null if it can stay where it is
     */
    public Cell post(CrewAI bot) {
        if (posts.isEmpty()) return null;

        occupiedPosts.remove(bot);
        List<Cell> free = posts.stream().filter(post -> !occupiedPosts.containsValue(post)).toList();
        Cell cannon = cannon(bot);
        Cell near = cannon == null ? bot.getCell() : cannon;
        Cell post = (free.isEmpty() ? posts : free).stream().min(Comparator.comparingDouble(near::distanceSquared)).orElseThrow();
        occupiedPosts.put(bot, post);
        return post;
    }
}
