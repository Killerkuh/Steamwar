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

import org.bukkit.Material;

/**
 * The WarGear for bots and for players who have not chosen one of their own.
 */
class DefaultMiniature {

    private static final int WIDTH = 13;
    private static final int HEIGHT = 11;
    private static final int DEPTH = 11;

    private DefaultMiniature() {
    }

    static VoxelGrid<Material> create(int side) {
        Material accent = accent(side);
        VoxelGrid<Material> grid = new VoxelGrid<>(WIDTH, HEIGHT, DEPTH);

        // Tracks
        fill(grid, 0, 0, 0, 2, 1, 10, Material.BLACK_CONCRETE);
        fill(grid, 10, 0, 0, 12, 1, 10, Material.BLACK_CONCRETE);
        fill(grid, 3, 1, 1, 9, 1, 9, Material.GRAY_CONCRETE);

        // Hull with chamfered edges
        fill(grid, 1, 2, 1, 11, 2, 9, Material.LIGHT_GRAY_CONCRETE);
        fill(grid, 0, 3, 0, 12, 5, 10, Material.LIGHT_GRAY_CONCRETE);
        fill(grid, 0, 4, 0, 12, 4, 10, accent);
        fill(grid, 1, 6, 1, 11, 6, 9, Material.LIGHT_GRAY_CONCRETE);

        // Cannon ports
        for (int x = 2; x <= 10; x += 4) {
            fill(grid, x, 3, 10, x, 5, 10, Material.BLACK_CONCRETE);
        }

        // Bridge with windows
        fill(grid, 3, 7, 3, 9, 9, 7, Material.WHITE_CONCRETE);
        fill(grid, 4, 8, 7, 8, 8, 7, Material.LIGHT_BLUE_CONCRETE);
        fill(grid, 4, 10, 4, 8, 10, 6, accent);

        // Chimneys
        fill(grid, 1, 7, 2, 1, 9, 3, Material.GRAY_CONCRETE);
        fill(grid, 11, 7, 2, 11, 9, 3, Material.GRAY_CONCRETE);
        return grid;
    }

    private static Material accent(int side) {
        return side == 0 ? Material.BLUE_CONCRETE : Material.RED_CONCRETE;
    }

    private static void fill(VoxelGrid<Material> grid, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Material material) {
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    grid.set(x, y, z, material);
                }
            }
        }
    }
}
