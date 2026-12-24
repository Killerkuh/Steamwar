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

import java.util.HashMap;
import java.util.Map;

/**
 * Scales a schematic down to the size of a miniature.
 * Only blocks that can be seen from the outside are used, everything behind them is replaced by a filler.
 * This way miniatures do not reveal the technology of a WarGear.
 */
class HullSampler<T> {

    interface BlockSource<T> {

        /**
         * @return the material of the block or {@code null} for air
         */
        T get(int x, int y, int z);
    }

    /**
     * Share of a cell that has to be filled for a voxel, so that thin parts do not vanish.
     */
    private static final double MIN_FILL = 0.4;

    private static final byte SOLID = 1;
    private static final byte OUTSIDE = 2;
    private static final byte VISIBLE = 4;

    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final BlockSource<T> source;
    private final byte[] flags;

    HullSampler(int sizeX, int sizeY, int sizeZ, BlockSource<T> source) {
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.source = source;
        this.flags = new byte[sizeX * sizeY * sizeZ];
    }

    VoxelGrid<T> sample(int maxX, int maxY, int maxZ, T filler) {
        findHull();

        double scale = Math.max(1, Math.max((double) sizeX / maxX, Math.max((double) sizeY / maxY, (double) sizeZ / maxZ)));
        VoxelGrid<T> grid = new VoxelGrid<>(cells(sizeX, scale), cells(sizeY, scale), cells(sizeZ, scale));
        for (int x = 0; x < grid.sizeX; x++) {
            for (int y = 0; y < grid.sizeY; y++) {
                for (int z = 0; z < grid.sizeZ; z++) {
                    grid.set(x, y, z, sampleCell(x, y, z, grid, filler));
                }
            }
        }
        return grid.largestPart();
    }

    private static int cells(int size, double scale) {
        return Math.max(1, (int) Math.round(size / scale));
    }

    private T sampleCell(int cellX, int cellY, int cellZ, VoxelGrid<T> grid, T filler) {
        int total = 0;
        int filled = 0;
        Map<T, Integer> visible = new HashMap<>();
        for (int x = start(cellX, sizeX, grid.sizeX); x < start(cellX + 1, sizeX, grid.sizeX); x++) {
            for (int y = start(cellY, sizeY, grid.sizeY); y < start(cellY + 1, sizeY, grid.sizeY); y++) {
                for (int z = start(cellZ, sizeZ, grid.sizeZ); z < start(cellZ + 1, sizeZ, grid.sizeZ); z++) {
                    total++;
                    byte flag = flags[index(x, y, z)];
                    if ((flag & OUTSIDE) == 0) filled++;
                    if ((flag & VISIBLE) != 0) visible.merge(source.get(x, y, z), 1, Integer::sum);
                }
            }
        }
        if (filled < total * MIN_FILL) return null;

        return visible.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(filler);
    }

    private static int start(int cell, int size, int cells) {
        return (int) ((long) cell * size / cells);
    }

    /**
     * Looks at the schematic from all six sides. Everything in front of the first block is outside.
     */
    private void findHull() {
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    if (source.get(x, y, z) != null) flags[index(x, y, z)] = SOLID;
                }
            }
        }

        int stepX = 1;
        int stepZ = sizeX;
        int stepY = sizeX * sizeZ;
        for (int y = 0; y < sizeY; y++) {
            for (int z = 0; z < sizeZ; z++) {
                lookThrough(index(0, y, z), stepX, sizeX);
            }
            for (int x = 0; x < sizeX; x++) {
                lookThrough(index(x, y, 0), stepZ, sizeZ);
            }
        }
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                lookThrough(index(x, 0, z), stepY, sizeY);
            }
        }
    }

    private void lookThrough(int start, int step, int length) {
        look(start, step, length);
        look(start + step * (length - 1), -step, length);
    }

    private void look(int start, int step, int length) {
        for (int i = 0, index = start; i < length; i++, index += step) {
            if ((flags[index] & SOLID) != 0) {
                flags[index] |= VISIBLE;
                return;
            }
            flags[index] |= OUTSIDE;
        }
    }

    private int index(int x, int y, int z) {
        return x + sizeX * (z + sizeZ * y);
    }
}
