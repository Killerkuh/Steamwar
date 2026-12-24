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

package de.steamwar.bausystem.features.shipyard.hull;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;

import static org.junit.Assert.*;

public class HullShapeTest {

    private static final int[][] BUILD_AREAS = {{230, 58, 43}, {47, 35, 41}, {35, 26, 35}, {21, 60, 21}, {8, 8, 8}, {3, 2, 1}, {1, 1, 1}};

    @FunctionalInterface
    private interface ModelTest {
        void test(String name, VoxelModel model, int[] area);
    }

    private static void forEachModel(int perShape, ModelTest test) {
        Random random = new Random(3);
        for (HullShape shape : HullShape.values()) {
            for (int[] area : BUILD_AREAS) {
                for (int i = 0; i < perShape; i++) {
                    Blueprint blueprint = Blueprint.random(random).withShape(shape);
                    String name = blueprint + " in " + area[0] + "x" + area[1] + "x" + area[2];
                    test.test(name, shape.generate(blueprint, area[0], area[1], area[2], 0), area);
                }
            }
        }
    }

    @Test
    public void hullsFillTheBuildAreaAndAreMirrored() {
        forEachModel(6, (name, model, area) -> {
            int[] blocks = {0};
            int[] max = {0, 0};
            model.forEachBlock((x, y, z, part) -> {
                blocks[0]++;
                max[0] = Math.max(max[0], x);
                max[1] = Math.max(max[1], y);
                assertEquals(name, part, model.get(x, y, model.sizeZ() - 1 - z));
            });
            assertTrue(name, blocks[0] > 0);
            if (area[0] < 20) return;
            assertTrue(name + " is only " + max[0] + " long", max[0] > area[0] * 0.9);
            assertTrue(name + " is only " + max[1] + " high", max[1] > area[1] * 0.5);
        });
    }

    @Test
    public void hullsHaveNoFloatingParts() {
        forEachModel(6, (name, model, area) -> {
            if (area[0] < 20) return;
            int[] blocks = {0};
            int[][] start = {null};
            model.forEachBlock((x, y, z, part) -> {
                blocks[0]++;
                if (start[0] == null) start[0] = new int[]{x, y, z};
            });
            assertEquals(name, blocks[0], connectedBlocks(model, start[0]));
        });
    }

    private static int connectedBlocks(VoxelModel model, int[] start) {
        boolean[][][] visited = new boolean[model.sizeX()][model.sizeY()][model.sizeZ()];
        Deque<int[]> open = new ArrayDeque<>();
        open.add(start);
        visited[start[0]][start[1]][start[2]] = true;
        int count = 0;
        while (!open.isEmpty()) {
            int[] block = open.poll();
            count++;
            for (int x = block[0] - 1; x <= block[0] + 1; x++) {
                for (int y = block[1] - 1; y <= block[1] + 1; y++) {
                    for (int z = block[2] - 1; z <= block[2] + 1; z++) {
                        if (model.get(x, y, z) == HullPart.AIR || visited[x][y][z]) continue;
                        visited[x][y][z] = true;
                        open.add(new int[]{x, y, z});
                    }
                }
            }
        }
        return count;
    }

    @Test
    public void boxesCoverExactlyTheBlocks() {
        forEachModel(2, (name, model, area) -> {
            VoxelModel rebuilt = new VoxelModel(model.sizeX(), model.sizeY(), model.sizeZ());
            for (VoxelModel.Box box : model.toBoxes()) {
                for (int x = box.x(); x < box.x() + box.sizeX(); x++) {
                    for (int y = box.y(); y < box.y() + box.sizeY(); y++) {
                        for (int z = box.z(); z < box.z() + box.sizeZ(); z++) {
                            assertEquals(name, HullPart.AIR, rebuilt.get(x, y, z));
                            rebuilt.set(x, y, z, box.part());
                        }
                    }
                }
            }
            assertSameBlocks(name, model, rebuilt);
        });
    }

    @Test
    public void turningMovesTheBow() {
        VoxelModel model = new VoxelModel(5, 1, 3);
        model.set(4, 0, 1, HullPart.LIGHT);

        assertEquals(HullPart.LIGHT, model.turn(BowDirection.EAST).get(4, 0, 1));
        assertEquals(HullPart.LIGHT, model.turn(BowDirection.WEST).get(0, 0, 1));
        VoxelModel south = model.turn(BowDirection.SOUTH);
        assertEquals(3, south.sizeX());
        assertEquals(5, south.sizeZ());
        assertEquals(HullPart.LIGHT, south.get(1, 0, 4));
        assertEquals(HullPart.LIGHT, model.turn(BowDirection.NORTH).get(1, 0, 0));
    }

    private static void assertSameBlocks(String name, VoxelModel expected, VoxelModel actual) {
        for (int x = 0; x < expected.sizeX(); x++) {
            for (int y = 0; y < expected.sizeY(); y++) {
                for (int z = 0; z < expected.sizeZ(); z++) {
                    assertEquals(name, expected.get(x, y, z), actual.get(x, y, z));
                }
            }
        }
    }
}
