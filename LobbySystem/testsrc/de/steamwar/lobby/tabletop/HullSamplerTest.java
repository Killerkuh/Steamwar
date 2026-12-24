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

import static org.junit.Assert.*;

public class HullSamplerTest {

    private static boolean isHull(int size, int x, int y, int z) {
        return x == 0 || y == 0 || z == 0 || x == size - 1 || y == size - 1 || z == size - 1;
    }

    @Test
    public void technologyStaysHidden() {
        int size = 30;
        VoxelGrid<String> grid = new HullSampler<>(size, size, size, (x, y, z) -> {
            if (isHull(size, x, y, z)) return "hull";
            return x % 2 == 0 ? "secret" : null;
        }).sample(10, 10, 10, "filler");

        assertEquals(1000, grid.count());
        assertEquals("hull", grid.get(0, 5, 5));
        assertEquals("filler", grid.get(5, 5, 5));
        assertTrue(grid.voxels().stream().noneMatch(voxel -> voxel.material().equals("secret")));
    }

    @Test
    public void proportionsAreKept() {
        VoxelGrid<String> grid = new HullSampler<>(60, 20, 40, (x, y, z) -> "hull").sample(15, 11, 13, "filler");
        assertEquals(15, grid.sizeX);
        assertEquals(5, grid.sizeY);
        assertEquals(10, grid.sizeZ);
    }

    @Test
    public void smallSchematicsAreNotScaledUp() {
        VoxelGrid<String> grid = new HullSampler<>(5, 4, 3, (x, y, z) -> "hull").sample(15, 11, 13, "filler");
        assertEquals(60, grid.count());
    }

    @Test
    public void emptySchematicHasNoVoxels() {
        assertEquals(0, new HullSampler<String>(5, 5, 5, (x, y, z) -> null).sample(15, 11, 13, "filler").count());
    }
}
