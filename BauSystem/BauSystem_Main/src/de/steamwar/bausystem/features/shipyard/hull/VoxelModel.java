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

import java.util.ArrayList;
import java.util.List;

/**
 * The blocks of a hull inside a box starting at 0, 0, 0.
 */
public final class VoxelModel {

    /**
     * Blocks of the same part merged to one cuboid.
     */
    public record Box(int x, int y, int z, int sizeX, int sizeY, int sizeZ, HullPart part) {
    }

    @FunctionalInterface
    public interface BlockConsumer {
        void accept(int x, int y, int z, HullPart part);
    }

    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final byte[] parts;

    VoxelModel(int sizeX, int sizeY, int sizeZ) {
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.parts = new byte[sizeX * sizeY * sizeZ];
    }

    public int sizeX() {
        return sizeX;
    }

    public int sizeY() {
        return sizeY;
    }

    public int sizeZ() {
        return sizeZ;
    }

    public HullPart get(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) return HullPart.AIR;
        return HullPart.byId(parts[index(x, y, z)]);
    }

    void set(int x, int y, int z, HullPart part) {
        parts[index(x, y, z)] = (byte) part.ordinal();
    }

    private int index(int x, int y, int z) {
        return (y * sizeZ + z) * sizeX + x;
    }

    public void forEachBlock(BlockConsumer consumer) {
        for (int y = 0; y < sizeY; y++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int x = 0; x < sizeX; x++) {
                    byte part = parts[index(x, y, z)];
                    if (part != 0) consumer.accept(x, y, z, HullPart.byId(part));
                }
            }
        }
    }

    /**
     * Removes every block that cannot be seen from the outside, only a shell of one block remains.
     */
    VoxelModel hollow() {
        VoxelModel shell = new VoxelModel(sizeX, sizeY, sizeZ);
        forEachBlock((x, y, z, part) -> {
            if (isVisible(part, get(x - 1, y, z)) || isVisible(part, get(x + 1, y, z))
                    || isVisible(part, get(x, y - 1, z)) || isVisible(part, get(x, y + 1, z))
                    || isVisible(part, get(x, y, z - 1)) || isVisible(part, get(x, y, z + 1))) {
                shell.set(x, y, z, part);
            }
        });
        return shell;
    }

    private static boolean isVisible(HullPart part, HullPart neighbour) {
        return neighbour == HullPart.AIR || neighbour == HullPart.GLASS && part != HullPart.GLASS;
    }

    /**
     * @return the model with its front, which points to positive x, turned to the given direction
     */
    public VoxelModel turn(BowDirection direction) {
        if (direction == BowDirection.EAST) return this;

        VoxelModel turned = direction.isAlongX() ? new VoxelModel(sizeX, sizeY, sizeZ) : new VoxelModel(sizeZ, sizeY, sizeX);
        forEachBlock((x, y, z, part) -> {
            switch (direction) {
                case WEST -> turned.set(sizeX - 1 - x, y, sizeZ - 1 - z, part);
                case SOUTH -> turned.set(sizeZ - 1 - z, y, x, part);
                case NORTH -> turned.set(z, y, sizeX - 1 - x, part);
                default -> throw new IllegalStateException("Unexpected direction " + direction);
            }
        });
        return turned;
    }

    /**
     * Merges the blocks to as few cuboids as a greedy search finds, ordered from the bottom to the top.
     */
    public List<Box> toBoxes() {
        List<Box> boxes = new ArrayList<>();
        boolean[] used = new boolean[parts.length];
        forEachBlock((x, y, z, part) -> {
            if (used[index(x, y, z)]) return;

            int endX = x + 1;
            while (endX < sizeX && isFree(used, endX, endX + 1, y, y + 1, z, z + 1, part)) endX++;
            int endY = y + 1;
            while (endY < sizeY && isFree(used, x, endX, endY, endY + 1, z, z + 1, part)) endY++;
            int endZ = z + 1;
            while (endZ < sizeZ && isFree(used, x, endX, y, endY, endZ, endZ + 1, part)) endZ++;

            for (int usedY = y; usedY < endY; usedY++) {
                for (int usedZ = z; usedZ < endZ; usedZ++) {
                    for (int usedX = x; usedX < endX; usedX++) {
                        used[index(usedX, usedY, usedZ)] = true;
                    }
                }
            }
            boxes.add(new Box(x, y, z, endX - x, endY - y, endZ - z, part));
        });
        return boxes;
    }

    private boolean isFree(boolean[] used, int fromX, int toX, int fromY, int toY, int fromZ, int toZ, HullPart part) {
        for (int y = fromY; y < toY; y++) {
            for (int z = fromZ; z < toZ; z++) {
                for (int x = fromX; x < toX; x++) {
                    int index = index(x, y, z);
                    if (used[index] || parts[index] != part.ordinal()) return false;
                }
            }
        }
        return true;
    }
}
