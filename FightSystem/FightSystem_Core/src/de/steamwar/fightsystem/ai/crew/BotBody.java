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

import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.ai.nav.*;
import de.steamwar.fightsystem.record.GlobalRecorder;
import de.steamwar.fightsystem.states.FightState;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Eyes, hands and feet of a bot. Plans with what the bot knows, but moves through the real blocks and learns when bumping into them.
 */
class BotBody {

    private static final double REACH = 4.5;
    /** Between the block a bot stands on and one it can touch */
    private static final double MAX_DISTANCE = REACH + 4;
    /** How far away TNT still hurts, and a bit more */
    static final double BLAST = 9;
    private static final double SIGHT = 48;
    /** How far away single blocks are recognized */
    private static final double NEAR = 16;
    private static final double FIELD_OF_VIEW = Math.toRadians(70);

    private static final ArenaBlocks WORLD = ArenaBlocks.INSTANCE;
    /** Longest way a bot walks without thinking about a bridge */
    private static final int MAX_DETOUR = 30;
    private static final int MAX_BRIDGE = 16;
    /** How far a bot lets itself be pushed until it steps back, and from when on it has lost its place */
    private static final double MAX_DRIFT = 0.2;
    private static final double LOST = 0.9;
    /** Faster than any water, so it was an explosion */
    private static final double THROWN = 0.15;

    /** Just above the floor */
    private static final double FEET = 0.2;

    enum Move {
        MOVED,
        /** Opened a door or placed a block, the step itself is still to be done */
        PREPARED,
        BLOCKED
    }

    private final Random random = new Random();
    private final LivingEntity entity;
    private final Knowledge knowledge;
    private final Predicate<Cell> changeable;
    private final Navigator known;
    private final Navigator real;
    /** Where the bot may place TNT to get out of a cannon */
    private final Predicate<Cell> climbable;
    private final Navigator realInside;
    private final BlockSupply blocks;
    private Location recorded;
    /** Where the bot went to last, null if something threw it away from there */
    private Stand place;

    BotBody(LivingEntity entity, MachineMap machine, Predicate<Cell> changeable, Predicate<Cell> climbable, Predicate<Stand> avoided, BlockSupply blocks) {
        this.entity = entity;
        this.knowledge = new Knowledge(machine);
        this.changeable = changeable;
        this.known = new Navigator(knowledge, changeable, avoided);
        this.real = new Navigator(WORLD, changeable);
        this.climbable = climbable;
        this.realInside = new Navigator(WORLD, climbable);
        this.blocks = blocks;
        this.recorded = entity.getLocation();
    }

    Cell cell() {
        return Cell.of(entity.getLocation());
    }

    /**
     * @return where the bot currently is, or null while falling
     */
    Stand stand() {
        Location location = entity.getLocation();
        Stand stand = real.standAt(location.getBlockX(), location.getY(), location.getBlockZ());
        if (stand != null) return stand;

        // The ladder or water it held on to may be gone
        entity.setGravity(true);
        if (!entity.isOnGround() && !entity.isInWater()) return null;

        // Pushed onto an edge
        for (BlockFace side : Navigator.SIDES) {
            stand = real.standAt(location.getBlockX() + side.getModX(), location.getY(), location.getBlockZ() + side.getModZ());
            if (stand != null) return stand;
        }
        // Something was placed or moved into it
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int y = 1; y >= -1; y--) {
                    stand = real.standAt(location.getBlockX() + x, location.getY() + y, location.getBlockZ() + z);
                    if (stand != null) return stand;
                }
            }
        }
        return null;
    }

    /**
     * @return a way based on the knowledge of the bot, null if it does not know any
     */
    List<Navigator.Step> path(Stand from, Cell target, Predicate<Stand> goal) {
        feelAround(from);
        Navigator.Route way = known.find(from, target, 0, goal);
        int available = FightState.infight() ? Math.min(blocks.amount(), MAX_BRIDGE) : 0;
        if (available > 0 && (way == null || way.cost() > MAX_DETOUR)) {
            Navigator.Route bridge = known.find(from, target, available, goal);
            if (bridge != null && (way == null || bridge.cost() < way.cost())) way = bridge;
        }
        return way == null ? null : way.steps();
    }

    /**
     * @return how many steps it takes as far as the bot knows until it can touch the blocks, without those there is no way to
     */
    Map<Cell, Integer> ways(Stand from, Collection<Cell> targets) {
        return known.costs(from, targets, this::expectsToTouch);
    }

    /**
     * @param breakable TNT the bot may remove on the way
     * @param tnt how many the bot may place to climb up
     * @return the way out of a cannon to its trigger, null if there is none
     */
    List<Navigator.Step> pathOut(Stand from, Cell trigger, double height, Predicate<Cell> breakable, int tnt) {
        feelAround(from);
        return LoadPlanner.wayOut(knowledge, climbable, from, trigger, height, breakable, Math.min(tnt, MAX_BRIDGE));
    }

    /**
     * Places TNT if there is nothing to stand on.
     *
     * @return whether the TNT was placed, the step itself is still to be done
     */
    boolean climb(Stand from, Navigator.Step step) {
        Cell cell = step.stand().cell();
        return step.build() && !from.cell().equals(cell) && !real.canStep(from, cell) && build(from, cell, realInside, () -> Material.TNT);
    }

    /**
     * @return what has to be opened or closed on the way as far as the bot knows
     */
    List<Cell> doors(Stand from, List<Navigator.Step> path) {
        List<Cell> doors = new ArrayList<>();
        Stand previous = from;
        for (Navigator.Step step : path) {
            List<Cell> opening = known.opening(previous, step.stand().cell());
            if (opening != null) doors.addAll(opening);
            previous = step.stand();
        }
        return doors;
    }

    /**
     * @return where the bot is going to walk as far as it knows, including where it is now
     */
    List<Stand> way(Stand from, List<Navigator.Step> path) {
        return known.cutCorners(from, path);
    }

    private void feelAround(Stand from) {
        for (int y = -1; y <= 3; y++) {
            feel(from.cell(), y);
            for (BlockFace side : Navigator.SIDES) {
                feel(new Cell(from.cell().x() + side.getModX(), from.cell().y(), from.cell().z() + side.getModZ()), y);
            }
        }
    }

    private void feel(Cell cell, int offset) {
        knowledge.learn(cell.x(), cell.y() + offset, cell.z(), WORLD.get(cell.x(), cell.y() + offset, cell.z()));
    }

    boolean canCut(Stand from, List<Navigator.Step> path) {
        return real.canCut(from, path);
    }

    /**
     * If the way is blocked, the bot knows about it afterwards.
     */
    Move step(Stand from, Navigator.Step step) {
        Stand to = step.stand();
        // Already lifted by the block it placed
        if (from.cell().equals(to.cell())) return Move.MOVED;

        Stand diagonal = real.stand(to.cell());
        List<Cell> doors = diagonal != null && real.canCut(from, diagonal) ? List.of() : real.opening(from, to.cell());
        if (doors != null && !doors.isEmpty()) {
            Cell door = doors.get(0);
            face(door);
            swing();
            BlockHands.click(BlockHands.block(door));
            return Move.PREPARED;
        }
        if (doors == null) {
            if (step.build() && blocks.amount() > 0 && build(from, to.cell(), real, blocks::use)) return Move.PREPARED;

            int lowest = Math.min(from.cell().y(), to.cell().y());
            int highest = Math.max(from.cell().y(), to.cell().y()) + 3;
            for (int y = lowest; y <= highest; y++) {
                feel(new Cell(from.cell().x(), y, from.cell().z()), 0);
                feel(new Cell(to.cell().x(), y, to.cell().z()), 0);
            }
            return Move.BLOCKED;
        }

        Stand target = real.stand(to.cell());
        Location location = new Location(Config.world, target.centerX(), target.feet(), target.centerZ());
        Vector direction = location.toVector().subtract(entity.getLocation().toVector()).setY(0);
        location.setYaw(entity.getLocation().getYaw());
        if (direction.lengthSquared() > 0.01) location.setDirection(direction);

        // Would slide down the ladder otherwise
        entity.setGravity(!WORLD.get(target.cell()).climbable());
        if (!entity.teleport(location, PlayerTeleportEvent.TeleportCause.PLUGIN)) return Move.BLOCKED;

        place = target;
        return Move.MOVED;
    }

    private boolean build(Stand from, Cell cell, Navigator navigator, Supplier<Material> material) {
        Stand stand = navigator.extend(from, cell);
        if (stand == null || !FightState.infight()) return false;

        Block block = BlockHands.block(cell);
        if (!BlockHands.inTheWay(block, entity).isEmpty()) return false;

        face(cell);
        swing();
        if (from.occupies(cell)) jump(stand);
        block.setType(material.get());
        learn(cell);
        return true;
    }

    /**
     * Walks against water which would push the bot over an edge while it stands somewhere. Explosions still throw it away.
     *
     * @return whether the bot is not where it went to anymore
     */
    boolean holdPlace() {
        if (place == null) return false;

        Location location = entity.getLocation();
        double drift = Math.hypot(location.getX() - place.centerX(), location.getZ() - place.centerZ());
        Stand current = real.stand(place.cell());
        if (drift > LOST || Math.abs(location.getY() - place.feet()) > LOST || current == null || current.feet() != place.feet()) {
            place = null;
            return true;
        }
        Vector velocity = entity.getVelocity();
        if (drift <= MAX_DRIFT || Math.hypot(velocity.getX(), velocity.getZ()) > THROWN) return false;

        location.setX(place.centerX());
        location.setZ(place.centerZ());
        entity.teleport(location, PlayerTeleportEvent.TeleportCause.PLUGIN);
        return false;
    }

    /**
     * Has to be called right before the block below is placed.
     */
    private void jump(Stand onto) {
        place = onto;
        Location location = entity.getLocation();
        location.set(onto.centerX(), onto.feet(), onto.centerZ());
        entity.teleport(location, PlayerTeleportEvent.TeleportCause.PLUGIN);
    }

    /**
     * @return false if the bot is in the way of the block and cannot jump to place it below itself
     */
    boolean makeSpace(Stand from, Cell cell) {
        if (!from.occupies(cell)) {
            // Others may have pushed it partly into the block
            if (isInside(cell)) jump(from);
            return true;
        }

        Stand lifted = real.lift(from, cell);
        if (lifted != null) jump(lifted);
        return lifted != null;
    }

    boolean isInside(Cell cell) {
        return entity.getBoundingBox().overlaps(BoundingBox.of(BlockHands.block(cell)));
    }

    /**
     * @return whether the bot would be in the way of the block, even if it jumps
     */
    boolean isInTheWay(Stand stand, Cell cell) {
        return stand.occupies(cell) && real.lift(stand, cell) == null;
    }

    boolean expectsToBeInTheWay(Stand stand, Cell cell) {
        return stand.occupies(cell) && known.lift(stand, cell) == null;
    }

    boolean canReach(Stand from, Cell trigger, double height, Set<Cell> missing) {
        return LoadPlanner.canReach(knowledge, changeable, from, trigger, height, missing);
    }

    /**
     * @return whether the bot still gets to the trigger after removing the block
     */
    boolean canReturnWithout(Stand stand, Cell block, Cell trigger, double height, Set<Cell> missing) {
        BlockView after = (x, y, z) -> x == block.x() && y == block.y() && z == block.z() ? BlockShape.EMPTY : knowledge.get(x, y, z);
        return !stand.cell().equals(block) && LoadPlanner.canReach(after, changeable, stand, trigger, height, missing);
    }

    boolean canReturn(Stand stand, Cell block, Cell trigger, double height, Set<Cell> missing, Set<Cell> lockedUp) {
        return LoadPlanner.canReturn(knowledge, changeable, stand, block, trigger, height, missing, lockedUp);
    }

    /**
     * @return all places the bot could not get away from anymore at the end of the way, empty if it gets back
     */
    Set<Cell> trap(Stand from, List<Navigator.Step> path, Cell trigger, Double height, Set<Cell> missing) {
        return LoadPlanner.trap(knowledge, changeable, from, path, trigger, height, missing);
    }

    Cell obstacle(Stand from, Cell trigger, double height, Predicate<Cell> breakable) {
        return LoadPlanner.obstacle(knowledge, changeable, from, trigger, height, breakable);
    }

    /**
     * @param tolerance how much lower it may be by now, for example without its carpet
     * @return whether the bot could still stand there as far as it knows
     */
    boolean expectsStand(Stand stand, double tolerance) {
        Stand known = this.known.stand(stand.cell());
        return known != null && Math.abs(known.feet() - stand.feet()) <= tolerance;
    }

    boolean canTouch(Cell cell) {
        Location eyes = entity.getEyeLocation();
        if (Ray.touches(WORLD, eyes.getX(), eyes.getY(), eyes.getZ(), cell, REACH)) return true;

        Stand stand = stand();
        return stand != null && touchesOverEdge(WORLD, stand, cell);
    }

    boolean canSee(Cell cell) {
        Location eyes = entity.getEyeLocation();
        return Ray.sees(WORLD, eyes.getX(), eyes.getY(), eyes.getZ(), cell, NEAR);
    }

    /**
     * Learns what is between the bot and the block.
     */
    void lookAt(Cell cell) {
        Location eyes = entity.getEyeLocation();
        knowledge.look(WORLD, eyes.getX(), eyes.getY(), eyes.getZ(), cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5);
    }

    /**
     * @return whether the block is not too deep below somebody standing at the height
     */
    static boolean isInReach(double feet, Cell cell) {
        return feet + Stand.SNEAKING_EYE_HEIGHT - cell.y() - 1 <= REACH;
    }

    boolean expectsToTouch(Stand stand, Cell cell) {
        return touches(knowledge, stand, cell);
    }

    /**
     * @return whether the bot would get to where it can touch the cell if the other ones were empty
     */
    boolean wouldTouch(Stand from, Cell cell, Set<Cell> removed) {
        BlockView opened = (x, y, z) -> removed.contains(new Cell(x, y, z)) ? BlockShape.EMPTY : knowledge.get(x, y, z);
        return new Navigator(opened, changeable).find(from, cell, 0, stand -> touches(opened, stand, cell)) != null;
    }

    static boolean touches(BlockView view, Stand stand, Cell cell) {
        // Asked for every place on the way
        if (stand.cell().distanceSquared(cell) > MAX_DISTANCE * MAX_DISTANCE) return false;
        return Ray.touches(view, stand.centerX(), stand.eyes(), stand.centerZ(), cell, REACH) || touchesOverEdge(view, stand, cell);
    }

    /**
     * @return whether the bot can touch a block below its feet by sneaking to the edge, like players load deep chambers
     */
    private static boolean touchesOverEdge(BlockView view, Stand stand, Cell cell) {
        double eyes = stand.feet() + Stand.SNEAKING_EYE_HEIGHT;
        if (cell.y() + 1 > stand.feet() || eyes - cell.y() - 1 > REACH) return false;

        return Navigator.SIDES.stream().anyMatch(side -> {
            int x = stand.cell().x() + side.getModX();
            int z = stand.cell().z() + side.getModZ();
            for (int y = (int) Math.floor(stand.feet()) - 1; y < stand.feet() + Stand.SNEAKING_HEIGHT; y++) {
                if (view.get(x, y, z).blocksBody(stand.feet() - y, stand.feet() + Stand.SNEAKING_HEIGHT - y)) return false;
            }
            return Ray.touches(view, stand.centerX() + side.getModX() * Stand.LEAN, eyes, stand.centerZ() + side.getModZ() * Stand.LEAN, cell, REACH);
        });
    }

    /**
     * @return ignited TNT around the bot, it does not know about any it cannot see
     */
    List<TNTPrimed> threats(double range) {
        Location location = entity.getLocation();
        Stand here = new Stand(new Cell(location.getBlockX(), location.getBlockY() - 1, location.getBlockZ()), location.getY());
        return entity.getNearbyEntities(range, range, range).stream()
                .filter(TNTPrimed.class::isInstance)
                .map(TNTPrimed.class::cast)
                .filter(tnt -> isExposed(WORLD, here, Cell.of(tnt.getLocation()), range))
                .toList();
    }

    /**
     * Not for long, the explosions may destroy what is in between.
     *
     * @return whether something would protect somebody standing there as far as the bot knows
     */
    boolean expectsToBeCovered(Stand stand, Collection<Cell> ignited) {
        return ignited.stream().noneMatch(tnt -> isExposed(knowledge, stand, tnt, BLAST));
    }

    /**
     * Blocks in between protect from explosions.
     */
    static boolean isExposed(BlockView view, Stand stand, Cell ignited, double range) {
        return isExposed(view, stand, stand.eyes(), ignited, range) || isExposed(view, stand, stand.feet() + FEET, ignited, range);
    }

    /**
     * Only looks at the center, there can be hundreds of them.
     */
    private static boolean isExposed(BlockView view, Stand stand, double y, Cell ignited, double range) {
        double dx = ignited.x() + 0.5 - stand.centerX();
        double dy = ignited.y() + 0.5 - y;
        double dz = ignited.z() + 0.5 - stand.centerZ();
        if (dx * dx + dy * dy + dz * dz > range * range) return false;

        return Ray.trace(stand.centerX(), y, stand.centerZ(), ignited.x() + 0.5, ignited.y() + 0.5, ignited.z() + 0.5,
                (blockX, blockY, blockZ) -> (blockX == ignited.x() && blockY == ignited.y() && blockZ == ignited.z()) || !view.get(blockX, blockY, blockZ).blocksHand());
    }

    static double distance(Cell cell, Collection<Cell> ignited) {
        return Math.sqrt(ignited.stream().mapToDouble(cell::distanceSquared).min().orElse(Double.POSITIVE_INFINITY));
    }

    /**
     * @param steps how many of them the bot can walk until the TNT explodes
     * @param range how far away it wants to be at the end
     * @return whether the bot is out of the blast in time and does not come back into it
     */
    static boolean leadsAway(Cell from, List<Navigator.Step> way, Collection<Cell> ignited, int steps, double range) {
        if (distance(way.getLast().stand().feetCell(), ignited) < range) return false;

        int first = distance(from, ignited) >= BLAST ? 0 : steps;
        return way.stream().skip(first).allMatch(step -> distance(step.stand().feetCell(), ignited) >= BLAST);
    }

    boolean isInWater() {
        return WORLD.get(cell()) == BlockShape.WATER;
    }

    /**
     * @return whether the bot will drown if it stays there
     */
    boolean isUnderWater() {
        return WORLD.get(Cell.of(entity.getEyeLocation())) == BlockShape.WATER;
    }

    boolean expectsWater(Cell cell) {
        return knowledge.get(cell) == BlockShape.WATER;
    }

    boolean expectsToSee(Stand stand, Cell cell) {
        return Ray.sees(knowledge, stand.centerX(), stand.eyes(), stand.centerZ(), cell, NEAR);
    }

    void forgetPlaced(Collection<Cell> cells) {
        cells.forEach(knowledge::forgetPlaced);
    }

    void forgetPlaced() {
        knowledge.forgetPlaced();
    }

    /**
     * @return whether something is there as far as the bot knows
     */
    boolean remembers(Cell cell) {
        return !knowledge.get(cell).isFree();
    }

    void learn(Cell cell) {
        feel(cell, 0);
    }

    void face(Cell cell) {
        Location location = entity.getLocation();
        location.setDirection(new Vector(cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5).subtract(entity.getEyeLocation().toVector()));
        entity.setRotation(location.getYaw(), location.getPitch());
    }

    void turnRandomly() {
        entity.setRotation(random.nextFloat() * 360 - 180, random.nextFloat() * 60 - 30);
    }

    void swing() {
        entity.swingMainHand();
        GlobalRecorder.getInstance().entityAnimation(entity, 0);
    }

    /**
     * Looks into random directions within the field of view.
     */
    void glance(int rays) {
        Location eyes = entity.getEyeLocation();
        Vector forward = eyes.getDirection();
        double minimum = Math.cos(FIELD_OF_VIEW);
        for (int i = 0; i < rays; i++) {
            Vector direction;
            do {
                direction = new Vector(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
            } while (direction.dot(forward) < minimum);
            Vector end = eyes.toVector().add(direction.multiply(SIGHT));
            knowledge.look(WORLD, eyes.getX(), eyes.getY(), eyes.getZ(), end.getX(), end.getY(), end.getZ());
        }
    }

    void record() {
        Location location = entity.getLocation();
        if (location.equals(recorded)) return;

        recorded = location;
        GlobalRecorder.getInstance().entityMoves(entity);
    }
}
