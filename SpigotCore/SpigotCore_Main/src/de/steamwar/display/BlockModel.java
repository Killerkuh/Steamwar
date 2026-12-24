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

package de.steamwar.display;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Blocks for a {@link BlockHologram}. Equal full blocks next to each other are merged, as every box is an entity for the client.
 * Their texture is stretched over the whole box.
 *
 * @param boxes ordered from the bottom to the top
 */
public record BlockModel(int sizeX, int sizeY, int sizeZ, List<Box> boxes) {

    /**
     * Larger than the blocks, otherwise it flickers where the same blocks are in the world.
     */
    private static final float OVERLAP = 0.004F;

    /**
     * Equal blocks merged to one cuboid.
     */
    public record Box(int x, int y, int z, int sizeX, int sizeY, int sizeZ, BlockData block) {

        /**
         * @return the transformation of a block display at the lowest corner of the box to show it in full size
         */
        public Transformation fullSize() {
            return new Transformation(
                    new Vector3f(-OVERLAP / 2),
                    new Quaternionf(),
                    new Vector3f(sizeX + OVERLAP, sizeY + OVERLAP, sizeZ + OVERLAP),
                    new Quaternionf()
            );
        }
    }

    @FunctionalInterface
    public interface BlockGetter {
        /**
         * @return the block at this position or null for air
         */
        BlockData get(int x, int y, int z);
    }

    /**
     * Takes a while for large models. It can run on any thread if the blocks can be read there.
     */
    public static BlockModel of(int sizeX, int sizeY, int sizeZ, BlockGetter getter) {
        return of(sizeX, sizeY, sizeZ, getter, BlockModel::isFullBlock);
    }

    static BlockModel of(int sizeX, int sizeY, int sizeZ, BlockGetter getter, Predicate<BlockData> mergeable) {
        return new Merger(sizeX, sizeY, sizeZ, getter, mergeable).merge();
    }

    private static boolean isFullBlock(BlockData block) {
        return ((CraftBlockData) block).getState().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /**
     * Merges the blocks to as few cuboids as a greedy search finds.
     */
    private static class Merger {

        private final int sizeX;
        private final int sizeY;
        private final int sizeZ;
        /**
         * Null for air and for blocks that are already part of a box.
         */
        private final BlockData[] blocks;

        /**
         * Others like slabs would be stretched.
         */
        private final Predicate<BlockData> mergeable;

        private Merger(int sizeX, int sizeY, int sizeZ, BlockGetter getter, Predicate<BlockData> mergeable) {
            this.mergeable = mergeable;
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.blocks = new BlockData[sizeX * sizeY * sizeZ];
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    for (int x = 0; x < sizeX; x++) {
                        blocks[index(x, y, z)] = getter.get(x, y, z);
                    }
                }
            }
        }

        private int index(int x, int y, int z) {
            return (y * sizeZ + z) * sizeX + x;
        }

        private BlockModel merge() {
            List<Box> boxes = new ArrayList<>();
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    for (int x = 0; x < sizeX; x++) {
                        if (blocks[index(x, y, z)] != null) boxes.add(takeBox(x, y, z));
                    }
                }
            }
            return new BlockModel(sizeX, sizeY, sizeZ, boxes);
        }

        private Box takeBox(int x, int y, int z) {
            BlockData block = blocks[index(x, y, z)];
            if (!mergeable.test(block)) {
                blocks[index(x, y, z)] = null;
                return new Box(x, y, z, 1, 1, 1, block);
            }

            int endX = x + 1;
            while (endX < sizeX && consistsOf(block, endX, endX + 1, y, y + 1, z, z + 1)) endX++;
            int endY = y + 1;
            while (endY < sizeY && consistsOf(block, x, endX, endY, endY + 1, z, z + 1)) endY++;
            int endZ = z + 1;
            while (endZ < sizeZ && consistsOf(block, x, endX, y, endY, endZ, endZ + 1)) endZ++;

            for (int takenY = y; takenY < endY; takenY++) {
                for (int takenZ = z; takenZ < endZ; takenZ++) {
                    for (int takenX = x; takenX < endX; takenX++) {
                        blocks[index(takenX, takenY, takenZ)] = null;
                    }
                }
            }
            return new Box(x, y, z, endX - x, endY - y, endZ - z, block);
        }

        private boolean consistsOf(BlockData block, int fromX, int toX, int fromY, int toY, int fromZ, int toZ) {
            for (int y = fromY; y < toY; y++) {
                for (int z = fromZ; z < toZ; z++) {
                    for (int x = fromX; x < toX; x++) {
                        if (!block.equals(blocks[index(x, y, z)])) return false;
                    }
                }
            }
            return true;
        }
    }
}
