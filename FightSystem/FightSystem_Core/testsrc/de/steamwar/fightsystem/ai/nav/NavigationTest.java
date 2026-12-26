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

import de.steamwar.fightsystem.utils.Region;
import org.junit.Test;
import org.bukkit.util.BoundingBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class NavigationTest {

    private static final BlockShape LADDER = new BlockShape(List.of(new BoundingBox(0, 0, 0.8125, 1, 1, 1)), true, false, false);
    private static final BlockShape DOOR_WEST = new BlockShape(List.of(new BoundingBox(0, 0, 0, 0.1875, 1, 1)), false, false, false);
    private static final BlockShape GLASS = new BlockShape(List.of(new BoundingBox(0, 0, 0, 1, 1, 1)), false, true, false);
    private static final BlockShape SLAB = new BlockShape(List.of(new BoundingBox(0, 0, 0, 1, 0.5, 1)), false, false, false);
    private static final BlockShape LAVA = new BlockShape(List.of(), false, false, true);

    private static class World implements BlockView {

        private final Map<Cell, BlockShape> blocks = new HashMap<>();

        World set(int x, int y, int z, BlockShape shape) {
            blocks.put(new Cell(x, y, z), shape);
            return this;
        }

        World floor(int maxX, int y, int maxZ) {
            for (int x = 0; x <= maxX; x++) {
                for (int z = 0; z <= maxZ; z++) set(x, y, z, BlockShape.SOLID);
            }
            return this;
        }

        @Override
        public BlockShape get(int x, int y, int z) {
            return blocks.getOrDefault(new Cell(x, y, z), BlockShape.EMPTY);
        }
    }

    private static BlockShape door(boolean open, int otherHalf) {
        BoundingBox closed = new BoundingBox(0, 0, 0, 0.1875, 1, 1);
        BoundingBox opened = new BoundingBox(0, 0, 0, 1, 1, 0.1875);
        BlockShape toggled = new BlockShape(List.of(open ? closed : opened), false, false, false);
        return new BlockShape(List.of(open ? opened : closed), false, false, false, toggled, otherHalf);
    }

    private static List<Navigator.Step> path(BlockView view, Cell from, Cell to) {
        Navigator navigator = new Navigator(view);
        Navigator.Route route = navigator.find(navigator.stand(from), to, 0, stand -> stand.cell().equals(to));
        return route == null ? null : route.steps();
    }

    @Test
    public void walksStraight() {
        assertEquals(4, path(new World().floor(4, 0, 0), new Cell(0, 0, 0), new Cell(4, 0, 0)).size());
    }

    private static List<Stand> walk(BlockView view, Cell from, Cell to) {
        Navigator navigator = new Navigator(view);
        return navigator.cutCorners(navigator.stand(from), path(view, from, to));
    }

    @Test
    public void walksDiagonallyThroughTheOpen() {
        World world = new World().floor(12, 0, 12);
        assertEquals("Start and one per diagonal", 13, walk(world, new Cell(0, 0, 0), new Cell(12, 0, 12)).size());
        assertEquals("Straight where it is not diagonal", 13, walk(world, new Cell(0, 0, 0), new Cell(12, 0, 5)).size());
        assertEquals(5, walk(world, new Cell(0, 0, 0), new Cell(4, 0, 0)).size());
    }

    @Test
    public void onlyCutsCornersWithEnoughSpace() {
        Cell start = new Cell(0, 0, 0);
        Cell end = new Cell(1, 0, 1);
        for (Cell corner : List.of(new Cell(1, 0, 0), new Cell(0, 0, 1))) {
            assertEquals("Wall", 3, walk(new World().floor(1, 0, 1).set(corner.x(), 1, corner.z(), BlockShape.SOLID).set(corner.x(), 2, corner.z(), BlockShape.SOLID), start, end).size());
            assertEquals("Head", 3, walk(new World().floor(1, 0, 1).set(corner.x(), 2, corner.z(), BlockShape.SOLID), start, end).size());
            assertEquals("Lava", 3, walk(new World().floor(1, 0, 1).set(corner.x(), 1, corner.z(), LAVA), start, end).size());
            assertEquals("Over a hole", 2, walk(new World().floor(1, 0, 1).set(corner.x(), 0, corner.z(), BlockShape.EMPTY), start, end).size());
        }
        World door = new World().floor(1, 0, 1).set(1, 1, 0, DOOR_WEST).set(1, 2, 0, DOOR_WEST);
        assertEquals("Closed door", 3, walk(door, start, end).size());
        World opened = new World().floor(1, 0, 1).set(1, 1, 0, door(true, 1)).set(1, 2, 0, door(true, -1));
        assertEquals("Open door outside of the corner", 2, walk(opened, start, end).size());
    }

    @Test
    public void cutsNoCornersOnLaddersAndWhileBuilding() {
        World world = new World().floor(1, 0, 1);
        Navigator navigator = new Navigator(world);
        Stand start = navigator.stand(new Cell(0, 0, 0));
        Stand corner = navigator.stand(new Cell(1, 0, 0));
        Stand end = navigator.stand(new Cell(1, 0, 1));
        assertTrue(navigator.canCut(start, List.of(new Navigator.Step(corner, false), new Navigator.Step(end, false))));
        assertFalse(navigator.canCut(start, List.of(new Navigator.Step(corner, true), new Navigator.Step(end, false))));
        assertFalse(navigator.canCut(start, List.of(new Navigator.Step(corner, false), new Navigator.Step(end, true))));
        assertFalse(navigator.canCut(start, List.of(new Navigator.Step(corner, false))));

        world.set(1, 1, 1, LADDER);
        assertFalse(navigator.canCut(start, navigator.stand(new Cell(1, 1, 1))));
    }

    @Test
    public void emptyPathWhenAlreadyThere() {
        assertTrue(path(new World().floor(1, 0, 0), new Cell(0, 0, 0), new Cell(0, 0, 0)).isEmpty());
    }

    @Test
    public void jumpsOneBlockButNotTwo() {
        World world = new World().floor(1, 0, 0);
        assertNotNull(path(world.set(1, 1, 0, BlockShape.SOLID), new Cell(0, 0, 0), new Cell(1, 1, 0)));
        assertNull(path(world.set(1, 2, 0, BlockShape.SOLID), new Cell(0, 0, 0), new Cell(1, 2, 0)));
    }

    @Test
    public void doesNotJumpAgainstCeiling() {
        World world = new World().floor(1, 0, 0).set(1, 1, 0, BlockShape.SOLID).set(0, 3, 0, BlockShape.SOLID);
        assertNull(path(world, new Cell(0, 0, 0), new Cell(1, 1, 0)));
        world.set(1, 1, 0, SLAB).set(0, 3, 0, BlockShape.EMPTY);
        assertNotNull(path(world, new Cell(0, 0, 0), new Cell(1, 1, 0)));
    }

    @Test
    public void fallsThreeBlocksButNotFour() {
        World world = new World().set(0, 4, 0, BlockShape.SOLID).set(1, 1, 0, BlockShape.SOLID).set(0, 4, 1, BlockShape.SOLID).set(0, 0, 2, BlockShape.SOLID);
        assertNotNull(path(world, new Cell(0, 4, 0), new Cell(1, 1, 0)));
        assertNull(path(world, new Cell(0, 4, 0), new Cell(0, 0, 2)));
    }

    @Test
    public void closedDoorBlocksTheWay() {
        World world = new World().floor(2, 0, 0).set(1, 1, 0, DOOR_WEST).set(1, 2, 0, DOOR_WEST);
        assertNull(path(world, new Cell(0, 0, 0), new Cell(2, 0, 0)));
        assertNotNull(path(world, new Cell(1, 0, 0), new Cell(2, 0, 0)));
    }

    @Test
    public void opensDoors() {
        World world = new World().floor(2, 0, 0).set(1, 1, 0, door(false, 1)).set(1, 2, 0, door(false, -1));
        assertEquals(2, path(world, new Cell(0, 0, 0), new Cell(2, 0, 0)).size());

        Navigator navigator = new Navigator(world);
        Stand start = navigator.stand(new Cell(0, 0, 0));
        assertEquals(List.of(new Cell(1, 1, 0)), navigator.opening(start, new Cell(1, 0, 0)));
        world.set(1, 1, 0, door(true, 1)).set(1, 2, 0, door(true, -1));
        assertEquals(List.of(), navigator.opening(start, new Cell(1, 0, 0)));
    }

    @Test
    public void leavesDoorsOfTheMachineAlone() {
        World world = new World().floor(2, 0, 0).set(1, 1, 0, door(false, 1)).set(1, 2, 0, door(false, -1));
        Navigator navigator = new Navigator(world, cell -> !cell.equals(new Cell(1, 2, 0)));
        assertNull(navigator.find(navigator.stand(new Cell(0, 0, 0)), new Cell(2, 0, 0), 0, stand -> stand.cell().x() == 2));
    }

    @Test
    public void opensHatchAboveLadder() {
        BlockShape opened = new BlockShape(List.of(new BoundingBox(0, 0, 0.8125, 1, 1, 1)), false, false, false);
        BlockShape hatch = new BlockShape(List.of(new BoundingBox(0, 0.8125, 0, 1, 1, 1)), false, false, false, opened, 0);
        World world = new World().floor(1, 0, 0).set(0, 4, 0, BlockShape.SOLID).set(1, 4, 0, hatch);
        for (int y = 1; y <= 3; y++) world.set(1, y, 0, LADDER);
        assertNotNull("Down", path(world, new Cell(0, 4, 0), new Cell(0, 0, 0)));
        assertNull("Too high to climb out", path(world, new Cell(0, 0, 0), new Cell(0, 6, 0)));
    }

    private static Navigator.Route build(BlockView view, int blocks, Cell to) {
        Navigator navigator = new Navigator(view);
        return navigator.find(navigator.stand(new Cell(0, 9, 0)), to, blocks, stand -> stand.cell().equals(to));
    }

    @Test
    public void bridgesGapWithEnoughBlocks() {
        World world = new World().set(0, 9, 0, BlockShape.SOLID).set(4, 9, 0, BlockShape.SOLID);
        assertNull(path(world, new Cell(0, 9, 0), new Cell(4, 9, 0)));
        assertNull(build(world, 2, new Cell(4, 9, 0)));

        List<Navigator.Step> steps = build(world, 3, new Cell(4, 9, 0)).steps();
        assertEquals(List.of(true, true, true, false), steps.stream().map(Navigator.Step::build).toList());
    }

    @Test
    public void walksAroundSmallGaps() {
        World world = new World().floor(4, 9, 1);
        world.set(2, 9, 0, BlockShape.EMPTY);
        assertTrue(build(world, 10, new Cell(4, 9, 0)).steps().stream().noneMatch(Navigator.Step::build));
    }

    @Test
    public void buildsOutOfACrater() {
        World world = new World().set(0, 9, 0, BlockShape.SOLID);
        for (int y = 9; y <= 12; y++) world.set(1, y, 0, BlockShape.SOLID);
        List<Navigator.Step> steps = build(world, 5, new Cell(1, 12, 0)).steps();
        assertEquals(List.of(true, true, false), steps.stream().map(Navigator.Step::build).toList());
    }

    @Test
    public void neverBuildsIntoTheMachine() {
        World world = new World().set(0, 9, 0, BlockShape.SOLID).set(2, 9, 0, BlockShape.SOLID);
        Navigator navigator = new Navigator(world, cell -> cell.x() != 1);
        Cell goal = new Cell(2, 9, 0);
        assertNull(navigator.find(navigator.stand(new Cell(0, 9, 0)), goal, 4, stand -> stand.cell().equals(goal)));
    }

    @Test
    public void climbsLadders() {
        World world = new World().floor(1, 0, 0);
        for (int y = 1; y <= 5; y++) world.set(1, y, 0, LADDER);
        world.set(0, 5, 0, BlockShape.SOLID);
        assertNotNull(path(world, new Cell(0, 0, 0), new Cell(0, 5, 0)));
        assertNotNull(path(world, new Cell(0, 5, 0), new Cell(0, 0, 0)));
    }

    @Test
    public void avoidsLava() {
        assertNull(path(new World().floor(2, 0, 0).set(1, 1, 0, LAVA), new Cell(0, 0, 0), new Cell(2, 0, 0)));
    }

    @Test
    public void findsCurrentStand() {
        World world = new World().floor(1, 0, 0).set(1, 1, 0, SLAB);
        Navigator navigator = new Navigator(world);
        assertEquals(new Cell(0, 0, 0), navigator.standAt(0, 1, 0).cell());
        assertEquals(new Cell(1, 1, 0), navigator.standAt(1, 1.5, 0).cell());
        assertNull(navigator.standAt(0, 3, 0));
    }

    @Test
    public void rayVisitsEveryBlockOnce() {
        StringBuilder visited = new StringBuilder();
        assertTrue(Ray.trace(0.5, 0.5, 0.5, -2.5, 0.5, 0.5, (x, y, z) -> {
            visited.append(x).append(' ');
            return true;
        }));
        assertEquals("0 -1 -2 -3 ", visited.toString());
    }

    @Test
    public void cannotTouchThroughWalls() {
        World world = new World();
        assertTrue(Ray.touches(world, 0.5, 0.5, 0.5, new Cell(3, 0, 0), 4.5));
        assertFalse(Ray.touches(world, 0.5, 0.5, 0.5, new Cell(6, 0, 0), 4.5));
        assertFalse(Ray.touches(world.set(1, 0, 0, GLASS), 0.5, 0.5, 0.5, new Cell(3, 0, 0), 4.5));
        assertTrue(Ray.sees(world, 0.5, 0.5, 0.5, new Cell(3, 0, 0), 16));
        assertFalse(Ray.sees(world.set(2, 0, 0, BlockShape.SOLID), 0.5, 0.5, 0.5, new Cell(3, 0, 0), 16));
    }

    @Test
    public void damageIsUnknownUntilSeen() {
        World world = new World().floor(4, 0, 0).set(2, 1, 0, BlockShape.SOLID).set(4, 1, 0, BlockShape.SOLID);
        Knowledge knowledge = new Knowledge(new MachineMap(new Region(0, 0, 0, 5, 5, 1), world));

        // An explosion behind the wall
        world.set(4, 1, 0, BlockShape.EMPTY);
        assertTrue(knowledge.get(4, 1, 0).carries());
        knowledge.look(world, 0.5, 1.5, 0.5, 4.5, 1.5, 0.5);
        assertTrue("Seen through a wall", knowledge.get(4, 1, 0).carries());

        world.set(2, 1, 0, GLASS);
        knowledge.look(world, 0.5, 1.5, 0.5, 4.5, 1.5, 0.5);
        assertFalse(knowledge.get(4, 1, 0).carries());
    }

    @Test
    public void botsDoNotShareWhatTheySee() {
        World world = new World().floor(4, 0, 0);
        MachineMap machine = new MachineMap(new Region(0, 0, 0, 5, 5, 1), world);
        Knowledge first = new Knowledge(machine);
        Knowledge second = new Knowledge(machine);
        world.set(1, 0, 0, BlockShape.EMPTY);
        first.look(world, 0.5, 1.5, 0.5, 1.5, 0.5, 0.5);
        assertFalse(first.get(1, 0, 0).carries());
        assertTrue(second.get(1, 0, 0).carries());
    }

    @Test
    public void nothingIsSeenOutsideOfTheOwnArea() {
        World world = new World();
        Knowledge knowledge = new Knowledge(new MachineMap(new Region(0, 0, 0, 5, 5, 5), world));
        knowledge.look(world, 2.5, 2.5, 2.5, 20.5, 2.5, 2.5);
        assertSame(BlockShape.SOLID, knowledge.get(10, 2, 2));
    }

    private static World pool() {
        // Three deep, only the bank at the end is low enough
        World world = new World().floor(2, 0, 0).set(3, 3, 0, BlockShape.SOLID);
        for (int x = 0; x <= 2; x++) {
            for (int y = 1; y <= 3; y++) world.set(x, y, 0, BlockShape.WATER);
        }
        return world;
    }

    @Test
    public void costsOfSeveralWaysAreTheSameAsOfEach() {
        World world = new World().floor(9, 0, 0);
        Navigator navigator = new Navigator(world);
        Stand start = navigator.stand(new Cell(0, 0, 0));
        Cell near = new Cell(3, 0, 0);
        Cell far = new Cell(8, 0, 0);
        Map<Cell, Integer> costs = navigator.costs(start, List.of(near, far, new Cell(30, 0, 0)), (stand, cell) -> stand.cell().equals(cell));
        assertEquals(Map.of(near, 3, far, 8), costs);
        assertEquals(8, navigator.find(start, far, 0, stand -> stand.cell().equals(far)).cost());
    }

    @Test
    public void walksAroundWhatItAvoids() {
        // Straight through the hole, or around it
        World world = new World().floor(2, -1, 1).set(0, 0, 0, BlockShape.SOLID).set(2, 0, 0, BlockShape.SOLID);
        for (int x = 0; x <= 2; x++) world.set(x, 0, 1, BlockShape.SOLID);
        Navigator navigator = new Navigator(world, cell -> true, stand -> stand.feet() < 1);
        Navigator.Route route = navigator.find(navigator.stand(new Cell(0, 0, 0)), new Cell(2, 0, 0), 0, stand -> stand.cell().equals(new Cell(2, 0, 0)));
        assertTrue(route.steps().stream().allMatch(step -> step.stand().feet() >= 1));
        assertEquals(4, route.cost());
    }

    @Test
    public void placesBlocksBelowItself() {
        World world = new World().floor(0, 0, 0);
        Navigator navigator = new Navigator(world);
        Stand stand = navigator.stand(new Cell(0, 0, 0));
        assertEquals(2, navigator.lift(stand, new Cell(0, 1, 0)).feet(), 0);
        assertNull("At the head", navigator.lift(stand, new Cell(0, 2, 0)));
        world.set(0, 3, 0, BlockShape.SOLID);
        assertNull("No space to jump", navigator.lift(stand, new Cell(0, 1, 0)));
    }

    @Test
    public void swimsOutOfDeepWater() {
        assertNotNull(path(pool(), new Cell(0, 0, 0), new Cell(3, 3, 0)));
        assertNull("Two above the water", path(pool().set(3, 3, 0, BlockShape.EMPTY).set(3, 5, 0, BlockShape.SOLID), new Cell(0, 0, 0), new Cell(3, 5, 0)));
    }

    @Test
    public void findsStandWhileSwimming() {
        Navigator navigator = new Navigator(pool());
        assertEquals("On the ground", new Cell(0, 0, 0), navigator.standAt(0, 1, 0).cell());
        assertEquals("Sinking", new Cell(0, 2, 0), navigator.standAt(0, 2.8, 0).cell());
        assertNull("Falling into it", navigator.standAt(0, 6, 0));
    }

    @Test
    public void wouldRatherStayDry() {
        World world = new World().floor(4, 0, 1);
        for (int x = 1; x <= 3; x++) world.set(x, 0, 0, BlockShape.WATER).set(x, -1, 0, BlockShape.EMPTY);
        assertTrue(path(world, new Cell(0, 0, 0), new Cell(4, 0, 0)).stream().noneMatch(step -> world.get(step.stand().cell()) == BlockShape.WATER));
    }
}
