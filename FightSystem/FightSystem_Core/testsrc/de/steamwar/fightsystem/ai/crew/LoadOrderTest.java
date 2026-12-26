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
import de.steamwar.fightsystem.ai.nav.Knowledge;
import de.steamwar.fightsystem.ai.nav.MachineMap;
import de.steamwar.fightsystem.ai.nav.Navigator;
import de.steamwar.fightsystem.ai.nav.Ray;
import de.steamwar.fightsystem.ai.nav.Stand;
import de.steamwar.fightsystem.utils.Region;
import org.bukkit.util.BoundingBox;
import org.junit.Test;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class LoadOrderTest {

    /** The bot comes from the open end at x = 0 */
    private static final Stand START = new Stand(new Cell(0, 0, 0), 1);

    /** One block wide and two high */
    private static BlockView tunnel(int length) {
        return (x, y, z) -> z == 0 && y >= 1 && y <= 2 && x >= 0 && x <= length ? BlockShape.EMPTY : BlockShape.SOLID;
    }

    private static Set<Cell> column(int from, int to, int y) {
        return IntStream.rangeClosed(from, to).mapToObj(x -> new Cell(x, y, 0)).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static LoadOrder plan(BlockView view, Stand start, List<Set<Cell>> steps) {
        Set<Cell> all = steps.stream().flatMap(Set::stream).collect(Collectors.toSet());
        return LoadPlanner.plan(view, cell -> true, cell -> cell.neighbours().anyMatch(near -> !all.contains(near) && view.get(near).carries()), start, steps);
    }

    private static final Cell TRIGGER = new Cell(-1, 2, 0);

    /**
     * Loads like a single bot which always takes the first block it may place.
     */
    private static List<Cell> load(BlockView view, LoadOrder order, Set<Cell> cells) {
        List<Cell> loaded = new ArrayList<>();
        Stand bot = START;
        while (loaded.size() < cells.size()) {
            BlockView now = (x, y, z) -> loaded.contains(new Cell(x, y, z)) ? BlockShape.SOLID : view.get(x, y, z);
            int layer = cells.stream().filter(cell -> !loaded.contains(cell)).mapToInt(order::layer).max().orElseThrow();
            Cell next = cells.stream().filter(cell -> !loaded.contains(cell) && order.layer(cell) == layer && order.isHeld(cell, loaded::contains)).findFirst().orElse(null);
            assertNotNull("Nothing to hold on to", next);
            Navigator navigator = new Navigator(now);
            Navigator.Route route = navigator.find(bot, next, 0, stand -> (!stand.occupies(next) || navigator.lift(stand, next) != null) && order.allows(next, stand.cell()) && BotBody.touches(now, stand, next)
                    && LoadPlanner.canReturn(now, any -> true, stand, next, TRIGGER, START.feet(), missing(cells, loaded, next)));
            assertNotNull("No way to " + next + " after " + loaded, route);
            if (!route.steps().isEmpty()) bot = route.steps().getLast().stand();
            if (bot.occupies(next)) bot = navigator.lift(bot, next);
            loaded.add(next);
        }
        BlockView full = (x, y, z) -> loaded.contains(new Cell(x, y, z)) ? BlockShape.SOLID : view.get(x, y, z);
        assertNotNull("Locked up", new Navigator(full).find(bot, START.cell(), 0, stand -> stand.cell().equals(START.cell())));
        return loaded;
    }

    private static Set<Cell> missing(Set<Cell> cells, List<Cell> loaded, Cell next) {
        return cells.stream().filter(cell -> !loaded.contains(cell) && !cell.equals(next)).collect(Collectors.toSet());
    }

    @Test
    public void neverLosesTheWayToTheTrigger() {
        BlockView tunnel = tunnel(12);
        Cell block = new Cell(6, 2, 0);
        assertTrue("Before it", LoadPlanner.canReturn(tunnel, any -> true, new Stand(new Cell(4, 0, 0), 1), block, TRIGGER, START.feet(), Set.of()));
        assertFalse("Behind it", LoadPlanner.canReturn(tunnel, any -> true, new Stand(new Cell(8, 0, 0), 1), block, TRIGGER, START.feet(), Set.of()));

        BlockView ditch = ditch(3, 3);
        Stand inside = new Stand(new Cell(3, -3, 0), -2);
        Cell beside = new Cell(4, -2, 1);
        assertFalse("Still too deep", LoadPlanner.canReturn(ditch, any -> true, inside, beside, TRIGGER, START.feet(), Set.of()));
        assertTrue("Loads its way up", LoadPlanner.canReturn(ditch, any -> true, inside, beside, TRIGGER, START.feet(), box("2,-2,0", "2,-1,0")));
    }

    @Test
    public void fillsATunnelFromTheEnd() {
        BlockView tunnel = tunnel(12);
        Set<Cell> cells = Stream.concat(column(3, 12, 1).stream(), column(3, 12, 2).stream()).collect(Collectors.toCollection(LinkedHashSet::new));
        List<Cell> loaded = load(tunnel, plan(tunnel, START, List.of(cells)), cells);
        assertEquals(12, loaded.getFirst().x());
        assertTrue(loaded.getLast().x() < 8);
    }

    @Test
    public void knowsWhichChamberClosesTheWayToAnother() {
        BlockView tunnel = tunnel(12);
        Set<Cell> near = box("3,1,0", "5,2,0");
        Set<Cell> far = box("8,1,0", "12,2,0");
        LoadOrder order = plan(tunnel, START, List.of(Stream.concat(near.stream(), far.stream()).collect(Collectors.toSet())));
        near.forEach(cell -> assertTrue(order.getHidden(cell).contains(new Cell(12, 1, 0))));
        far.forEach(cell -> assertEquals(Set.of(), order.getHidden(cell)));

        // With enough space beside it nobody has to wait
        BlockView hall = (x, y, z) -> y >= 1 && y <= 3 && x >= 0 && x <= 12 && z >= 0 && z <= 3 ? BlockShape.EMPTY : BlockShape.SOLID;
        LoadOrder free = plan(hall, START, List.of(Stream.concat(near.stream(), far.stream()).collect(Collectors.toSet())));
        near.forEach(cell -> assertEquals(Set.of(), free.getHidden(cell)));
    }

    @Test
    public void walksOverTheFloorOfAnotherChamber() {
        // Two chambers with a door between them, both without a floor
        BlockView machine = (x, y, z) -> z >= 0 && z <= 1 && (y >= 1 && y <= 2 && x >= 0 && x <= 10 || y >= -1 && y <= 3 && x >= 3 && x <= 6 || y >= -1 && y <= 2 && x >= 8 && x <= 10) ? BlockShape.EMPTY : BlockShape.SOLID;
        Set<Cell> floor = box("3,-1,0", "6,0,1");
        Set<Cell> above = box("3,1,0", "6,3,1");
        Set<Cell> behind = box("8,-1,0", "10,2,1");
        Set<Cell> all = Stream.of(floor, above, behind).flatMap(Set::stream).collect(Collectors.toCollection(LinkedHashSet::new));
        LoadOrder order = plan(machine, START, List.of(all));
        behind.forEach(cell -> assertTrue("Nothing to stand on for " + cell, order.getHidden(cell).containsAll(floor)));
        above.forEach(cell -> assertTrue("Closes the way: " + cell, order.getHidden(cell).containsAll(behind)));
        floor.forEach(cell -> assertEquals(Set.of(), order.getHidden(cell)));
        assertEquals(all, Set.copyOf(load(machine, order, all)));
    }

    @Test
    public void nothingIsPlacedIntoTheAir() {
        // A chain through a hall which only touches the wall at its far end
        BlockView hall = (x, y, z) -> y >= 1 && y <= 5 && x >= 0 && x <= 5 && Math.abs(z) <= 2 ? BlockShape.EMPTY : BlockShape.SOLID;
        Set<Cell> chain = column(2, 5, 3);
        assertEquals(List.of(new Cell(5, 3, 0), new Cell(4, 3, 0), new Cell(3, 3, 0), new Cell(2, 3, 0)), load(hall, plan(hall, START, List.of(chain)), chain));
    }

    /** Everything between y = 1 and 6, the floor is missing in the middle */
    private static BlockView ditch(int depth, int width) {
        return (x, y, z) -> {
            boolean above = y >= 1 && y <= 6 && x >= 0 && x <= width + 3;
            boolean inside = y <= 0 && y > -depth && x >= 2 && x < 2 + width;
            return z >= 0 && z <= 1 && (above || inside) ? BlockShape.EMPTY : BlockShape.SOLID;
        };
    }

    private static Set<Cell> box(String corner, String otherCorner) {
        return new LinkedHashSet<>(Cell.box(corner, otherCorner));
    }

    @Test
    public void fillsTheDitchFirst() {
        // Too long to reach the far end from the edge, one has to stand on the TNT in the ditch
        BlockView ditch = ditch(2, 12);
        Set<Cell> cells = box("2,-1,0", "13,1,1");
        List<Cell> loaded = load(ditch, plan(ditch, START, List.of(cells)), cells);
        int lastInside = loaded.lastIndexOf(loaded.stream().filter(cell -> cell.y() == -1).reduce((first, last) -> last).orElseThrow());
        int firstAbove = loaded.indexOf(loaded.stream().filter(cell -> cell.y() == 1).findFirst().orElseThrow());
        assertTrue(loaded.toString(), lastInside < firstAbove);
    }

    @Test
    public void buildsColumnsToWalkOn() {
        BlockView ditch = ditch(3, 6);
        Set<Cell> cells = box("2,-2,0", "7,2,0");
        List<Cell> loaded = load(ditch, plan(ditch, START, List.of(cells)), cells);
        List<Cell> expected = new ArrayList<>();
        for (int x = 2; x <= 7; x++) {
            for (int y = -2; y <= 0; y++) expected.add(new Cell(x, y, 0));
        }
        for (int x = 7; x >= 2; x--) {
            for (int y = 2; y >= 1; y--) expected.add(new Cell(x, y, 0));
        }
        assertEquals(expected, loaded);
    }

    /** Two pits behind each other with a wall between them, and space to walk above */
    private static final BlockView CHAMBERS = (x, y, z) -> {
        boolean above = y >= 1 && y <= 2 && x >= 0 && x <= 7;
        boolean inside = y >= -1 && y <= 0 && x >= 2 && x <= 7 && x != 5;
        return z >= 0 && z <= 1 && (above || inside) ? BlockShape.EMPTY : BlockShape.SOLID;
    };

    @Test
    public void standsOnTheFirstChamberToFillTheSecond() {
        Set<Cell> cells = box("2,-1,0", "4,2,1");
        cells.addAll(box("6,-1,0", "7,2,1"));
        List<Cell> loaded = load(CHAMBERS, plan(CHAMBERS, START, List.of(cells)), cells);
        List<Integer> columns = loaded.stream().map(cell -> cell.y() < 1 ? cell.x() : -cell.x()).distinct().toList();
        assertEquals("Below on the way there, above on the way back", List.of(2, 3, 4, 6, 7, -7, -6, -4, -3, -2), columns);
    }

    private static List<Cell> ordered(Set<Cell> cells, boolean shared) {
        return cells.stream().sorted(new TntBoxes(cells, START, Set.of()).order(shared)).toList();
    }

    @Test
    public void spaceAboveCanBeNarrowerThanTheFloor() {
        Set<Cell> cells = box("1,0,1", "3,0,2");
        cells.addAll(box("2,1,1", "3,2,4"));
        List<Cell> loaded = ordered(cells, false);
        assertTrue("The whole floor first", loaded.subList(0, 6).stream().allMatch(cell -> cell.y() == 0));
        assertEquals("Both strips together", List.of(4, 3, 2, 1), way(loaded.subList(6, loaded.size())));
    }

    /**
     * @return where the bot goes, along the z axis, one entry for all blocks next to each other
     */
    private static List<Integer> way(List<Cell> cells) {
        List<Integer> way = new ArrayList<>();
        cells.stream().map(Cell::z).filter(z -> way.isEmpty() || !way.getLast().equals(z)).forEach(way::add);
        return way;
    }

    @Test
    public void finishesAChamberBeforeTheNextOne() {
        // The feet are at 1, so there is TNT below and above them
        Set<Cell> near = box("3,0,1", "3,2,4");
        Set<Cell> far = box("5,0,1", "6,2,4");
        Set<Cell> cells = new LinkedHashSet<>(far);
        cells.addAll(near);
        List<Cell> ordered = ordered(cells, false);
        assertEquals(near, new HashSet<>(ordered.subList(0, near.size())));
        for (List<Cell> chamber : List.of(ordered.subList(0, near.size()), ordered.subList(near.size(), cells.size()))) {
            assertEquals("Below on the way in, above on the way back", List.of(1, 2, 3, 4, 3, 2, 1), way(chamber));
            assertTrue(chamber.subList(0, chamber.size() / 3).stream().allMatch(cell -> cell.y() == 0));
            assertEquals("The space of the bot comes last", 1, chamber.getLast().y());
        }
    }

    @Test
    public void wideChambersAreLoadedInStrips() {
        Set<Cell> cells = box("3,0,1", "7,2,6");
        List<Cell> ordered = ordered(cells, false);
        assertEquals("Two next to each other", box("3,0,1", "4,2,6"), new HashSet<>(ordered.subList(0, 36)));
        assertEquals(box("5,0,1", "6,2,6"), new HashSet<>(ordered.subList(36, 72)));
        assertEquals("The rest", box("7,0,1", "7,2,6"), new HashSet<>(ordered.subList(72, 90)));
        assertEquals("Several bots have their own strips", List.of(1, 2, 3, 4, 5, 6, 5, 4, 3, 2, 1), way(ordered(cells, true)));
    }

    @Test
    public void goesThereInOneStripAndBackInTheNext() {
        assertEquals("Below", List.of(1, 2, 3, 4, 5, 4, 3, 2, 1), way(ordered(box("3,-1,1", "6,0,5"), false)));
        assertEquals("Above", List.of(1, 2, 3, 4, 5, 4, 3, 2, 1), way(ordered(box("3,3,1", "6,4,5"), false)));
        assertEquals("Ends at the trigger", List.of(5, 4, 3, 2, 1), way(ordered(box("3,3,1", "4,4,5"), false)));
    }

    @Test
    public void triggerNextToTheMiddleOfAChamber() {
        assertEquals("One side after the other", List.of(-1, -2, -3, 0, 1, 2, 3, 2, 1, 0, -3, -2, -1), way(ordered(box("3,0,-3", "3,2,3"), false)));
    }

    /** TNT on the floor in front of a pit, everything two wide and with two blocks of space above the floor */
    private static BlockView mortar(int bottom) {
        return (x, y, z) -> z >= 0 && z <= 1 && y <= 2 && x >= 0 && x <= 7 && (y >= 1 || (x >= 5 && y >= bottom)) ? BlockShape.EMPTY : BlockShape.SOLID;
    }

    @Test
    public void fillsThePitBehindTheTntOnTheFloor() {
        for (int bottom = 0; bottom >= -2; bottom--) {
            BlockView mortar = mortar(bottom);
            Set<Cell> cells = box("1,1,0", "3,2,1");
            cells.addAll(box("5," + bottom + ",0", "7,2,1"));
            List<Cell> loaded = load(mortar, plan(mortar, START, List.of(cells)), cells);
            assertTrue("Pit first", loaded.subList(0, 6 * (1 - bottom)).stream().allMatch(cell -> cell.y() < 1));
            assertEquals("Without leaving a ditch", List.of(5, 6, 7), loaded.stream().filter(cell -> cell.y() < 1).map(Cell::x).distinct().toList());
            assertEquals("Then back to what is in the way", List.of(7, 6, 5, 3, 2, 1), loaded.stream().filter(cell -> cell.y() == 1).map(Cell::x).distinct().toList());
        }
    }

    @Test
    public void findsThePlaceAtTheTriggerWithoutAWay() {
        BlockView pit = mortar(-1);
        Set<Cell> cells = box("5,-1,0", "7,2,1");
        Cell trigger = new Cell(0, 3, 0);
        assertEquals("Shortest way", START, LoadPlanner.start(pit, cell -> false, cells, trigger, START));

        // Inside of a wall as far as the plan of the machine knows
        Stand crater = new Stand(new Cell(20, 0, 0), 1);
        for (Stand from : Arrays.asList(crater, null)) {
            assertEquals(START, LoadPlanner.start(pit, cell -> false, cells, trigger, from));
        }
        assertNull(LoadPlanner.start(pit, cell -> false, cells, new Cell(30, 30, 30), START));
    }

    @Test
    public void loadsLowChambersFromTheBackNoMatterFromWhereTheyAreTriggered() {
        // The bot can also trigger it from the step in front of the entrance, but only stands on the lower half inside
        BlockView chamber = (x, y, z) -> z < 0 || z > 1 || x < -4 || x > 3 ? BlockShape.SOLID
                : x >= 0 ? (y >= 1 && y <= 4 ? BlockShape.EMPTY : BlockShape.SOLID)
                : y > (x < -2 ? 3 : 2) ? BlockShape.EMPTY : BlockShape.SOLID;
        Set<Cell> cells = box("0,1,0", "3,4,1");
        for (Stand start : List.of(new Stand(new Cell(-1, 2, 0), 3), new Stand(new Cell(-3, 3, 0), 4))) {
            LoadOrder order = plan(chamber, start, List.of(cells));
            assertEquals("Nobody can walk on the third layer from " + start, List.of(3, 3, 2, 2, 1, 1, 0, 0), IntStream.of(3, 2, 1, 0).boxed()
                    .flatMap(x -> Stream.of(new Cell(x, 4, 0), new Cell(x, 3, 0)))
                    .sorted(Comparator.comparing(order::layer).reversed()).map(Cell::x).toList());
            assertTrue(box("0,1,0", "3,2,1").stream().allMatch(below -> box("0,3,0", "3,4,1").stream().allMatch(above -> order.layer(below) > order.layer(above))));
        }
    }

    @Test
    public void triggersFromTheNearestPlace() {
        // Steps leading up away from a note block in the floor
        BlockView steps = (x, y, z) -> z == 0 && x >= -4 && x <= 0 && y > (x < -2 ? 1 : 0) && y <= 5 ? BlockShape.EMPTY : BlockShape.SOLID;
        Cell noteBlock = new Cell(0, 0, 0);
        Stand above = new Stand(new Cell(-4, 1, 0), 2);
        assertTrue(BotBody.touches(steps, above, noteBlock));
        assertEquals("Not from where the bot comes from", START, LoadPlanner.start(steps, cell -> false, Set.of(), noteBlock, above));

        BlockView gap = (x, y, z) -> x == -1 && z == 0 && y > -10 && y <= 5 ? BlockShape.EMPTY : steps.get(x, y, z);
        assertEquals("No way to the other side", new Stand(new Cell(-2, 0, 0), 1), LoadPlanner.start(gap, cell -> false, Set.of(), noteBlock, above));
    }

    @Test
    public void reachesThroughTheGapOfStairs() {
        // Upside down at the ceiling, the open half points to the block next to it
        BlockShape stairs = new BlockShape(List.of(new BoundingBox(0, 0.5, 0, 1, 1, 1), new BoundingBox(0.5, 0, 0, 1, 0.5, 1)), false, false, false);
        BlockShape turned = new BlockShape(List.of(new BoundingBox(0, 0.5, 0, 1, 1, 1), new BoundingBox(0, 0, 0, 0.5, 0.5, 1)), false, false, false);
        Cell repeater = new Cell(-1, 2, 0);
        for (BlockShape ceiling : List.of(stairs, turned, BlockShape.SOLID)) {
            BlockView view = (x, y, z) -> x == 0 && y == 2 && z == 0 ? ceiling : y >= 0 && y <= 1 && x == 0 && z == 0 ? BlockShape.EMPTY : BlockShape.SOLID;
            assertEquals(ceiling == stairs, Ray.touches(view, 0.5, 1.62, 0.5, repeater, 4.5));
        }
    }

    @Test
    public void wallsProtectFromIgnitedTnt() {
        BlockView floor = (x, y, z) -> y <= 0 ? BlockShape.SOLID : BlockShape.EMPTY;
        Cell ignited = new Cell(5, 1, 0);
        assertTrue(BotBody.isExposed(floor, START, ignited, BotBody.BLAST));
        assertFalse("Too far away", BotBody.isExposed(floor, new Stand(new Cell(-10, 0, 0), 1), ignited, BotBody.BLAST));

        for (int height = 1; height <= 3; height++) {
            int top = height;
            BlockView wall = (x, y, z) -> x == 2 && y <= top ? BlockShape.SOLID : floor.get(x, y, z);
            assertEquals("The head has to be protected as well", height < 2, BotBody.isExposed(wall, START, ignited, BotBody.BLAST));
        }
    }

    private static List<Navigator.Step> walk(int from, int to) {
        return IntStream.rangeClosed(1, Math.abs(to - from))
                .mapToObj(i -> new Navigator.Step(new Stand(new Cell(from + i * Integer.signum(to - from), 0, 0), 1), false))
                .toList();
    }

    @Test
    public void drawsStraightPartsOfAWayAsOneLine() {
        List<Stand> way = List.of(START, new Stand(new Cell(1, 0, 0), 1), new Stand(new Cell(2, 0, 0), 1), new Stand(new Cell(2, 0, 1), 1), new Stand(new Cell(2, 1, 2), 2));
        List<PathLine> lines = PathLine.of(way);
        assertEquals("Along x, along z and up", 3, lines.size());
        assertEquals(2, lines.getFirst().length(), 0.001);
        assertEquals(lines.get(0).to(), lines.get(1).from());
        assertEquals(List.of(), PathLine.of(List.of(START, START)));
    }

    @Test
    public void goesToTheNextCannonOnlyAwayFromIgnitedTnt() {
        Set<Cell> ignited = Set.of(new Cell(0, 1, 0));
        Cell next = new Cell(2, 1, 0);
        assertTrue(BotBody.leadsAway(next, walk(2, 20), ignited, 20, 13));
        assertTrue("Still in time past the TNT", BotBody.leadsAway(next, walk(2, -20), ignited, 20, 13));
        assertFalse("Too slow", BotBody.leadsAway(next, walk(2, 20), ignited, 5, 13));
        assertFalse("Not far enough", BotBody.leadsAway(next, walk(2, 10), ignited, 20, 13));

        Cell safe = new Cell(15, 1, 0);
        assertTrue(BotBody.leadsAway(safe, walk(15, 20), ignited, 20, 13));
        assertTrue("May pass where it does not hurt", BotBody.leadsAway(new Cell(10, 1, 0), walk(10, 20), ignited, 0, 13));
        assertFalse("Never back to it", BotBody.leadsAway(safe, walk(15, -20), ignited, 100, 13));
    }

    @Test
    public void nobodyStaysInTheCannon() {
        // Two chambers with an aisle in between, like in an ISS
        Set<Cell> tnt = new HashSet<>(Cell.box("0,5,0", "0,7,8"));
        tnt.addAll(Cell.box("3,5,0", "4,7,3"));
        tnt.addAll(Cell.box("3,5,6", "4,7,8"));
        Chamber chamber = new Chamber(tnt);
        assertTrue("Aisle", chamber.contains(new Cell(1, 5, 2)));
        assertTrue("Gap in all directions", chamber.contains(new Cell(2, 5, 5)));
        assertTrue("On top of the TNT", chamber.contains(new Cell(3, 8, 1)));
        assertFalse("Next to it", chamber.contains(new Cell(-1, 5, 2)));
        assertFalse("In front of it", chamber.contains(new Cell(1, 5, -1)));
        assertFalse("Another deck", chamber.contains(new Cell(1, 10, 2)));
        assertFalse("Corridor", new Chamber(List.of(new Cell(0, 5, 0), new Cell(8, 5, 0))).contains(new Cell(4, 5, 0)));
    }

    @Test
    public void triggersFromOutsideIfPossible() {
        // The bot is between the TNT, but can also touch the trigger from in front of it
        Set<Cell> tnt = Set.of(new Cell(3, 1, 0), new Cell(6, 1, 0));
        Cell trigger = new Cell(4, 2, 0);
        Stand from = new Stand(new Cell(5, 0, 0), 1);
        Stand start = LoadPlanner.start(tunnel(9), cell -> false, tnt, trigger, from);
        assertNotNull(start);
        assertFalse(new Chamber(tnt).contains(start));

        BlockView closed = (x, y, z) -> x >= 3 && x <= 6 ? tunnel(9).get(x, y, z) : BlockShape.SOLID;
        assertEquals("Better than not at all", new Stand(new Cell(4, 0, 0), 1), LoadPlanner.start(closed, cell -> false, tnt, trigger, from));
    }

    @Test
    public void theLastShotIsNotInTheWayOfTheNextOne() {
        BlockView pit = mortar(-1);
        Knowledge knowledge = new Knowledge(new MachineMap(new Region(-1, -3, -1, 10, 7, 4), pit));
        Set<Cell> shot = box("5,-1,0", "7,2,1");
        shot.forEach(cell -> knowledge.learn(cell.x(), cell.y(), cell.z(), BlockShape.SOLID));
        knowledge.learn(1, 2, 0, BlockShape.WATER);

        Cell lowest = new Cell(5, -1, 0);
        Navigator navigator = new Navigator(knowledge, cell -> false);
        assertNull(navigator.find(START, lowest, 0, stand -> BotBody.touches(knowledge, stand, lowest)));

        knowledge.forgetPlaced(new Cell(1, 2, 0));
        shot.forEach(knowledge::forgetPlaced);
        assertNotNull(navigator.find(START, lowest, 0, stand -> BotBody.touches(knowledge, stand, lowest)));
        assertSame("Water is still there", BlockShape.WATER, knowledge.get(1, 2, 0));
    }

    @Test
    public void looksAgainWhetherTheWayIsStillClosed() {
        Knowledge knowledge = new Knowledge(new MachineMap(new Region(-1, -3, -1, 14, 7, 4), tunnel(12)));
        Navigator navigator = new Navigator(knowledge, cell -> false);
        Cell end = new Cell(12, 0, 0);
        // A piston, and a hole in the ceiling
        knowledge.learn(6, 1, 0, BlockShape.SOLID);
        knowledge.learn(6, 2, 0, BlockShape.SOLID);
        knowledge.learn(3, 3, 0, BlockShape.EMPTY);
        assertNull(navigator.find(START, end, 0, stand -> stand.cell().equals(end)));

        knowledge.forgetPlaced();
        assertNotNull(navigator.find(START, end, 0, stand -> stand.cell().equals(end)));
        assertSame("Holes stay known", BlockShape.EMPTY, knowledge.get(3, 3, 0));
    }

    @Test
    public void breaksTntToGetOut() {
        BlockView tunnel = tunnel(12);
        Set<Cell> tnt = new HashSet<>(box("3,1,0", "3,2,0"));
        BlockView loaded = (x, y, z) -> tnt.contains(new Cell(x, y, z)) ? BlockShape.SOLID : tunnel.get(x, y, z);
        Stand behind = new Stand(new Cell(6, 0, 0), 1);
        assertNull("Not locked up", LoadPlanner.obstacle(loaded, any -> true, START, TRIGGER, START.feet(), tnt::contains));
        assertNull("Nothing else may be broken", LoadPlanner.obstacle(loaded, any -> true, behind, TRIGGER, START.feet(), cell -> false));
        for (int i = 0; i < 2; i++) {
            assertTrue(tnt.remove(LoadPlanner.obstacle(loaded, any -> true, behind, TRIGGER, START.feet(), tnt::contains)));
        }
        assertNull(LoadPlanner.obstacle(loaded, any -> true, behind, TRIGGER, START.feet(), tnt::contains));
    }

    @Test
    public void breaksTntToGetOutOfWater() {
        // TNT stands in the water between the bot and the only edge it could climb up
        Set<Cell> tnt = new HashSet<>(box("2,0,0", "2,2,0"));
        BlockView pool = (x, y, z) -> {
            if (tnt.contains(new Cell(x, y, z))) return BlockShape.SOLID;
            if (z == 0 && x >= 2 && x <= 4 && y >= -1 && y <= 0) return BlockShape.WATER;
            return z == 0 && x >= 0 && x <= 4 && y >= 1 && y <= 3 ? BlockShape.EMPTY : BlockShape.SOLID;
        };
        Stand swimming = new Navigator(pool).stand(new Cell(3, 0, 0));
        assertNull("Cannot place anything below itself", new Navigator(pool).lift(swimming, new Cell(3, 0, 0)));
        int broken = 0;
        for (Cell next = null; broken == 0 || next != null; broken++) {
            next = LoadPlanner.obstacle(pool, any -> true, swimming, TRIGGER, START.feet(), tnt::contains);
            if (next != null) assertTrue(tnt.remove(next));
        }
        assertTrue("Broke something", broken > 1);
        assertNotNull("Gets out", new Navigator(pool).find(swimming, START.cell(), 0, stand -> stand.cell().equals(START.cell())));
    }

    @Test
    public void fillsAChamberBehindALowWall() {
        // Too low to climb through the gap above the wall
        BlockView chambers = (x, y, z) -> z >= 0 && z <= 1 && y >= 1 && y <= 2 && x >= 0 && x <= 5 && (x != 3 || y != 1) ? BlockShape.EMPTY : BlockShape.SOLID;
        Set<Cell> cells = box("4,1,0", "5,2,1");
        assertEquals(cells.size(), load(chambers, plan(chambers, START, List.of(cells)), cells).size());
    }

    @Test
    public void climbsOnTntToReachTheTop() {
        BlockView shaft = (x, y, z) -> y >= 1 && y <= 14 && x >= 0 && x <= 5 && z >= 0 && z <= 1 ? BlockShape.EMPTY : BlockShape.SOLID;
        // Stairs, the last ones are too high for the floor
        Set<Cell> cells = box("3,1,0", "5,1,1");
        cells.addAll(box("4,2,0", "5,2,1"));
        cells.addAll(box("5,3,0", "5,3,1"));
        cells.addAll(box("5,8,0", "5,8,1"));
        assertEquals(cells.size(), load(shaft, plan(shaft, START, List.of(cells)), cells).size());
    }

    @Test
    public void reachesOverTheEdge() {
        BlockView pit = ditch(6, 3);
        Stand edge = new Stand(new Cell(1, 0, 0), 1);
        assertTrue("Fourth block below the feet", BotBody.touches(pit, edge, new Cell(2, -3, 0)));
        assertTrue(BotBody.isInReach(edge.feet(), new Cell(2, -3, 0)));
        assertFalse(BotBody.isInReach(edge.feet(), new Cell(2, -4, 0)));
        assertFalse("Too far for a player as well", BotBody.touches(pit, edge, new Cell(2, -4, 0)));
        assertFalse("Not at the edge", BotBody.touches(pit, START, new Cell(2, -3, 0)));

        BlockView wall = (x, y, z) -> x == 2 && y == 2 ? BlockShape.SOLID : pit.get(x, y, z);
        assertFalse("No space to lean over", BotBody.touches(wall, edge, new Cell(2, -3, 0)));
        assertFalse("Not through the floor", BotBody.touches(tunnel(3), edge, new Cell(1, -1, 0)));
    }

    @Test
    public void deepChambersAreLoadedFromTheEdge() {
        BlockView pit = ditch(4, 1);
        Set<Cell> cells = box("2,-3,0", "2,0,1");
        LoadOrder order = plan(pit, START, List.of(cells));
        assertEquals(cells.size(), load(pit, order, cells).size());
        assertTrue("Nobody has to go down", order.allows(new Cell(2, -3, 0), new Cell(1, 0, 0)));
    }

    @Test
    public void ratherWalksAroundThanJumpingDown() {
        // The short way leads through a pit, the other one around it
        BlockView pit = (x, y, z) -> {
            boolean above = y >= 1 && y <= 3 && x >= 0 && x <= 6 && z >= 0 && z <= 5;
            boolean inside = (y == 0 || y == -1) && x >= 2 && x <= 4 && z >= 0 && z <= 4;
            return above || inside ? BlockShape.EMPTY : BlockShape.SOLID;
        };
        Navigator navigator = new Navigator(pit);
        Navigator.Route route = navigator.find(START, new Cell(6, 0, 0), 0, stand -> stand.cell().equals(new Cell(6, 0, 0)));
        assertTrue(route.steps().stream().allMatch(step -> step.stand().feet() >= 1));

        Stand bottom = new Stand(new Cell(3, -2, 0), -1);
        assertTrue(navigator.isDrop(START, bottom));
        assertFalse(LoadPlanner.canReach(pit, any -> true, bottom, TRIGGER, START.feet(), Set.of()));
        assertTrue("Loads its way up", LoadPlanner.canReach(pit, any -> true, bottom, TRIGGER, START.feet(), box("2,-1,0", "3,0,0")));
    }

    private static Set<Cell> trap(BlockView view, Cell bottom, Double height) {
        List<Navigator.Step> way = new Navigator(view).find(START, bottom, 0, stand -> stand.cell().equals(bottom)).steps();
        return LoadPlanner.trap(view, any -> true, START, way, TRIGGER, height, Set.of());
    }

    @Test
    public void recognizesPits() {
        BlockView pit = ditch(3, 3);
        Cell bottom = new Cell(3, -3, 0);
        assertTrue(trap(pit, bottom, START.feet()).contains(bottom));
        assertTrue("Also without knowing the height", trap(pit, bottom, null).contains(bottom));
        assertEquals("Low enough to get back", Set.of(), trap(ditch(1, 3), new Cell(3, -1, 0), START.feet()));

        BlockView water = (x, y, z) -> y == -2 && pit.get(x, y, z) == BlockShape.EMPTY ? BlockShape.WATER : pit.get(x, y, z);
        Set<Cell> wet = trap(water, bottom, START.feet());
        assertTrue("Water at the bottom does not help", wet.contains(bottom));
        BlockView ladder = (x, y, z) -> x == 2 && z == 0 && y <= 0 && y > -3 ? new BlockShape(List.of(), true, false, false) : pit.get(x, y, z);
        assertEquals("There is a ladder", Set.of(), trap(ladder, bottom, START.feet()));
    }

    @Test
    public void doesNotJumpIntoPitsOnTheWayToSomethingUnreachable() {
        BlockView pit = ditch(3, 3);
        Cell bottom = new Cell(3, -3, 0);
        List<Navigator.Step> way = new Navigator(pit).find(START, bottom, 0, stand -> stand.cell().equals(bottom)).steps();
        assertTrue(LoadPlanner.trap(pit, any -> true, START, way, new Cell(50, 1, 0), START.feet(), Set.of()).contains(bottom));
    }

    @Test
    public void climbsOutBelowLoadedTnt() {
        BlockView pit = ditch(5, 2);
        // The TNT closes the whole pit above the bot
        Set<Cell> tnt = box("2,-1,0", "3,0,1");
        BlockView loaded = (x, y, z) -> tnt.contains(new Cell(x, y, z)) ? BlockShape.SOLID : pit.get(x, y, z);
        Stand bot = new Stand(new Cell(3, -5, 0), -4);
        assertNull(LoadPlanner.wayOut(loaded, any -> true, bot, TRIGGER, START.feet(), cell -> false, 16));
        List<Navigator.Step> way = LoadPlanner.wayOut(loaded, any -> true, bot, TRIGGER, START.feet(), tnt::contains, 16);
        assertTrue(way.getLast().stand().feet() >= START.feet());
        assertTrue(way.stream().anyMatch(Navigator.Step::build));
    }

    @Test
    public void climbsOutOfAPitWithTnt() {
        BlockView pit = ditch(5, 3);
        Set<Cell> scaffold = new HashSet<>();
        BlockView now = (x, y, z) -> scaffold.contains(new Cell(x, y, z)) ? BlockShape.SOLID : pit.get(x, y, z);
        Stand bot = new Stand(new Cell(3, -5, 0), -4);
        assertFalse(LoadPlanner.canReach(now, any -> true, bot, TRIGGER, START.feet(), Set.of()));
        assertNull("Too few", new Navigator(now).find(bot, TRIGGER, 2, LoadPlanner.outside(now, TRIGGER, START.feet())));

        for (Navigator.Step step : new Navigator(now).find(bot, TRIGGER, 16, LoadPlanner.outside(now, TRIGGER, START.feet())).steps()) {
            if (step.build()) scaffold.add(step.stand().cell());
            bot = step.stand();
        }
        assertTrue(bot.feet() >= START.feet());
        assertTrue(scaffold.toString(), scaffold.size() <= 10);
    }

    @Test
    public void loadsItsWayOutOfADeepDitch() {
        BlockView ditch = ditch(3, 12);
        Set<Cell> cells = box("2,-2,0", "13,0,1");
        load(ditch, plan(ditch, START, List.of(cells)), cells);
    }

    @Test(timeout = 5000)
    public void bigCannonsArePlannedQuickly() {
        BlockView hall = (x, y, z) -> y >= 1 && y <= 8 && x >= 0 && x <= 24 && z >= 0 && z <= 24 ? BlockShape.EMPTY : BlockShape.SOLID;
        Set<Cell> cells = box("8,1,8", "15,4,15");
        LoadOrder order = plan(hall, START, List.of(cells));
        assertTrue("From the top", order.layer(new Cell(11, 4, 11)) > order.layer(new Cell(11, 1, 11)));
    }

    @Test
    public void everyBlockGetsItsTurnWithoutAnyWay() {
        Set<Cell> cells = column(3, 5, 1);
        LoadOrder order = plan(tunnel(5), null, List.of(cells));
        for (Cell cell : cells) {
            assertEquals(1, order.layer(cell));
            assertTrue(order.allows(cell, START.cell()));
        }
    }
}
