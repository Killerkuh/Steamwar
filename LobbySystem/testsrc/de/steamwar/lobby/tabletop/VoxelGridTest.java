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

package de.steamwar.lobby.tabletop;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.*;

public class VoxelGridTest {

    private static VoxelGrid<String> filled(int sizeX, int sizeY, int sizeZ) {
        VoxelGrid<String> grid = new VoxelGrid<>(sizeX, sizeY, sizeZ);
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    grid.set(x, y, z, y % 3 == 0 ? "a" : "b");
                }
            }
        }
        return grid;
    }

    @Test
    public void explosionOnlyRemovesNearbyVoxels() {
        VoxelGrid<String> grid = filled(10, 10, 10);
        List<VoxelGrid.Voxel<String>> removed = grid.explode(5, 5, 10, 2.5, new Random(1));

        assertFalse(removed.isEmpty());
        assertEquals(1000 - removed.size(), grid.count());
        assertEquals(1 - removed.size() / 1000.0, grid.intact(), 1e-9);
        assertNull(grid.get(5, 5, 9));
        assertNotNull(grid.get(0, 0, 0));
        assertNotNull(grid.get(5, 5, 5));
    }

    @Test
    public void towerCollapsesWithoutItsBase() {
        VoxelGrid<String> grid = new VoxelGrid<>(3, 6, 1);
        for (int y = 0; y < 6; y++) {
            grid.set(0, y, 0, "tower");
        }
        grid.set(2, 0, 0, "ground");
        assertTrue(grid.collapse().isEmpty());

        grid.set(0, 1, 0, null);
        assertEquals(4, grid.collapse().size());
        assertEquals(2, grid.count());
    }

    @Test
    public void magazineDetonatesOnce() {
        VoxelGrid<String> grid = filled(9, 9, 9);
        grid.placeMagazine("tnt");
        assertEquals("tnt", grid.get(4, 4, 4));
        assertEquals(729, grid.count());

        assertNull(grid.detonateMagazine(grid.explode(0, 0, 0, 2, new Random(1))));
        VoxelGrid<String> copy = grid.copy();
        List<VoxelGrid.Voxel<String>> removed = grid.explode(4.5, 4.5, 4.5, 1, new Random(1));
        assertNotNull(grid.detonateMagazine(removed));
        assertNull(grid.detonateMagazine(removed));
        assertEquals("tnt", copy.get(4, 4, 4));
        assertEquals(1, copy.intact(), 0);
    }

    @Test
    public void largestPartIsCropped() {
        VoxelGrid<String> grid = new VoxelGrid<>(8, 8, 8);
        grid.set(0, 0, 0, "dust");
        for (int x = 3; x < 6; x++) {
            grid.set(x, 4, 5, "body");
        }

        VoxelGrid<String> part = grid.largestPart();
        assertEquals(3, part.sizeX);
        assertEquals(1, part.sizeY);
        assertEquals(1, part.sizeZ);
        assertEquals(3, part.count());
        assertEquals(1, part.intact(), 0);
    }

    @Test
    public void meshAlwaysCoversExactlyTheVisibleVoxels() {
        VoxelGrid<String> grid = filled(12, 10, 11);
        VoxelMesh<String> mesh = new VoxelMesh<>(grid);
        List<VoxelBox<String>> boxes = new ArrayList<>(mesh.update().added());
        assertTrue("too many boxes: " + boxes.size(), boxes.size() < 40);
        assertCovered(grid, boxes);

        Random random = new Random(3);
        for (int i = 0; i < 25; i++) {
            grid.explode(random.nextDouble() * 12, random.nextDouble() * 10, random.nextDouble() * 11, 2.5, random);
            grid.collapse();
            VoxelMesh.Change<String> change = mesh.update();
            assertTrue(boxes.containsAll(change.removed()));
            boxes.removeAll(change.removed());
            boxes.addAll(change.added());
            assertCovered(grid, boxes);
        }
    }

    private static void assertCovered(VoxelGrid<String> grid, List<VoxelBox<String>> boxes) {
        Map<Integer, String> covered = new HashMap<>();
        for (VoxelBox<String> box : boxes) {
            for (int x = box.x(); x < box.x() + box.sizeX(); x++) {
                for (int y = box.y(); y < box.y() + box.sizeY(); y++) {
                    for (int z = box.z(); z < box.z() + box.sizeZ(); z++) {
                        assertNull("overlapping boxes", covered.put(grid.index(x, y, z), box.material()));
                        assertEquals(grid.get(x, y, z), box.material());
                    }
                }
            }
        }
        for (VoxelGrid.Voxel<String> voxel : grid.exposedVoxels()) {
            assertEquals(voxel.material(), covered.get(grid.index(voxel.x(), voxel.y(), voxel.z())));
        }
    }
}
