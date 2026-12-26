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

import de.steamwar.fightsystem.ai.nav.BlockShape;
import de.steamwar.fightsystem.ai.nav.BlockView;
import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.ai.nav.Navigator;
import de.steamwar.fightsystem.ai.nav.Stand;

import java.util.*;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Finds a {@link LoadOrder} backwards: What can still be placed when everything else is there already comes last. Everything
 * below the bot is placed column by column, so that it can walk on the last one to reach the next. Those above it follow on the
 * way back, unless some of them can only be reached by standing on others.
 */
class LoadPlanner {

    /** How far around the blocks a bot looks for places to stand */
    private static final int MARGIN = 6;
    /** How far up and down a block matters for a single step */
    private static final int STEP_HEIGHT = 5;
    /** How often to try again with those which were left over */
    private static final int MAX_ROUNDS = 4;

    private final BlockView machine;
    private final Predicate<Cell> anchored;
    /** Where the bot has to be able to go afterwards, null if there is no such place */
    private final Stand start;

    /** Those which are not planned yet, they will already be there */
    private final Set<Cell> placed;
    private final BlockView view;
    private final Navigator navigator;
    private final Predicate<Cell> area;
    /** Steps between the stands with all the placed blocks */
    private final Map<Stand, List<Stand>> steps = new HashMap<>();

    private final LoadOrder order;
    /** Those of the current group, null if the start is unknown */
    private TntBoxes boxes;
    private int layer = 1;

    /**
     * @param machine without any of the blocks
     * @param anchored whether something else than the blocks holds the block there
     * @param start where the bot has to be able to go afterwards, null if there is no such place
     * @param groups blocks which are placed together, one group after another
     */
    static LoadOrder plan(BlockView machine, Predicate<Cell> changeable, Predicate<Cell> anchored, Stand start, List<Set<Cell>> groups) {
        LoadOrder order = plan(machine, changeable, anchored, start, groups, false);
        boolean wide = start != null && groups.stream().anyMatch(group -> new TntBoxes(group, start, Set.of()).isWide());
        return wide ? order.withShared(plan(machine, changeable, anchored, start, groups, true)) : order;
    }

    private static LoadOrder plan(BlockView machine, Predicate<Cell> changeable, Predicate<Cell> anchored, Stand start, List<Set<Cell>> groups, boolean shared) {
        LoadPlanner planner = new LoadPlanner(machine, changeable, anchored, start, groups);
        groups.reversed().forEach(group -> {
            planner.plan(group, shared);
            if (start != null && !shared) planner.findHidden(group);
        });
        return planner.order;
    }

    /**
     * @param placed the TNT, nobody can stand there when triggering
     * @param from where the bot is, can be null
     * @return the place nearest to the trigger, outside of the cannon if possible. Also one without a way there if there is no other, null if there is none
     */
    static Stand start(BlockView machine, Predicate<Cell> changeable, Set<Cell> placed, Cell trigger, Stand from) {
        Chamber chamber = new Chamber(placed);
        Stand outside = start(machine, changeable, placed, trigger, from, stand -> !chamber.contains(stand));
        return outside != null ? outside : start(machine, changeable, placed, trigger, from, stand -> true);
    }

    private static Stand start(BlockView machine, Predicate<Cell> changeable, Set<Cell> placed, Cell trigger, Stand from, Predicate<Stand> allowed) {
        BlockView full = (x, y, z) -> placed.contains(new Cell(x, y, z)) ? BlockShape.SOLID : machine.get(x, y, z);
        Predicate<Stand> goal = stand -> allowed.test(stand) && !placed.contains(stand.cell()) && placed.stream().noneMatch(stand::occupies) && BotBody.touches(full, stand, trigger);
        Navigator navigator = new Navigator(machine, changeable);
        List<Stand> nearest = IntStream.rangeClosed(-STEP_HEIGHT, STEP_HEIGHT).boxed()
                .flatMap(x -> IntStream.rangeClosed(-STEP_HEIGHT, STEP_HEIGHT).boxed()
                        .flatMap(y -> IntStream.rangeClosed(-STEP_HEIGHT, STEP_HEIGHT).mapToObj(z -> new Cell(trigger.x() + x, trigger.y() + y, trigger.z() + z))))
                .map(navigator::stand)
                .filter(stand -> stand != null && goal.test(stand))
                .sorted(Comparator.<Stand>comparingDouble(stand -> distance(stand, trigger)).thenComparing(stand -> stand.cell().distanceSquared(trigger)))
                .toList();
        if (nearest.isEmpty()) return null;
        if (from == null) return nearest.getFirst();

        // If there is no way to the best one, all others with a way are known afterwards
        Stand best = nearest.getFirst();
        Set<Cell> visited = new HashSet<>();
        if (navigator.find(from, best.cell(), 0, best::equals, visited) != null) return best;
        return nearest.stream().filter(stand -> visited.contains(stand.cell())).findFirst().orElse(best);
    }

    /**
     * @return how far the trigger is away from the body, those between the feet and the head are only as far as they are to the side
     */
    private static double distance(Stand stand, Cell trigger) {
        double dx = trigger.x() + 0.5 - stand.centerX();
        double dz = trigger.z() + 0.5 - stand.centerZ();
        double dy = Math.max(0, Math.max(stand.feet() - trigger.y() - 1, trigger.y() - stand.feet() - Stand.BODY_HEIGHT));
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * @param height of the feet when triggering, being able to touch the trigger from inside of the cannon is not enough
     */
    static Predicate<Stand> outside(BlockView view, Cell trigger, double height) {
        return stand -> stand.feet() >= height && BotBody.touches(view, stand, trigger);
    }

    /**
     * @param view what the bot knows
     * @param block about to be placed by a bot at the stand
     * @param missing TNT which still has to be placed, the bot can use it to get out of a ditch
     * @return whether the bot still gets to the trigger afterwards
     */
    static boolean canReturn(BlockView view, Predicate<Cell> changeable, Stand stand, Cell block, Cell trigger, double height, Set<Cell> missing) {
        return canReturn(view, changeable, stand, block, trigger, height, missing, new HashSet<>());
    }

    /**
     * @param lockedUp gets all places without a way back if there is none from the stand
     */
    static boolean canReturn(BlockView view, Predicate<Cell> changeable, Stand stand, Cell block, Cell trigger, double height, Set<Cell> missing, Set<Cell> lockedUp) {
        BlockView after = (x, y, z) -> x == block.x() && y == block.y() && z == block.z() ? BlockShape.SOLID : view.get(x, y, z);
        return canReach(after, changeable, stand.occupies(block) ? new Stand(block, block.y() + 1.0) : stand, trigger, height, missing, lockedUp);
    }

    /**
     * @param missing TNT which still has to be placed, the bot can use it to get out of a ditch
     */
    static boolean canReach(BlockView view, Predicate<Cell> changeable, Stand from, Cell trigger, double height, Set<Cell> missing) {
        return canReach(view, changeable, from, trigger, height, missing, new HashSet<>());
    }

    private static boolean canReach(BlockView view, Predicate<Cell> changeable, Stand from, Cell trigger, double height, Set<Cell> missing, Set<Cell> lockedUp) {
        Predicate<Stand> goal = outside(view, trigger, height);
        if (new Navigator(view, changeable).find(from, trigger, 0, goal, lockedUp) != null) return true;
        if (missing.isEmpty()) return false;

        // Doors can be opened, but nothing except for the TNT may be placed
        Navigator loading = new Navigator(view, cell -> view.get(cell).isFree() ? missing.contains(cell) : changeable.test(cell));
        return loading.find(from, trigger, missing.size(), goal) != null;
    }

    /**
     * @param path where the bot wants to go
     * @param trigger null if there is none
     * @param height of the feet when triggering, null if it is not known
     * @param missing TNT which still has to be placed, the bot can use it to get out of a ditch
     * @return all places the bot could not get away from anymore at the end of the way, empty if it gets back
     */
    static Set<Cell> trap(BlockView view, Predicate<Cell> changeable, Stand from, List<Navigator.Step> path, Cell trigger, Double height, Set<Cell> missing) {
        Navigator navigator = new Navigator(view, changeable);
        if (!navigator.isOneWay(from, path)) return Set.of();

        Stand end = path.getLast().stand();
        Set<Cell> lockedUp = new HashSet<>();
        if (navigator.find(end, from.cell(), 0, stand -> stand.cell().equals(from.cell()), lockedUp) != null) return Set.of();
        if (trigger == null || height == null) return lockedUp;
        return canReach(view, changeable, end, trigger, height, missing) ? Set.of() : lockedUp;
    }

    /**
     * @param view what the bot knows
     * @param breakable TNT the bot may take out of the cannon
     * @return the next TNT to break to get to the trigger, null if there is already a way or this does not help
     */
    static Cell obstacle(BlockView view, Predicate<Cell> changeable, Stand from, Cell trigger, double height, Predicate<Cell> breakable) {
        Predicate<Stand> outside = outside(view, trigger, height);
        if (new Navigator(view, changeable).find(from, trigger, 0, outside) != null) return null;

        // The TNT below is still useful to stand on
        for (int lowest : new int[]{(int) Math.round(from.feet()), Integer.MIN_VALUE}) {
            Predicate<Cell> removed = cell -> cell.y() >= lowest && breakable.test(cell) && !view.get(cell).isFree();
            BlockView opened = (x, y, z) -> removed.test(new Cell(x, y, z)) ? flooded(view, new Cell(x, y, z)) : view.get(x, y, z);
            Navigator.Route route = new Navigator(opened, changeable).find(from, trigger, 0, outside);
            if (route == null) continue;

            Stand previous = from;
            for (Navigator.Step step : route.steps()) {
                Cell inTheWay = passed(previous, step.stand()).filter(removed).findFirst().orElse(null);
                if (inTheWay != null) return inTheWay;
                previous = step.stand();
            }
        }
        return null;
    }

    /**
     * @param changeable where the bot may place TNT
     * @param breakable TNT the bot may take out of the cannon
     * @param tnt how many the bot may place to climb up
     * @return the way out of a pit, TNT above the bot has to be removed on the way. Null if there is none
     */
    static List<Navigator.Step> wayOut(BlockView view, Predicate<Cell> changeable, Stand from, Cell trigger, double height, Predicate<Cell> breakable, int tnt) {
        Predicate<Stand> outside = outside(view, trigger, height);
        Navigator.Route route = new Navigator(view, changeable).find(from, trigger, tnt, outside);
        if (route != null) return route.steps();

        // The TNT below is still useful to stand on
        long lowest = Math.round(from.feet());
        BlockView opened = (x, y, z) -> y >= lowest && breakable.test(new Cell(x, y, z)) && !view.get(x, y, z).isFree() ? flooded(view, new Cell(x, y, z)) : view.get(x, y, z);
        route = new Navigator(opened, changeable).find(from, trigger, tnt, outside);
        return route == null ? null : route.steps();
    }

    /**
     * @return what is there after the block was removed, water flows in from everywhere except for below
     */
    private static BlockShape flooded(BlockView view, Cell cell) {
        return cell.neighbours().anyMatch(near -> near.y() >= cell.y() && view.get(near) == BlockShape.WATER) ? BlockShape.WATER : BlockShape.EMPTY;
    }

    /**
     * @return everything the body goes through with a single step
     */
    static Stream<Cell> passed(Stand from, Stand to) {
        double top = Math.max(from.feet(), to.feet()) + Stand.BODY_HEIGHT;
        return Stream.of(from, to).flatMap(stand -> IntStream.iterate((int) Math.floor(stand.feet() + 0.01), y -> y < top, y -> y + 1)
                .mapToObj(y -> new Cell(stand.cell().x(), y, stand.cell().z())));
    }

    private LoadPlanner(BlockView machine, Predicate<Cell> changeable, Predicate<Cell> anchored, Stand start, List<Set<Cell>> groups) {
        this.machine = machine;
        this.anchored = anchored;
        this.start = start;
        this.placed = groups.stream().flatMap(Set::stream).collect(Collectors.toCollection(LinkedHashSet::new));
        this.view = (x, y, z) -> placed.contains(new Cell(x, y, z)) ? BlockShape.SOLID : this.machine.get(x, y, z);
        this.navigator = new Navigator(view, changeable);
        this.area = area(Stream.concat(placed.stream(), Stream.ofNullable(start).map(Stand::cell)).toList());
        this.order = new LoadOrder(anchored, start, placed.stream().filter(this::isRoofed).collect(Collectors.toSet()));
    }

    private boolean isRoofed(Cell cell) {
        return new Navigator((x, y, z) -> x == cell.x() && y == cell.y() && z == cell.z() ? BlockShape.SOLID : machine.get(x, y, z)).stand(cell) == null;
    }

    private static Predicate<Cell> area(List<Cell> cells) {
        IntSummaryStatistics x = cells.stream().mapToInt(Cell::x).summaryStatistics();
        IntSummaryStatistics y = cells.stream().mapToInt(Cell::y).summaryStatistics();
        IntSummaryStatistics z = cells.stream().mapToInt(Cell::z).summaryStatistics();
        return cell -> isNear(x, cell.x()) && isNear(y, cell.y()) && isNear(z, cell.z());
    }

    private static boolean isNear(IntSummaryStatistics range, int value) {
        return value >= range.getMin() - MARGIN && value <= range.getMax() + MARGIN;
    }

    private void plan(Set<Cell> group, boolean shared) {
        Set<Cell> before = new LinkedHashSet<>(placed);
        int firstLayer = layer;
        if (start != null) {
            boxes = new TntBoxes(group, start, order.getRoofed());
            Comparator<Cell> levels = boxes.order(shared);
            // Those which can only be reached while standing on certain others
            Set<Cell> difficult = new LinkedHashSet<>();
            for (int i = 0; i < MAX_ROUNDS; i++) {
                if (!difficult.isEmpty()) planAll(group, difficult, towards(Set.copyOf(difficult)), true);
                Set<Cell> left = planAll(group, group, levels, true);
                if (left.isEmpty()) return;

                difficult.addAll(left);
                reset(group, before, firstLayer);
            }
        }

        // Some can only be reached from the ones below them
        Set<Cell> left = planAll(group, group, Comparator.comparing(Cell::y), false);
        if (!left.isEmpty()) planRest(left);
    }

    /**
     * Several bots load different chambers at the same time, so everybody has to know which ones close the way to others.
     */
    private void findHidden(Set<Cell> group) {
        TntBoxes chambers = new TntBoxes(group, start, order.getRoofed());
        Set<TntBoxes.Box> all = chambers.all();
        if (all.size() < 2) return;

        Set<Cell> before = new LinkedHashSet<>(placed);
        for (TntBoxes.Box chamber : all) {
            Map<Boolean, Set<Cell>> parts = parts(chambers, chamber);
            // The bots stand on the floor of a chamber while they load the rest
            for (boolean floor : new boolean[]{true, false}) {
                Set<Cell> present = new HashSet<>(before);
                if (!floor) present.addAll(parts.get(true));
                findHidden(chambers, chamber, parts.get(floor), present);
            }
        }
        placed.clear();
        placed.addAll(before);
        steps.clear();
    }

    private void findHidden(TntBoxes chambers, TntBoxes.Box chamber, Set<Cell> part, Set<Cell> present) {
        List<TntBoxes.Box> others = chambers.all().stream().filter(other -> other != chamber).toList();
        Map<TntBoxes.Box, Set<Cell>> floors = new HashMap<>();
        others.forEach(other -> floors.put(other, parts(chambers, other).get(true)));
        Set<Cell> floor = union(floors.values());

        // The way to a chamber can lead over the TNT of another one
        Set<Cell> free = touchable(part, present, Set.of());
        Set<Cell> elevated = without(touchable(part, present, floor), free);
        Set<Cell> reachable = union(List.of(free, elevated));
        findNeeded(elevated, present, floors);

        Set<Cell> together = without(reachable, touchable(reachable, present, union(others.stream().map(TntBoxes.Box::cells).toList())));
        if (together.isEmpty()) return;

        boolean found = false;
        for (TntBoxes.Box other : others) {
            Set<Cell> behindFloor = without(together, union(List.of(elevated, touchable(together, present, floors.get(other)))));
            Set<Cell> behind = without(together, union(List.of(touchable(together, present, other.cells()), touchable(together, present, union(List.of(floor, other.cells()))))));
            floors.get(other).forEach(cell -> order.hide(cell, behindFloor));
            parts(chambers, other).get(false).forEach(cell -> order.hide(cell, behind));
            found |= !behind.isEmpty();
        }
        // Only all of them together close the way
        if (!found) others.stream().flatMap(other -> parts(chambers, other).get(false).stream()).forEach(cell -> order.hide(cell, together));
    }

    /**
     * @param elevated those which can only be reached while standing on the floors of other chambers
     */
    private void findNeeded(Set<Cell> elevated, Set<Cell> present, Map<TntBoxes.Box, Set<Cell>> floors) {
        if (elevated.isEmpty()) return;

        Set<Cell> left = new HashSet<>(elevated);
        floors.forEach((other, floor) -> {
            Set<Cell> needing = without(elevated, touchable(elevated, present, without(union(floors.values()), floor)));
            needing.forEach(cell -> order.hide(cell, floor));
            left.removeAll(needing);
        });
        // One of several is enough, but nobody knows which one is first
        left.forEach(cell -> order.hide(cell, union(floors.values())));
    }

    private static Set<Cell> union(Collection<Set<Cell>> parts) {
        return parts.stream().flatMap(Set::stream).collect(Collectors.toSet());
    }

    /**
     * @return what is below the feet of the bots, and the rest
     */
    private static Map<Boolean, Set<Cell>> parts(TntBoxes chambers, TntBoxes.Box chamber) {
        return chamber.cells().stream().collect(Collectors.partitioningBy(chambers::isBelow, Collectors.toSet()));
    }

    private static Set<Cell> without(Set<Cell> cells, Set<Cell> removed) {
        return cells.stream().filter(cell -> !removed.contains(cell)).collect(Collectors.toSet());
    }

    /**
     * @return those which can be placed while the others are there, if possible from where the bot gets back
     */
    private Set<Cell> touchable(Set<Cell> cells, Set<Cell> present, Set<Cell> others) {
        if (cells.isEmpty()) return Set.of();

        placed.clear();
        placed.addAll(present);
        placed.addAll(others);
        steps.clear();
        Set<Stand> stands = stands(Set.of(), true);
        return cells.stream().filter(cell -> isTouchable(stands, cell)).collect(Collectors.toSet());
    }

    private void reset(Set<Cell> group, Set<Cell> before, int firstLayer) {
        placed.addAll(before);
        steps.clear();
        order.forget(group);
        layer = firstLayer;
    }

    /**
     * Whatever is around the cells comes after them, everything further away can be used to stand on.
     */
    private static Comparator<Cell> towards(Set<Cell> cells) {
        return Comparator.<Cell>comparingDouble(cell -> cells.stream().mapToDouble(cell::distanceSquared).min().orElseThrow()).reversed();
    }

    /**
     * @param wanted when to stop, everything of the group is planned until these are done
     * @param levels which ones should be placed first
     * @param careful whether bots may only get locked up below the start, where they can load their way out
     * @return those of the wanted ones for which no order was found
     */
    private Set<Cell> planAll(Set<Cell> group, Set<Cell> wanted, Comparator<Cell> levels, boolean careful) {
        Set<Cell> left = new LinkedHashSet<>(group);
        left.retainAll(placed);
        while (wanted.stream().anyMatch(left::contains)) {
            // Better a bot which has to load its way out than one which cannot reach the block at all
            if (!planLast(left, levels, true, cell -> true) && !planLast(left, levels, false, cell -> !careful || cell.y() < start.feet())) break;
        }
        left.retainAll(wanted);
        return left;
    }

    /**
     * @param returning whether a bot must be able to get back from where it places them
     * @return whether some of the blocks can be placed last
     */
    private boolean planLast(Set<Cell> left, Comparator<Cell> levels, boolean returning, Predicate<Cell> allowed) {
        Set<Stand> stands = stands(Set.of(), returning);
        Map<Cell, List<Cell>> possible = left.stream()
                .filter(allowed)
                .filter(cell -> isTouchable(stands, cell))
                .collect(Collectors.groupingBy(cell -> cell, () -> new TreeMap<>(levels.reversed()), Collectors.toList()));
        // Another chamber can be in the way, but within each of them the order should stay the same
        Map<TntBoxes.Box, Cell> ends = new HashMap<>();
        if (boxes != null) left.forEach(cell -> ends.merge(boxes.get(cell), cell, BinaryOperator.maxBy(levels)));
        List<List<Cell>> inOrder = possible.values().stream()
                .sorted(Comparator.comparing(level -> boxes != null && level.stream().noneMatch(cell -> levels.compare(cell, ends.get(boxes.get(cell))) == 0)))
                .toList();
        for (List<Cell> level : inOrder) {
            // They may not be there yet, so nobody can stand on them
            Set<Stand> without = stands(Set.copyOf(level), returning);
            // All of them at first, whoever is placed before the others must not be in their way
            List<Cell> touchable = level.stream().filter(cell -> isTouchable(without, cell)).toList();
            List<Cell> last = touchable.stream().filter(this::remove).toList();
            if (last.isEmpty()) continue;

            Set<Cell> from = without.stream().map(Stand::cell).collect(Collectors.toSet());
            last.forEach(cell -> order.put(cell, layer, from));
            // Whoever is down there cannot place the rest from outside, but gets up with it
            int bottom = level.getFirst().y();
            if (!returning) order.allowEverywhere(bottom, Math.max(bottom, start.cell().y()));
            layer++;
            last.forEach(left::remove);
            return true;
        }
        return false;
    }

    /**
     * There is no perfect order for these. Those which can be reached now go first, the others may need the rest to stand on.
     */
    private void planRest(Set<Cell> left) {
        placed.removeAll(left);
        steps.clear();
        Set<Stand> stands = stands(Set.of(), false);
        int lowest = left.stream().mapToInt(Cell::y).min().orElseThrow();
        int highest = left.stream().mapToInt(Cell::y).max().orElseThrow();
        for (Cell cell : left) {
            order.put(cell, start == null || isTouchable(stands, cell) ? layer + highest - cell.y() : lowest - cell.y());
        }
        layer += highest - lowest + 1;
    }

    /**
     * @return false if the block holds another one
     */
    private boolean remove(Cell cell) {
        long floating = floating();
        placed.remove(cell);
        if (floating() > floating) {
            placed.add(cell);
            return false;
        }
        steps.keySet().removeIf(stand -> Math.abs(stand.cell().x() - cell.x()) <= 1 && Math.abs(stand.cell().z() - cell.z()) <= 1 && Math.abs(stand.cell().y() - cell.y()) <= STEP_HEIGHT);
        return true;
    }

    /**
     * @return how many of the blocks are not connected to anything which holds them
     */
    private long floating() {
        Deque<Cell> open = new ArrayDeque<>(placed.stream().filter(anchored).toList());
        Set<Cell> held = new HashSet<>(open);
        while (!open.isEmpty()) {
            open.poll().neighbours().filter(placed::contains).filter(held::add).forEach(open::add);
        }
        return placed.size() - (long) held.size();
    }

    private boolean isTouchable(Set<Stand> stands, Cell cell) {
        return stands.stream().anyMatch(stand -> !stand.occupies(cell) && BotBody.touches(view, stand, cell));
    }

    /**
     * @param missing blocks nobody can stand on
     * @param returning whether there must be a way back to the start
     */
    private Set<Stand> stands(Set<Cell> missing, boolean returning) {
        if (start == null) return Set.of();

        Map<Stand, List<Stand>> back = new HashMap<>();
        Set<Stand> reachable = reachable(stand -> {
            List<Stand> next = steps.computeIfAbsent(stand, from -> navigator.neighbours(from).stream().filter(to -> area.test(to.cell())).toList())
                    .stream().filter(to -> !missing.contains(to.cell())).toList();
            next.forEach(to -> back.computeIfAbsent(to, key -> new ArrayList<>()).add(stand));
            return next;
        });
        return returning ? reachable(stand -> back.getOrDefault(stand, List.of())) : reachable;
    }

    private Set<Stand> reachable(Function<Stand, List<Stand>> next) {
        Set<Stand> reachable = new HashSet<>(Set.of(start));
        Deque<Stand> open = new ArrayDeque<>(reachable);
        while (!open.isEmpty()) {
            for (Stand stand : next.apply(open.poll())) {
                if (reachable.add(stand)) open.add(stand);
            }
        }
        return reachable;
    }
}
