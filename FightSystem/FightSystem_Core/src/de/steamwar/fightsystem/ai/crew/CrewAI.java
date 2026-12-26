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
import de.steamwar.fightsystem.ai.AI;
import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.ai.nav.Navigator.Step;
import de.steamwar.fightsystem.ai.nav.Navigator;
import de.steamwar.fightsystem.ai.nav.Stand;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightPlayer;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.fight.Kit;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import lombok.AccessLevel;
import lombok.Getter;
import net.md_5.bungee.api.ChatMessageType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * A bot operating a schematic together with its {@link Crew} by following a {@link CrewRecipe}.
 */
public class CrewAI extends AI {

    private static final String ACCOUNT_PREFIX = "SW.Bot";
    private static final int MAX_ACCOUNTS = 16;

    static final int GLANCE_INTERVAL = 5;
    /** Four stacks, leaves space for the rest of the equipment */
    private static final int MIN_TNT_CAPACITY = 256;
    private static final int IDLE_TICKS = 20;
    /** The same while others are working at the same cannon */
    private static final int WAIT_TICKS = 5;
    /** When to look again for a place to get ready for the next block, others are still about to build it */
    private static final int READY_TICKS = 10;
    private static final int POST_RETRY_TICKS = 200;
    /** When to look again for a way to a cannon */
    private static final int WAY_RETRY_TICKS = 200;
    /** The same for a way out of a cannon */
    private static final int ESCAPE_RETRY_TICKS = 100;
    /** How often a bot thinks about whether it is locked up */
    private static final int STUCK_CHECK_TICKS = 20;
    /** How long all bots together may think per tick on average, so that long ways do not slow down the whole server */
    private static final double THINKING_NANOS = 15_000_000;
    /** The distances to the cannons only have to be roughly right */
    private static final int WAYS_TICKS = 100;
    private static final int WAYS_DISTANCE = 4;
    private static final int MAX_REPLANS = 12;
    /** The floor at the trigger can be a bit higher than the TNT next to it, for example because of a carpet */
    private static final double HEIGHT_TOLERANCE = 0.5;
    private static final double NO_HEIGHT = Double.NEGATIVE_INFINITY;
    /** Places a bot thinks about per way */
    private static final int MAX_RETURNS = 8;
    /** How many pits a bot recognizes before it gives up looking for another way */
    private static final int MAX_TRAPS = 2;
    private static final int MAX_BLOCKED_TICKS = 40;
    /** What a bot needs to get away from ignited TNT, before that it may still trigger the rest of the cannon */
    private static final int FLEE_TICKS = 40;
    /** Even slow bots are startled */
    private static final int MAX_FRIGHT_TICKS = 10;
    /** When to try again if there was no way */
    private static final int FLEE_RETRY_TICKS = 20;
    /** TNT this far away from where the bot was does not matter anymore */
    private static final int MAX_THREAT_DISTANCE = 16;
    /** The explosions push the rest of the TNT around, so the bots want to be further away than it hurts */
    private static final double SAFE_DISTANCE = 13;
    /** How long a bot next to ignited TNT may look for the way to its next cannon before it just runs away */
    private static final int DEPARTURE_TICKS = 10;
    /** Better than nothing if there is no safe place */
    private static final int FLEE_DISTANCE = 3;
    /** Somebody who only walks past does not have to make way */
    private static final int PASSING_TICKS = 10;
    /** Doors opened and blocks placed per task, stops fights with doors closing on their own */
    private static final int MAX_PREPARATIONS = 48;

    private static final Map<FightTeam, Crew> crews = new HashMap<>();
    /** Block data is only compared and placed, never changed */
    private static final Map<String, BlockData> parsed = new HashMap<>();

    private static Stream<SteamwarUser> accounts() {
        return IntStream.rangeClosed(1, MAX_ACCOUNTS)
                .mapToObj(i -> SteamwarUser.get(ACCOUNT_PREFIX + i))
                .filter(Objects::nonNull);
    }

    private static Optional<SteamwarUser> freeAccount() {
        return accounts()
                .filter(user -> Fight.teams().stream().flatMap(team -> team.getPlayers().stream()).noneMatch(player -> player.getUser().getId() == user.getId()))
                .findFirst();
    }

    /**
     * Already called while the teams are created, must not use them.
     */
    public static boolean isAvailable() {
        return !CrewRecipes.isEmpty() && accounts().findAny().isPresent();
    }

    /**
     * @return whether there was a free account for another bot
     */
    public static boolean join(FightTeam team, Difficulty difficulty) {
        if (freeAccount().isEmpty()) return false;

        new CrewAI(team, difficulty);
        return true;
    }

    /**
     * @return the bots playing together with the player
     */
    static Optional<Crew> crewOf(Player player) {
        return Optional.ofNullable(Fight.getPlayerTeam(player)).map(crews::get);
    }

    static Collection<Crew> crews() {
        return crews.values();
    }

    public static boolean leads(FightTeam team) {
        return !team.isLeaderless() && AI.getAI(team.getLeader().getEntity().getUniqueId()) instanceof CrewAI;
    }

    public static boolean hasSpace(FightTeam team) {
        if (freeAccount().isEmpty()) return false;
        if (team.isLeaderless()) return true;

        CrewRecipe recipe = CrewRecipes.get(team.getSchematic());
        return recipe != null && team.getPlayers().stream().filter(FightPlayer::isBot).count() < recipe.maxBots();
    }

    /**
     * The bots do not come back for the next round.
     */
    public static void disband(FightTeam team) {
        team.getPlayers().forEach(player -> player.ifAI(AI::stop));
        crews.remove(team);
    }

    private final Difficulty difficulty;
    @Getter
    private int tnt;
    private final int maxTnt;
    @Getter
    private final BlockSupply blocks;

    @Getter(AccessLevel.PACKAGE)
    private Crew crew;
    private BotBody body;
    private int cooldown = 0;
    private long nextPost = 0;
    /** The bot has used up its part of the time until then */
    private double nextThought = 0;

    /** The cannons whose last shot the bot has already forgotten */
    private final Map<StationRun, Integer> knownRuns = new HashMap<>();
    /** Cannons the bot knew no way to, and when to try again */
    private final Map<StationRun, Long> unreachable = new HashMap<>();
    private Task task;
    /** Whether there was nothing to do the last time the bot thought about it */
    private boolean idle = false;
    private List<Step> path;
    /** What did not work the last time, null if there is nothing */
    @Getter(AccessLevel.PACKAGE)
    private Failure failure;
    private int replans;
    private int attempts;
    private int blockedTicks;
    /** Trigger of the cannon the bot has worked at, from there it always gets everywhere else. Null if there is none yet */
    private Cell exit;
    /** Of the feet while standing at that trigger, the bot tries not to go below it at the cannon */
    private double height = NO_HEIGHT;
    /** Where others want to place something while the bot steps aside, empty if it only has to leave the cannons */
    private Set<Cell> keepFree = Set.of();
    /** Ignited TNT the bot has seen and stays away from */
    private final Set<TNTPrimed> threats = new HashSet<>();
    /** Where the bot was when it noticed that TNT */
    private Cell startled;
    private long nextFlee = 0;
    /** Until when the bot looks for the way to a cannon away from that TNT, and when to try that again if there was none */
    private long departure = 0;
    private long nextDeparture = 0;
    /** How many kinds of safe places there are no way to */
    private int refuge;
    private int preparations;
    /** Whether the bot is in a pit and gets back to the trigger neither by walking nor by loading */
    private boolean stuck = false;
    private long nextStuckCheck = 0;
    /** Of the last cannon the bot has been at, that is where it has to get out of after falling down. Null if there is none */
    private Cell lastExit;
    private double lastHeight;
    private long nextEscape = 0;
    /** TNT placed to climb out of a cannon, which has to be removed again */
    private final Deque<Cell> scaffold = new ArrayDeque<>();
    /** Whether to leave the cannon before triggering it */
    private boolean avoidCannon;
    /** Whether the bot has already thought about what may not be in the way anymore, because it found no way */
    private boolean recalled;
    /** Where the others are or go to, so that not everybody ends up at the same place */
    private Set<Cell> occupied = Set.of();
    /** From where the bot would still get to the trigger after placing the block of the task */
    private final Map<Stand, Boolean> returns = new HashMap<>();
    /** From where it would not, together with everywhere it could still go */
    private final Set<Cell> lockedUp = new HashSet<>();
    /** How far it is to the cannons from where the bot was a moment ago */
    private final Map<Cell, Integer> ways = new HashMap<>();
    private Cell waysFrom;
    private long nextWays = 0;

    public CrewAI(FightTeam team, Difficulty difficulty) {
        super(team, freeAccount().orElseThrow());
        this.difficulty = difficulty;
        ItemStack[] inventory = equip();
        this.tnt = Arrays.stream(inventory)
                .filter(stack -> stack != null && stack.getType() == Material.TNT)
                .mapToInt(ItemStack::getAmount)
                .sum();
        this.maxTnt = Math.max(tnt, MIN_TNT_CAPACITY);
        this.blocks = new BlockSupply(inventory);
        getEntity().setRemoveWhenFarAway(false);
        getEntity().setInvulnerable(true);
        // Bots would push each other into the cannons
        getEntity().setCollidable(false);
    }

    private ItemStack[] equip() {
        FightPlayer fightPlayer = team.getFightPlayer(getEntity());
        Kit.getAvailableKits(fightPlayer.isLeader()).stream()
                .filter(Kit::isTnt)
                .max(Comparator.comparing(kit -> new BlockSupply(kit.getInventory()).amount() > 0))
                .ifPresent(fightPlayer::setKit);

        Kit kit = fightPlayer.getKit();
        if (kit.getArmor() != null) getEntity().getEquipment().setArmorContents(kit.getArmor());
        return kit.getInventory();
    }

    @Override
    public SchematicNode chooseSchematic() {
        return CrewRecipes.randomSchematic();
    }

    @Override
    public void schematic(Clipboard clipboard) {
        CrewRecipe recipe = CrewRecipes.get(team.getSchematic());
        if (recipe == null) {
            chat("I do not know how to operate this schematic.");
            // The team is currently iterating over its players
            Bukkit.getScheduler().runTask(FightSystem.getPlugin(), () -> team.removePlayer(getEntity()));
            return;
        }

        task = null;
        threats.clear();
        knownRuns.clear();
        unreachable.clear();
        crew = crews.compute(team, (t, current) -> current != null && current.getClipboard() == clipboard ? current : new Crew(t, clipboard, recipe));
        crew.join(this);
        body = new BotBody(getEntity(), crew.getMachine(), crew::isChangeable, crew::isClimbable, this::isAvoided, blocks);
    }

    public Cell getCell() {
        return body.cell();
    }

    Stand getStand() {
        return body.stand();
    }

    /**
     * @return how far the bot has to walk until it can touch the block
     */
    int way(Cell target) {
        Stand stand = body.stand();
        if (stand == null) return Integer.MAX_VALUE;

        long now = Bukkit.getCurrentTick();
        if (waysFrom == null || now >= nextWays || waysFrom.distanceSquared(stand.cell()) > WAYS_DISTANCE * WAYS_DISTANCE) {
            ways.clear();
            waysFrom = stand.cell();
            nextWays = now + WAYS_TICKS;
        }
        if (!ways.containsKey(target)) {
            Set<Cell> targets = ways.isEmpty() ? new HashSet<>(crew.getDestinations()) : new HashSet<>();
            targets.add(target);
            targets.forEach(cell -> ways.put(cell, Integer.MAX_VALUE));
            ways.putAll(body.ways(stand, targets));
        }
        return ways.get(target);
    }

    boolean mayReach(StationRun station, long now) {
        return now >= unreachable.getOrDefault(station, 0L) && (threats.isEmpty() || !station.isNear(ignited(), SAFE_DISTANCE));
    }

    /**
     * @return whether no ignited TNT the bot knows about would hurt it there
     */
    boolean isSafe(Cell cell) {
        return BotBody.distance(cell, ignited()) >= SAFE_DISTANCE;
    }

    public boolean sees(Cell cell) {
        return body.canSee(cell);
    }

    public boolean isLowOnTnt() {
        return tnt < maxTnt / 4;
    }

    @Override
    public void stop() {
        super.stop();
        if (crew == null) return;

        if (task != null) task.source().release(task);
        task = null;
        crew.leave(this);
    }

    @Override
    protected void plan() {
        if (!team.isPlayerInTeam(getEntity())) {
            stop();
            return;
        }
        if (crew == null || !FightState.Schem.contains(FightState.getFightState())) return;

        getEntity().setInvulnerable(!FightState.infight());
        if (body.holdPlace()) nextStuckCheck = 0;
        body.record();

        long now = Bukkit.getCurrentTick();
        crew.tick(now);
        // Not all of them in the same tick
        if ((now + getEntity().getEntityId()) % GLANCE_INTERVAL == 0) {
            body.glance(difficulty.attention);
            crew.inspect(this, now);
            if (FightState.infight()) watchOut(now);
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }

        // Only following a known way takes no time
        if (nextThought - now >= 1 && (path == null || path.isEmpty()) && !isFleeing() && now >= departure) return;

        long begin = System.nanoTime();
        think(now);
        nextThought = Math.max(nextThought, now) + (System.nanoTime() - begin) * crews.values().stream().mapToInt(Crew::size).sum() / THINKING_NANOS;
    }

    /**
     * Nothing is more important than getting away from ignited TNT.
     */
    private void watchOut(long now) {
        forgetThreats();
        boolean known = !threats.isEmpty();
        List<TNTPrimed> seen = body.threats(known ? MAX_THREAT_DISTANCE : BotBody.BLAST);
        if (seen.isEmpty() || now < nextFlee) return;

        List<TNTPrimed> near = seen.stream().filter(ignited -> BotBody.distance(getCell(), positions(List.of(ignited))) < BotBody.BLAST).toList();
        boolean firing = (task != null && task.kind() == Action.Kind.TRIGGER) || crew.isStillFiring(this);
        if (firing && near.stream().allMatch(ignited -> ignited.getFuseTicks() > FLEE_TICKS)) return;

        if (known && !isFleeing()) {
            threats.addAll(seen);
            // Already far enough away, or on the way to another cannon
            if (near.isEmpty() || (task != null && now < departure)) return;
            if (path != null && !path.isEmpty() && leadsAway(getCell(), SAFE_DISTANCE)) return;
        }

        boolean news = threats.addAll(seen);
        if (!known) {
            startled = getCell();
            // Often it has already chosen its next cannon when it notices the TNT of the last one
            if (task != null && task.source() instanceof StationRun station && mayReach(station, now)) {
                if (path == null || path.isEmpty()) {
                    cooldown = Math.min(cooldown, MAX_FRIGHT_TICKS);
                    departure = now + cooldown + DEPARTURE_TICKS;
                    return;
                }
                if (leadsAway(getCell(), SAFE_DISTANCE)) return;
            }
        }
        if (news && isFleeing()) {
            // Only what it did not know about yet can be close to where it runs to, that is no failed attempt
            replans = 0;
            if (path != null && !path.isEmpty() && BotBody.distance(path.getLast().stand().feetCell(), positions(seen)) < SAFE_DISTANCE) path = null;
        }
        if (isFleeing()) return;

        if (known) nextDeparture = now + FLEE_RETRY_TICKS;
        runAway();
    }

    private void runAway() {
        if (task != null && task.source() instanceof StationRun station) {
            station.putBack(task);
            station.leave(this);
        } else if (task != null) {
            task.source().release(task);
        }
        refuge = 0;
        startled = getCell();
        begin(new Task(this::fled, new Action(Action.Kind.FLEE, getCell()), 0));
        cooldown = Math.min(cooldown, MAX_FRIGHT_TICKS);
    }

    private boolean isFleeing() {
        return task != null && task.kind() == Action.Kind.FLEE;
    }

    private static Set<Cell> positions(Collection<TNTPrimed> tnt) {
        return tnt.stream().map(ignited -> Cell.of(ignited.getLocation())).collect(Collectors.toSet());
    }

    private Set<Cell> ignited() {
        return positions(threats);
    }

    private void forgetThreats() {
        boolean changed = threats.removeIf(ignited -> !ignited.isValid() || Stream.of(startled, getCell())
                .allMatch(cell -> Cell.of(ignited.getLocation()).distanceSquared(cell) > MAX_THREAT_DISTANCE * MAX_THREAT_DISTANCE));
        // The bot was too far away to see which TNT has left the cannons
        if (changed && threats.isEmpty()) knownRuns.clear();
    }

    /**
     * @return whether the current way gets the bot away from the TNT before it explodes
     */
    private boolean leadsAway(Cell from, double range) {
        int fuse = threats.stream().mapToInt(TNTPrimed::getFuseTicks).min().orElse(0);
        return BotBody.leadsAway(from, path, ignited(), fuse / difficulty.stepTicks, range);
    }

    /**
     * Goes on with a cannon the TNT does not reach instead of waiting until it has exploded. Whoever is needed at its own
     * loaded cannon comes back to it instead.
     *
     * @return whether there is something to do
     */
    private boolean moveOn(long now) {
        if (now < nextDeparture || stuck || !FightState.infight() || !crew.mayMoveOn(this, now)) return false;

        nextDeparture = now + FLEE_RETRY_TICKS;
        Task next = crew.claim(this, now);
        if (next == null) return false;

        knownRuns.clear();
        begin(next);
        cooldown = 0;
        departure = now + DEPARTURE_TICKS;
        return true;
    }

    /**
     * The way to the task leads through the TNT, or takes too long to get away from it.
     */
    private void turnBack(long now) {
        if (task.source() instanceof StationRun station && crew.leaveUnreached(this, station, task, false)) {
            unreachable.put(station, now + FLEE_RETRY_TICKS);
            task = null;
        }
        nextDeparture = now + FLEE_RETRY_TICKS;
        departure = 0;
        runAway();
    }

    /**
     * @return null until the TNT is gone, the bot would only run back to it
     */
    private Action.Outcome flee(Stand stand, long now) {
        forgetThreats();
        if (threats.isEmpty()) return Action.Outcome.DONE;

        Set<Cell> ignited = ignited();
        if (path == null || path.isEmpty()) {
            if (moveOn(now)) return null;

            // What protected it may be gone
            ignited.forEach(body::lookAt);
            // Further down it would only get into the cannon and be stuck there
            Predicate<Stand> notBelow = goal -> goal.feet() >= stand.feet() - HEIGHT_TOLERANCE;
            List<Predicate<Stand>> refuges = List.of(
                    goal -> BotBody.distance(goal.feetCell(), ignited) >= SAFE_DISTANCE,
                    goal -> BotBody.distance(goal.feetCell(), ignited) >= BotBody.BLAST,
                    goal -> notBelow.test(goal) && body.expectsToBeCovered(goal, ignited)
            );
            if (refuges.stream().limit(refuge + 1L).anyMatch(safe -> safe.test(stand))) {
                cooldown = WAIT_TICKS;
                return null;
            }
            if (++replans > MAX_REPLANS) return Action.Outcome.FAILED;

            while (refuge < refuges.size() && (path = findPath(stand, refuges.get(refuge))) == null) {
                refuge++;
                if (refuge < refuges.size() - 1 || recalled) continue;

                // Rather checks whether the way out is still closed before it takes cover
                recalled = true;
                body.forgetPlaced();
                refuge = 0;
            }
            double distance = BotBody.distance(stand.feetCell(), ignited) + FLEE_DISTANCE;
            if (path == null) path = findPath(stand, goal -> notBelow.test(goal) && BotBody.distance(goal.feetCell(), ignited) >= distance);
            if (path == null || path.isEmpty()) return Action.Outcome.FAILED;
        }
        return follow(stand);
    }

    private void fled(Task task, Action.Outcome outcome, long now) {
        threats.clear();
        knownRuns.clear();
        if (outcome == Action.Outcome.FAILED) nextFlee = now + FLEE_RETRY_TICKS;
    }

    private void think(long now) {
        // A player was faster
        if (task != null && !task.source().isWanted(task)) task = null;
        if (task == null) {
            nextTask(now);
            return;
        }

        Action.Outcome outcome = work(now);
        if (outcome == null) return;

        if (outcome == Action.Outcome.FAILED && !task.action().isLook()) failed(!task.action().isTouching() || !body.canTouch(task.cell()));
        Task finished = task;
        task = null;
        finished.source().report(finished, outcome, now);
        // Otherwise every task would take a tick longer
        if (cooldown == 0) nextTask(now);
    }

    /**
     * @return whether it is only not fast enough to have already chosen what to do next
     */
    boolean isPausing() {
        return task == null && !idle;
    }

    private void failed(boolean noWay) {
        failure = new Failure(task.cell(), noWay, Bukkit.getCurrentTick());
    }

    /**
     * @return the way the bot follows, empty if it stays where it is
     */
    List<Step> getPath() {
        return path == null ? List.of() : List.copyOf(path);
    }

    /**
     * @return where the bot is going to walk, including where it is now
     */
    List<Stand> getWay(Stand from) {
        // Climbing out goes block by block
        if (task != null && task.kind() == Action.Kind.ESCAPE) return Stream.concat(Stream.of(from), getPath().stream().map(Step::stand)).toList();
        return body.way(from, getPath());
    }

    /**
     * @return what the bot has to open or close on its way
     */
    List<Cell> getDoors(Stand from) {
        return body.doors(from, getPath());
    }

    /**
     * @return what the bot is doing at the moment, null if it has nothing to do
     */
    Task getTask() {
        return task;
    }

    /**
     * @return whether the bot can only wait at the place of its task until others are done
     */
    boolean isGettingReady() {
        return task != null && task.source() instanceof StationRun station && station.isAhead(task);
    }

    /**
     * @param work how many blocks the others would still have to place without the bot
     * @return whether they are not almost done until the bot is there
     */
    boolean isWorthTheWay(Cell target, int work) {
        return difficulty.isWorthTheWay(work, way(target));
    }

    boolean canTouch(Cell cell) {
        return body.canTouch(cell);
    }

    /**
     * Somebody else does it from now on.
     */
    void handOver() {
        task.source().release(task);
        task = null;
        cooldown = 0;
    }

    /**
     * @param task claimed by another bot, which would take longer
     */
    void takeOver(Task task) {
        if (this.task != null && this.task.source() instanceof StationRun station) station.putBack(this.task);
        begin(task);
    }

    private void nextTask(long now) {
        if (FightState.getFightState() == FightState.POST_SCHEM_SETUP && !team.isReady() && crew.isSetupCompleted()) setReady();

        task = FightState.infight() ? escapeTask(now) : null;
        if (task == null) task = crew.claim(this, now);
        if (task == null) task = idleTask(now);
        if (task == null) {
            idle = true;
            body.turnRandomly();
            cooldown = crew.isAtWork(this) ? WAIT_TICKS : IDLE_TICKS;
            return;
        }
        begin(task);
    }

    /**
     * @return what has to be done to get out of a pit or to clean up afterwards, null if there is nothing
     */
    private Task escapeTask(long now) {
        Stand stand = body.stand();
        if (stand == null) return null;

        if (now < nextStuckCheck && !stuck) return null;
        if (now < nextEscape && stuck) return null;

        nextStuckCheck = now + STUCK_CHECK_TICKS;
        // Still in the last cannon, the next one can be below it
        if (!stuck && isInLastPit(stand)) {
            exit = lastExit;
            height = lastHeight;
            stuck = true;
        }
        // As soon as something failed, the bot does not rely on the TNT of the cannon anymore. The settings may come first
        Set<Cell> missing = stuck ? Set.of() : crew.missingTnt(this);
        stuck = exit != null && stand.feet() < height && !body.canReach(stand, exit, height, missing);
        if (stuck) return tnt == 0 ? null : new Task(this::escaped, new Action(Action.Kind.ESCAPE, exit), 0);

        // Not while it would have to go back to ignited TNT
        if (!threats.isEmpty()) return null;

        // Some of it may be needed there by now
        scaffold.removeIf(cell -> crew.isLoading(cell) || BlockHands.block(cell).getType() != Material.TNT);
        return scaffold.isEmpty() ? null : new Task(this::cleanedUp, new Action(Action.Kind.UNLOAD, scaffold.peekLast()), 0);
    }

    private boolean isInLastPit(Stand stand) {
        return lastExit != null && stand.feet() < lastHeight && crew.isBelowCannon(stand.feetCell())
                && (exit == null || height <= NO_HEIGHT || !body.canReach(stand, exit, height, Set.of()))
                && !body.canReach(stand, lastExit, lastHeight, crew.missingTnt(this));
    }

    private void escaped(Task task, Action.Outcome outcome, long now) {
        if (outcome == Action.Outcome.FAILED) nextEscape = now + ESCAPE_RETRY_TICKS;
    }

    private void cleanedUp(Task task, Action.Outcome outcome, long now) {
        // Trying it again would not help
        scaffold.remove(task.cell());
    }

    /**
     * The TNT of the last shots would still be in the way for a bot which did not look there again. Not done as soon as it
     * ignites, the bot may still see some of it then.
     */
    private void forgetShots(StationRun station) {
        Integer last = knownRuns.put(station, station.getRuns());
        if (last == null || last != station.getRuns()) body.forgetPlaced(crew.emptyTnt());
    }

    private void begin(Task task) {
        this.task = task;
        idle = false;
        path = null;
        replans = 0;
        attempts = 0;
        blockedTicks = 0;
        keepFree = Set.of();
        if (task.source() instanceof StationRun station) {
            forgetShots(station);
            rememberExit(station);
        }
        preparations = 0;
        avoidCannon = true;
        recalled = false;
        returns.clear();
        lockedUp.clear();
        cooldown = difficulty.reactionTicks;
    }

    private void rememberExit(StationRun station) {
        Cell trigger = station.getExit().orElse(null);
        if (trigger == null) return;

        Stand stand = body.stand();
        Stand start = crew.start(station);
        // The place may be destroyed, but another one at that height is fine as well
        double wanted = start == null ? NO_HEIGHT : start.feet() - HEIGHT_TOLERANCE;
        boolean usable = start != null && (body.expectsStand(start, HEIGHT_TOLERANCE) || (stand != null && body.canReach(stand, trigger, wanted, Set.of())));
        double feet = usable ? wanted : NO_HEIGHT;
        if (stuck) {
            // Has to get out of the old one first, unless it does not matter for this one
            if (stand == null || !body.canReach(stand, trigger, feet, Set.of())) return;
            stuck = false;
        }
        exit = trigger;
        height = feet;
    }

    private Task idleTask(long now) {
        if (now < nextPost) return null;
        if (crew.isWaitingForStation(this)) return crew.isEndangered(this) || body.isUnderWater() ? stepAside() : null;

        Cell post = crew.post(this);
        if (post != null) return post.equals(getCell()) ? null : new Task(this::idled, new Action(Action.Kind.WALK, post), 0);
        if (FightState.infight()) return crew.isInTheWay(getCell()) || body.isInWater() ? stepAside() : null;

        // Nothing may be done to the cannons yet, but the way there takes some time
        Cell opening = crew.cannon(this);
        return opening == null || body.canTouch(opening) ? null : new Task(this::idled, new Action(Action.Kind.APPROACH, opening), 0);
    }

    private void idled(Task task, Action.Outcome outcome, long now) {
        if (outcome == Action.Outcome.FAILED) nextPost = now + POST_RETRY_TICKS;
    }

    private Task stepAside() {
        return new Task(this::idled, new Action(Action.Kind.STEP_ASIDE, getCell()), 0);
    }

    /**
     * @return null while still working on it
     */
    private Action.Outcome work(long now) {
        Stand stand = body.stand();
        if (stand == null) return null;

        boolean ready = isGettingReady();
        if (ready && task.source() instanceof StationRun station && (station.isSomethingLeftBefore(task, tnt > 0) || crew.isWaitingInVain(this, station))) {
            station.putBack(task);
            task = null;
            return null;
        }

        Cell target = task.cell();
        if (task.kind() == Action.Kind.STEP_ASIDE && !keepFree.isEmpty()) {
            if (keepFree.stream().noneMatch(cell -> stand.occupies(cell) || body.isInside(cell))) return Action.Outcome.DONE;
            // Only pushed to the edge
            if (keepFree.stream().noneMatch(stand::occupies)) {
                keepFree.forEach(cell -> body.makeSpace(stand, cell));
                return Action.Outcome.DONE;
            }
            Action.Outcome outcome = walk(stand, goal -> keepFree.stream().noneMatch(goal::occupies));
            if (outcome == Action.Outcome.FAILED) crew.cannotGiveWay(this);
            return outcome;
        }
        if (task.kind() == Action.Kind.ESCAPE) return escape(stand);
        if (task.kind() == Action.Kind.FLEE) return flee(stand, now);
        if (task.kind() == Action.Kind.STEP_ASIDE) {
            if (!crew.isInTheWay(getCell()) && !body.isInWater()) return Action.Outcome.DONE;
            return walk(stand, goal -> !crew.isInTheWay(goal.feetCell()) && !body.expectsWater(goal.feetCell()));
        }

        Action.Until until = task.action().until();
        boolean stepOn = task.kind() == Action.Kind.WALK || (task.kind() == Action.Kind.TRIGGER && until == null && crew.isPlate(target));
        boolean due = !ready && task.source().isDue(now);
        if (stepOn) {
            // Stepping on a plate already triggers it
            if (!due) return null;
            if (stand.feetCell().equals(target)) return Action.Outcome.DONE;
            return walk(stand, goal -> goal.feetCell().equals(target));
        }

        boolean look = task.action().isLook();
        boolean place = task.action().isPlacing() || task.kind() == Action.Kind.REPAIR;
        boolean careful = task.action().isPlacing() || task.kind() == Action.Kind.UNLOAD;
        StationRun firing = task.kind() == Action.Kind.TRIGGER && until == null && task.source() instanceof StationRun run && !run.dangerZone().isEmpty() ? run : null;
        Predicate<Stand> inside = standing -> avoidCannon && firing != null && crew.isInside(firing, standing.feetCell());
        // Only pushed to the edge
        keepFree.stream().filter(cell -> !stand.occupies(cell) && body.isInside(cell)).forEach(cell -> body.makeSpace(stand, cell));
        boolean blocking = keepFree.stream().anyMatch(stand::occupies);
        if (blocking || inside.test(stand) || (place && body.isInTheWay(stand, target)) || !(look ? body.canSee(target) : body.canTouch(target)) || (until != null && !body.canSee(until.cell()))
                || (careful && !mayWorkFrom(stand))) {
            task.action().cells().forEach(body::lookAt);
            Action.Outcome outcome = walk(stand, goal -> !(place && body.expectsToBeInTheWay(goal, target))
                    && (look ? body.expectsToSee(goal, target) : body.expectsToTouch(goal, target))
                    && !inside.test(goal) && keepFree.stream().noneMatch(goal::occupies)
                    && (until == null || body.expectsToSee(goal, until.cell()))
                    && (!careful || mayWorkFrom(goal)));
            if (outcome == Action.Outcome.FAILED && task.kind() == Action.Kind.PLACE_TNT && body.remembers(target) && BlockHands.block(target).getType() == Material.TNT) {
                return Action.Outcome.UNNECESSARY;
            }
            if (outcome == Action.Outcome.FAILED && !recalled && task.source() instanceof StationRun) {
                // TNT which has already left would be in the way, or anything else which only was there for a moment
                recalled = true;
                body.forgetPlaced();
                path = null;
                replans = 0;
                return null;
            }
            if (outcome == Action.Outcome.FAILED && blocking) {
                // Not possible from anywhere else at the moment
                leave(keepFree);
                return null;
            }
            if (outcome == Action.Outcome.FAILED && avoidCannon && firing != null) {
                // Better staying inside than no shot at all
                avoidCannon = false;
                path = null;
                replans = 0;
                return null;
            }
            // Maybe the bot needs what the others are about to place
            if (outcome == Action.Outcome.FAILED && ready && approach(stand, (StationRun) task.source())) return null;
            if (outcome == Action.Outcome.FAILED && task.source() instanceof StationRun station && station.unloadFirst(task, (cell, removed) -> body.wouldTouch(stand, cell, removed), now)) {
                task = null;
                return null;
            }
            if (outcome == Action.Outcome.FAILED && task.source() instanceof StationRun station && station.loadFirst(task)) {
                task = null;
                return null;
            }
            if (outcome == Action.Outcome.FAILED && !look && task.source() instanceof StationRun station && crew.leaveUnreached(this, station, task, isCutOff(stand, station))) {
                failed(true);
                // Says nothing about the cannon, others may get there
                if (unreachable.put(station, now + WAY_RETRY_TICKS) == null) {
                    FightSystem.getPlugin().getLogger().info(() -> getEntity().getName() + " knows no way from " + getCell() + " to " + target + " in " + station);
                }
                stuck |= stand.feet() < height && isCutOff(stand, station);
                task = null;
                return null;
            }
            // What nobody can see is assumed to be fine
            return outcome == Action.Outcome.FAILED && task.kind() == Action.Kind.INSPECT ? Action.Outcome.UNNECESSARY : outcome;
        }

        if (!look && task.source() instanceof StationRun station) {
            crew.arrived(this);
            if (height > NO_HEIGHT && stand.feet() >= height && station.getExit().filter(exit::equals).isPresent()) {
                lastExit = exit;
                lastHeight = height;
            }
        }
        // Somebody may have gone in again since the bot has decided to fire
        if (!due || (firing != null && crew.isOccupied(firing, this, now))) return null;
        if (careful) {
            // Others may have placed something in the meantime
            forgetReturns();
            if (!mayWorkFrom(stand)) {
                path = null;
                return null;
            }
        }

        body.face(target);
        cooldown = difficulty.workTicks;
        if (place && !body.makeSpace(stand, target)) return null;

        Action.Outcome outcome = task.action().run(this);
        // Looking takes no time, and clicking the same block again is faster
        if (outcome == Action.Outcome.UNNECESSARY) cooldown = 0;
        if (outcome == null && task != null && task.kind() == Action.Kind.CHANGE) cooldown = difficulty.workTicks / 2;
        body.learn(target);
        return outcome;
    }

    /**
     * There is no way to the place of the task yet, so the bot goes to the trigger instead of waiting somewhere else.
     *
     * @return false if it does not get there either
     */
    private boolean approach(Stand stand, StationRun station) {
        path = null;
        replans = 0;
        Cell trigger = station.getExit().orElse(null);
        if (trigger != null && threats.isEmpty() && !crew.isWorkingAt(this, station) && !body.canTouch(trigger)) {
            path = findPath(stand, goal -> body.expectsToTouch(goal, trigger));
            if (path == null) return false;
            if (!path.isEmpty()) return true;
        }
        cooldown = READY_TICKS;
        return true;
    }

    /**
     * Everybody at the cannon knows what is already loaded, it can be in the way or something to stand on.
     */
    private void forgetReturns() {
        returns.clear();
        lockedUp.clear();
        if (task.source() instanceof StationRun station) station.getLoaded().forEach(body::learn);
    }

    /**
     * @return whether the failure of the bot says nothing about the cannon, because it does not get to its trigger
     */
    private boolean isCutOff(Stand stand, StationRun station) {
        return stuck || station.getExit().filter(trigger -> !body.canReach(stand, trigger, height, Set.of())).isPresent();
    }

    /**
     * @return whether the bot still gets to the trigger if it places or removes the block of its task from there
     */
    private boolean mayWorkFrom(Stand stand) {
        StationRun station = task.source() instanceof StationRun run ? run : null;
        if (station != null && (station.isDiscouraged(task, stand.cell()) || station.getPlacedMeanwhile(task).stream().anyMatch(stand::occupies))) return false;

        Cell trigger = station == null ? exit : station.getExit().orElse(null);
        if (trigger == null) return true;

        if (lockedUp.contains(stand.cell()) && !stand.occupies(task.cell())) return false;
        Boolean known = returns.get(stand);
        if (known != null) return known;
        // Looking for a way takes time, and the next places are usually not better
        if (returns.size() >= MAX_RETURNS) return false;

        Set<Cell> missing = new HashSet<>(ladder(stand));
        missing.remove(task.cell());
        Set<Cell> visited = new HashSet<>();
        boolean possible = task.kind() == Action.Kind.UNLOAD ? body.canReturnWithout(stand, task.cell(), trigger, height, missing)
                : body.canReturn(stand, task.cell(), trigger, height, missing, visited);
        if (!possible) lockedUp.addAll(visited);
        returns.put(stand, possible);
        return possible;
    }

    private Action.Outcome walk(Stand from, Predicate<Stand> goal) {
        if (path == null || path.isEmpty()) {
            if (++replans > MAX_REPLANS) return Action.Outcome.FAILED;
            forgetReturns();
            boolean arrived = task.source() instanceof StationRun station && crew.isWorkingAt(this, station);
            double range = arrived ? BotBody.BLAST : SAFE_DISTANCE;
            Set<Cell> ignited = ignited();
            path = findPath(from, ignited.isEmpty() ? goal : stand -> BotBody.distance(stand.feetCell(), ignited) >= range && goal.test(stand));
            if (path == null) path = breakOut(from);
            if (path == null && !ignited.isEmpty() && !arrived) {
                // Says nothing about the task, there may be a way as soon as the TNT is gone
                turnBack(Bukkit.getCurrentTick());
                return null;
            }
            if (path == null) return lost();
            // Already there as far as the bot knew, it knows better on the next try
            if (path.isEmpty()) return null;

            if (!ignited.isEmpty() && !leadsAway(from.feetCell(), range)) {
                turnBack(Bukkit.getCurrentTick());
                return null;
            }
        }

        return follow(from);
    }

    private Action.Outcome follow(Stand from) {
        boolean diagonal = body.canCut(from, path);
        if (diagonal) path.removeFirst();

        BotBody.Move move = body.step(from, path.getFirst());
        Action.Outcome outcome = follow(move);
        // Not faster than on a straight way
        if (diagonal && move == BotBody.Move.MOVED) cooldown = (int) Math.round(difficulty.stepTicks * Math.sqrt(2)) - 1;
        return outcome;
    }

    private Action.Outcome follow(BotBody.Move move) {
        switch (move) {
            case MOVED -> {
                path.remove(0);
                cooldown = difficulty.stepTicks - 1;
            }
            case PREPARED -> {
                if (++preparations > MAX_PREPARATIONS) return Action.Outcome.FAILED;
                cooldown = difficulty.workTicks;
            }
            case BLOCKED -> path = null;
        }
        return null;
    }

    /**
     * Builds the way up with TNT, like a player who fell into a cannon.
     */
    private Action.Outcome escape(Stand from) {
        if (path == null || path.isEmpty()) {
            if (body.canReach(from, exit, height, Set.of())) return Action.Outcome.DONE;
            if (++replans > MAX_REPLANS) return Action.Outcome.FAILED;

            path = body.pathOut(from, exit, height, crew::isCannonTnt, tnt);
            if (path == null) return Action.Outcome.FAILED;
            if (path.isEmpty()) return null;
        }

        Step step = path.get(0);
        Cell inTheWay = LoadPlanner.passed(from, step.stand())
                .filter(cell -> crew.isCannonTnt(cell) && BlockHands.block(cell).getType() == Material.TNT)
                .findFirst()
                .orElse(null);
        if (inTheWay != null) {
            takeOut(inTheWay);
            return null;
        }
        if (tnt == 0 || !body.climb(from, step)) return follow(body.step(from, step));

        addTnt(-1);
        scaffold.add(step.stand().cell());
        return follow(BotBody.Move.PREPARED);
    }

    /**
     * Cannons are filled from where they are triggered or above as long as that is possible.
     */
    private List<Navigator.Step> findPath(Stand from, Predicate<Stand> goal) {
        occupied = crew.occupiedBy(this);
        // Looking for a place takes time, so only if there can be one
        if (task.source() instanceof StationRun && height > NO_HEIGHT && BotBody.isInReach(height, task.cell())) {
            List<Navigator.Step> above = findSafePath(from, stand -> stand.feet() >= height && goal.test(stand), Set.of());
            if (above != null) return above;

            returns.clear();
        }
        List<Navigator.Step> way = findSafePath(from, goal, Set.of());
        if (way != null) return way;

        // Only goes down and loads its way up again if there is no other place at all
        Set<Cell> ladder = ladder(from);
        return ladder.isEmpty() ? null : findSafePath(from, goal, ladder);
    }

    /**
     * Never leads somewhere the bot does not get away from anymore.
     */
    private List<Navigator.Step> findSafePath(Stand from, Predicate<Stand> goal, Set<Cell> ladder) {
        Set<Cell> traps = new HashSet<>();
        for (int i = 0; i < MAX_TRAPS; i++) {
            List<Navigator.Step> way = body.path(from, task.cell(), stand -> !traps.contains(stand.cell()) && goal.test(stand));
            if (way == null || way.isEmpty()) return way;

            Set<Cell> trap = body.trap(from, way, exit, height > NO_HEIGHT ? height : null, ladder);
            if (trap.isEmpty()) return way;
            // Not every lower deck is a cannon, and without a known height nothing else tells them apart
            if (height <= NO_HEIGHT && !crew.isInPit(way.getLast().stand().feetCell())) return way;
            traps.addAll(trap);
        }
        return null;
    }

    /**
     * @return TNT the bot could use to get up again if it goes down into the cannon. Others would place it in the meantime, so
     *         it only relies on that if it is alone, already down there, or if there is no other way
     */
    private Set<Cell> ladder(Stand from) {
        if (!(task.source() instanceof StationRun station)) return Set.of();
        return crew.isAlone(this, station) || from.feet() < height || station.isTriedAgain(task) ? station.getMissing() : Set.of();
    }

    /**
     * @return whether the bot would be inside of a cannon or in the way of another one
     */
    private boolean isAvoided(Stand stand) {
        return occupied.contains(stand.cell()) || ((height <= NO_HEIGHT || stand.feet() < height) && crew.isInPit(stand.feetCell()));
    }

    /**
     * @return where the bot will stand as soon as it has arrived, null while falling
     */
    Cell getDestination() {
        if (path != null && !path.isEmpty()) return path.getLast().stand().cell();
        if (body == null) return null;

        Stand stand = body.stand();
        return stand == null ? null : stand.cell();
    }

    /**
     * Takes TNT out of the cannon if the bot is locked up in there.
     *
     * @return the way to the TNT in the way, empty if it was just removed and null if this does not help
     */
    private List<Navigator.Step> breakOut(Stand from) {
        if (exit == null || !FightState.infight()) return null;

        Cell obstacle = body.obstacle(from, exit, height, crew::isCannonTnt);
        if (obstacle == null) return null;
        if (!body.canTouch(obstacle)) {
            body.lookAt(obstacle);
            return body.path(from, obstacle, goal -> body.expectsToTouch(goal, obstacle));
        }

        if (BlockHands.block(obstacle).getType() == Material.TNT) {
            takeOut(obstacle);
            replans = 0;
        }
        body.learn(obstacle);
        return List.of();
    }

    private void takeOut(Cell obstacle) {
        body.face(obstacle);
        swing();
        BlockHands.block(obstacle).setType(Material.AIR);
        addTnt(1);
        crew.takenOut(obstacle, Bukkit.getCurrentTick());
        cooldown = difficulty.workTicks;
        body.learn(obstacle);
    }

    /**
     * A bot which fell into the water gets out first, that it knows no way from there says nothing about the task.
     */
    private Action.Outcome lost() {
        if (task.kind() == Action.Kind.STEP_ASIDE || !body.isInWater() || Bukkit.getCurrentTick() < nextPost) return Action.Outcome.FAILED;

        task.source().release(task);
        begin(stepAside());
        return null;
    }

    void addTnt(int amount) {
        tnt = Math.min(maxTnt, tnt + amount);
    }

    int missingTnt() {
        return maxTnt - tnt;
    }

    ItemStack[] getItems() {
        return team.getFightPlayer(getEntity()).getKit().getInventory();
    }

    boolean isInside(Cell cell) {
        return body.isInside(cell);
    }

    /**
     * @return whether the bot has to leave its place before something can be placed there
     */
    boolean isInTheWayOf(Cell cell) {
        Stand stand = body.stand();
        return stand != null && body.isInTheWay(stand, cell);
    }

    /**
     * Somebody else wants to place something there. The bot goes on with its own task from another place, or only leaves if
     * it has none.
     *
     * @param places where it would be in the way again soon
     */
    void makeWay(Cell cell, Set<Cell> places) {
        if (isFleeing() || keepFree.contains(cell) || (task != null && task.kind() == Action.Kind.STEP_ASIDE && !keepFree.isEmpty())) return;

        if (task != null && task.source() instanceof StationRun && task.kind() != Action.Kind.TRIGGER) {
            keepFree = Stream.concat(keepFree.stream(), Stream.of(cell)).collect(Collectors.toSet());
            path = null;
            replans = 0;
            cooldown = 0;
            return;
        }
        leave(places);
    }

    /**
     * Stops working until the places are free.
     */
    private void leave(Set<Cell> places) {
        if (task != null) task.source().release(task);
        begin(stepAside());
        cooldown = 0;
        keepFree = places;
    }

    void swing() {
        body.swing();
    }

    /**
     * @return how often this was called for the current task before
     */
    int countAttempt() {
        return attempts++;
    }

    void pause(int ticks) {
        cooldown = Math.max(cooldown, ticks);
    }

    /**
     * Only holes the bot can see, and has the right block for.
     */
    boolean canRepair(Action repair) {
        Block block = BlockHands.block(repair.cell());
        return block.isReplaceable() && BlockHands.canRepair(block, parsed.computeIfAbsent(repair.state(), Bukkit::createBlockData), blocks) && sees(repair.cell());
    }

    boolean mayBuild(Block block) {
        return FightState.infight() && crew.isOnMachine(Cell.of(block.getLocation()));
    }

    /**
     * Leaves the task to somebody else if it takes too long.
     *
     * @return whether somebody stands where a block has to be placed
     */
    boolean isObstructed(Block block) {
        Collection<Entity> blockers = BlockHands.inTheWay(block, getEntity());
        if (blockers.isEmpty()) return false;

        blockedTicks += Math.max(1, difficulty.workTicks);
        if (blockedTicks > PASSING_TICKS) {
            Set<Cell> places = new HashSet<>(Set.of(task.cell()));
            if (task.source() instanceof StationRun station) places.addAll(station.getMissing());
            crew.makeWay(this, task.cell(), places);
            blockers.stream().filter(Player.class::isInstance)
                    .forEach(player -> FightSystem.getMessage().sendPrefixless("CREW_MAKE_WAY", (Player) player, ChatMessageType.ACTION_BAR, getEntity().getName()));
        }
        if (blockedTicks > MAX_BLOCKED_TICKS) {
            // Says nothing about the cannon
            task.source().release(task);
            task = null;
            cooldown = IDLE_TICKS;
        }
        return true;
    }

    /**
     * @param cell what it was about
     * @param noWay whether the bot did not even get there
     */
    record Failure(Cell cell, boolean noWay, long tick) {
    }
}
