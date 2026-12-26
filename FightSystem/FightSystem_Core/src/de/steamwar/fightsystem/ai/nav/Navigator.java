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

package de.steamwar.fightsystem.ai.nav;

import lombok.RequiredArgsConstructor;
import org.bukkit.block.BlockFace;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Finds ways through the blocks of a view. What the view does not know, the way does not know either.
 */
@RequiredArgsConstructor
public class Navigator {

    public static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    private static final double MAX_CLIMB = 1.25;
    private static final double MAX_FALL = 3;
    /** Building takes time and blocks, hence it has to save this many steps */
    private static final int BUILD_COST = 10;
    /** Rather a short way around than getting wet */
    private static final int SWIM_COST = 2;
    /** Enough to cross any machine, but keeps the effort per search small */
    private static final int MAX_BUILD_VISITS = 4000;
    private static final int REACH = 6;
    /** Falling into a cannon or jumping down somewhere is only worth it if there is no other way for this many steps */
    private static final int AVOID_COST = 20;

    private final BlockView view;
    /** Blocks a bot may open or build on its way, everything else belongs to the machine */
    private final Predicate<Cell> changeable;
    /** Where a bot only goes if there is no short way around */
    private final Predicate<Stand> avoided;

    public Navigator(BlockView view) {
        this(view, cell -> true);
    }

    public Navigator(BlockView view, Predicate<Cell> changeable) {
        this(view, changeable, stand -> false);
    }

    public Stand stand(Cell cell) {
        BlockShape shape = view.get(cell);
        double feet;
        if (shape.climbable()) {
            feet = cell.y();
        } else if (shape.carries()) {
            feet = cell.y() + shape.top();
        } else {
            return null;
        }
        return isFree(cell, feet, feet + Stand.BODY_HEIGHT) ? new Stand(cell, feet) : null;
    }

    /**
     * @return the stand of a body with its feet at the position, or null if nothing carries it there
     */
    public Stand standAt(int x, double feet, int z) {
        int y = (int) Math.floor(feet + 0.01);
        for (int offset = 0; offset <= 2; offset++) {
            Cell cell = new Cell(x, y - offset, z);
            Stand stand = stand(cell);
            if (stand != null && view.get(cell) != BlockShape.WATER && Math.abs(stand.feet() - feet) < 0.6) return stand;
        }
        // Swimming, or somewhere on a ladder
        Cell cell = new Cell(x, y, z);
        return view.get(cell).climbable() ? stand(cell) : null;
    }

    public boolean canStep(Stand from, Stand to) {
        Cell a = from.cell();
        Cell b = to.cell();
        if (a.x() == b.x() && a.z() == b.z()) {
            return Math.abs(a.y() - b.y()) == 1
                    && Math.abs(from.feet() - to.feet()) <= MAX_CLIMB
                    && (view.get(a).climbable() || view.get(b).climbable())
                    && isFree(a, Math.min(from.feet(), to.feet()), Math.max(from.feet(), to.feet()) + Stand.BODY_HEIGHT);
        }

        BlockFace side = SIDES.stream().filter(next -> a.x() + next.getModX() == b.x() && a.z() + next.getModZ() == b.z()).findFirst().orElse(null);
        if (side == null) return false;

        double climb = to.feet() - from.feet();
        if (climb > MAX_CLIMB || climb < -MAX_FALL) return false;

        double bottom = Math.max(from.feet(), to.feet());
        double top = bottom + Stand.BODY_HEIGHT;
        return isFree(a, from.feet(), top)
                && isFree(b, to.feet(), top)
                && isCrossable(a, side, bottom, top)
                && isCrossable(b, side.getOppositeFace(), bottom, top);
    }

    /**
     * The body touches both blocks next to the corner, but only stands on the start and the end.
     *
     * @return whether the bot can walk to the diagonally adjacent stand, only without climbing
     */
    public boolean canCut(Stand from, Stand to) {
        Cell a = from.cell();
        Cell b = to.cell();
        if (Math.abs(a.x() - b.x()) != 1 || Math.abs(a.z() - b.z()) != 1) return false;
        if (Math.abs(from.feet() - to.feet()) > MAX_CLIMB || view.get(a).climbable() || view.get(b).climbable()) return false;

        double bottom = Math.max(from.feet(), to.feet());
        double top = bottom + Stand.BODY_HEIGHT;
        return isFree(a, from.feet(), top) && isFree(b, to.feet(), top)
                && isPassable(a, new Cell(a.x(), a.y(), b.z()), b, bottom, top)
                && isPassable(a, new Cell(b.x(), a.y(), a.z()), b, bottom, top);
    }

    private boolean isPassable(Cell from, Cell corner, Cell to, double bottom, double top) {
        return isFree(corner, bottom, top) && isOpen(from, corner, bottom, top) && isOpen(corner, to, bottom, top);
    }

    private boolean isOpen(Cell from, Cell to, double bottom, double top) {
        BlockFace side = SIDES.stream().filter(next -> from.x() + next.getModX() == to.x() && from.z() + next.getModZ() == to.z()).findFirst().orElseThrow();
        return isCrossable(from, side, bottom, top) && isCrossable(to, side.getOppositeFace(), bottom, top);
    }

    /**
     * @return whether the bot can walk diagonally to the second step of the way instead of going around the corner
     */
    public boolean canCut(Stand from, List<Step> path) {
        if (path.size() < 2 || path.get(0).build() || path.get(1).build()) return false;

        Stand to = stand(path.get(1).stand().cell());
        return to != null && canCut(from, to);
    }

    /**
     * @return where the bot really walks if it follows the path, including the start
     */
    public List<Stand> cutCorners(Stand from, List<Step> path) {
        List<Stand> way = new ArrayList<>(List.of(from));
        for (int i = 0; i < path.size(); i++) {
            if (canCut(way.getLast(), path.subList(i, path.size()))) i++;
            way.add(path.get(i).stand());
        }
        return way;
    }

    public boolean canStep(Stand from, Cell to) {
        Stand stand = stand(to);
        return stand != null && canStep(from, stand);
    }

    /**
     * @return what has to be opened or closed to get to the cell, empty if the way is free or null if this does not help
     */
    public List<Cell> opening(Stand from, Cell to) {
        if (canStep(from, to)) return List.of();

        int lowest = Math.min(from.cell().y(), to.y());
        int highest = Math.max(from.cell().y(), to.y()) + 3;
        List<Cell> doors = new ArrayList<>(doors(from.cell(), lowest, highest));
        if (from.cell().x() != to.x() || from.cell().z() != to.z()) doors.addAll(doors(to, lowest, highest));

        for (Cell door : doors) {
            if (toggled(List.of(door)).canStep(from, to)) return List.of(door);
        }
        return doors.size() > 1 && toggled(doors).canStep(from, to) ? doors : null;
    }

    private List<Cell> doors(Cell column, int lowest, int highest) {
        List<Cell> doors = new ArrayList<>();
        for (int y = lowest; y <= highest; y++) {
            BlockShape shape = view.get(column.x(), y, column.z());
            if (shape.toggled() == null) continue;

            Cell door = new Cell(column.x(), y, column.z());
            Cell otherHalf = new Cell(column.x(), y + shape.otherHalf(), column.z());
            if (!doors.contains(otherHalf) && changeable.test(door) && changeable.test(otherHalf)) doors.add(door);
        }
        return doors;
    }

    private Navigator toggled(List<Cell> doors) {
        Set<Cell> cells = new HashSet<>();
        for (Cell door : doors) {
            cells.add(door);
            cells.add(new Cell(door.x(), door.y() + view.get(door).otherHalf(), door.z()));
        }
        return new Navigator((x, y, z) -> {
            BlockShape shape = view.get(x, y, z);
            return shape.toggled() != null && cells.contains(new Cell(x, y, z)) ? shape.toggled() : shape;
        });
    }

    /**
     * @return where the bot stands after placing a block at the cell against the one below it, null if this is not possible
     */
    public Stand extend(Stand from, Cell cell) {
        if (!isExtendable(from) || !view.get(cell).isFree() || !changeable.test(cell)) return null;
        if (cell.x() == from.cell().x() && cell.z() == from.cell().z()) return lift(from, cell);

        Stand stand = new Stand(cell, cell.y() + 1.0);
        return stand.feet() == Math.round(from.feet()) && canStep(from, stand) ? stand : null;
    }

    /**
     * Only full blocks can be extended without a gap.
     */
    private boolean isExtendable(Stand from) {
        return Math.abs(from.feet() - Math.round(from.feet())) <= 0.01 && !view.get(from.cell()).climbable();
    }

    /**
     * @return where the bot stands after jumping and placing a block at the cell below itself, null if this is not possible
     */
    public Stand lift(Stand from, Cell cell) {
        Stand stand = new Stand(cell, cell.y() + 1.0);
        boolean below = cell.x() == from.cell().x() && cell.z() == from.cell().z() && cell.y() == Math.round(from.feet());
        return below && isExtendable(from) && view.get(cell).isFree() && isFree(cell, from.feet(), stand.feet() + Stand.BODY_HEIGHT) ? stand : null;
    }

    private boolean isFree(Cell column, double from, double to) {
        // A block can be higher than one, like fences
        for (int y = (int) Math.floor(from) - 1; y < to; y++) {
            BlockShape shape = view.get(column.x(), y, column.z());
            if (shape.blocksBody(from - y, to - y)) return false;
            if (shape.hazard() && y + 1 > from) return false;
        }
        return true;
    }

    private boolean isCrossable(Cell column, BlockFace side, double from, double to) {
        for (int y = (int) Math.floor(from) - 1; y < to; y++) {
            if (view.get(column.x(), y, column.z()).blocksCrossing(side, from - y, to - y)) return false;
        }
        return true;
    }

    /**
     * @return everywhere a bot can go with a single step
     */
    public List<Stand> neighbours(Stand from) {
        List<Stand> neighbours = new ArrayList<>();
        Cell cell = from.cell();
        int highest = (int) Math.floor(from.feet() + MAX_CLIMB);
        int lowest = (int) Math.floor(from.feet() - MAX_FALL) - 1;
        boolean door = !doors(cell, cell.y() - 1, cell.y() + 3).isEmpty();
        addNeighbour(neighbours, from, new Cell(cell.x(), cell.y() + 1, cell.z()), door);
        addNeighbour(neighbours, from, new Cell(cell.x(), cell.y() - 1, cell.z()), door);
        for (BlockFace side : SIDES) {
            Cell column = new Cell(cell.x() + side.getModX(), cell.y(), cell.z() + side.getModZ());
            boolean anyDoor = door || !doors(column, lowest, highest + 3).isEmpty();
            for (int y = highest; y >= lowest; y--) {
                addNeighbour(neighbours, from, new Cell(column.x(), y, column.z()), anyDoor);
            }
        }
        return neighbours;
    }

    private void addNeighbour(List<Stand> neighbours, Stand from, Cell cell, boolean door) {
        Stand stand = stand(cell);
        if (stand != null && canStep(from, stand)) {
            neighbours.add(stand);
            return;
        }
        if (!door) return;

        List<Cell> opening = opening(from, cell);
        if (opening != null) neighbours.add(toggled(opening).stand(cell));
    }

    /**
     * @param target what the goal is about, gives the search a direction
     * @param blocks how many blocks may be used to cross gaps
     * @return the shortest way to a matching stand, null if none was found
     */
    public Route find(Stand start, Cell target, int blocks, Predicate<Stand> goal) {
        return find(start, target, blocks, goal, new HashSet<>());
    }

    /**
     * @param visited gets everywhere the bot can go if there is no way, should be empty
     */
    public Route find(Stand start, Cell target, int blocks, Predicate<Stand> goal, Set<Cell> visited) {
        // Of several shortest ways the one with the most corners, because bots walk diagonally there
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.<Node>comparingInt(node -> node.cost + distance(node.stand.cell(), target))
                .thenComparingInt(node -> -node.corners));
        open.add(new Node(start, null, false, 0, 0));

        while (!open.isEmpty() && (blocks == 0 || visited.size() < MAX_BUILD_VISITS)) {
            Node current = open.poll();
            if (!visited.add(current.stand.cell())) continue;
            if (goal.test(current.stand)) return new Route(current.steps(), current.cost);

            for (Stand next : neighbours(current.stand)) {
                if (!visited.contains(next.cell())) open.add(new Node(next, current, false, current.cost + cost(current.stand, next), current.blocks));
            }
            if (current.blocks < blocks) addExtensions(open, current);
        }
        return null;
    }

    /**
     * Much faster than looking for a way to each of them.
     *
     * @param reached whether the target can be reached from a stand, only called for those close to it
     * @return the costs of the shortest ways to all targets, without those there is no way to
     */
    public Map<Cell, Integer> costs(Stand start, Collection<Cell> targets, BiPredicate<Stand, Cell> reached) {
        Map<Cell, Integer> costs = new HashMap<>();
        Set<Cell> remaining = new HashSet<>(targets);
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingInt(node -> node.cost));
        Set<Cell> visited = new HashSet<>();
        open.add(new Node(start, null, false, 0, 0));

        while (!open.isEmpty() && !remaining.isEmpty()) {
            Node current = open.poll();
            if (!visited.add(current.stand.cell())) continue;

            remaining.removeIf(target -> {
                if (!isNear(current.stand.cell(), target) || !reached.test(current.stand, target)) return false;
                costs.put(target, current.cost);
                return true;
            });
            for (Stand next : neighbours(current.stand)) {
                if (!visited.contains(next.cell())) open.add(new Node(next, current, false, current.cost + cost(current.stand, next), 0));
            }
        }
        return costs;
    }

    private static boolean isNear(Cell cell, Cell target) {
        return Math.abs(cell.x() - target.x()) <= REACH && Math.abs(cell.z() - target.z()) <= REACH && Math.abs(cell.y() - target.y()) <= REACH + 2;
    }

    private int cost(Stand from, Stand next) {
        int cost = view.get(next.cell()) == BlockShape.WATER ? 1 + SWIM_COST : 1;
        return avoided.test(next) || isDrop(from, next) ? cost + AVOID_COST : cost;
    }

    /**
     * @return whether the step leads down so far that there is no direct way back
     */
    public boolean isDrop(Stand from, Stand next) {
        return from.feet() - next.feet() > MAX_CLIMB && !view.get(next.cell()).climbable();
    }

    /**
     * @return whether the bot cannot simply go back somewhere on the way, for example after jumping down or into deep water
     */
    public boolean isOneWay(Stand from, List<Step> path) {
        Stand previous = from;
        boolean built = false;
        for (Step step : path) {
            // The view does not contain blocks which will be placed on the way
            boolean oneWay = step.build() || built ? isDrop(previous, step.stand()) : opening(step.stand(), previous.cell()) == null;
            if (oneWay) return true;
            previous = step.stand();
            built = step.build();
        }
        return false;
    }

    private void addExtensions(PriorityQueue<Node> open, Node current) {
        Cell cell = current.stand.cell();
        int floor = (int) Math.round(current.stand.feet()) - 1;
        addExtension(open, current, new Cell(cell.x(), floor + 1, cell.z()));
        for (BlockFace side : SIDES) {
            addExtension(open, current, new Cell(cell.x() + side.getModX(), floor, cell.z() + side.getModZ()));
        }
    }

    private void addExtension(PriorityQueue<Node> open, Node current, Cell cell) {
        Stand stand = extend(current.stand, cell);
        if (stand != null) open.add(new Node(stand, current, true, current.cost + 1 + BUILD_COST, current.blocks + 1));
    }

    private static int distance(Cell cell, Cell target) {
        return Math.max(0, Math.abs(cell.x() - target.x()) + Math.abs(cell.z() - target.z()) - REACH);
    }

    /**
     * @param stand where to go
     * @param build whether a block has to be placed first to stand on
     */
    public record Step(Stand stand, boolean build) {
    }

    /**
     * @param steps without the start, empty if already there
     * @param cost in steps, building counts as several
     */
    public record Route(List<Step> steps, int cost) {
    }

    private static class Node {

        private final Stand stand;
        private final Node previous;
        private final boolean build;
        private final int cost;
        private final int blocks;
        private final int corners;

        private Node(Stand stand, Node previous, boolean build, int cost, int blocks) {
            this.stand = stand;
            this.previous = previous;
            this.build = build;
            this.cost = cost;
            this.blocks = blocks;
            this.corners = previous == null ? 0 : previous.corners + (isCorner() ? 1 : 0);
        }

        private boolean isCorner() {
            if (previous.previous == null) return false;

            Cell first = previous.previous.stand.cell();
            return first.x() != stand.cell().x() && first.z() != stand.cell().z();
        }

        private List<Step> steps() {
            LinkedList<Step> steps = new LinkedList<>();
            for (Node node = this; node.previous != null; node = node.previous) {
                steps.addFirst(new Step(node.stand, node.build));
            }
            return steps;
        }
    }
}
