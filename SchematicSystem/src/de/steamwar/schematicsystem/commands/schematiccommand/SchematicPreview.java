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

package de.steamwar.schematicsystem.commands.schematiccommand;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.registry.BlockMaterial;
import de.steamwar.display.BlockModel;
import de.steamwar.sql.SchematicData;
import de.steamwar.sql.SchematicNode;
import org.bukkit.block.data.BlockData;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * A miniature of a schematic and its size in blocks.
 */
record SchematicPreview(BlockModel model, BlockVector3 size) {

    private static final int MAX_LENGTH = 96;
    /**
     * Every box is an entity that moves once per second.
     */
    private static final int MAX_BOXES = 5000;
    private static final long MAX_VOLUME = 10_000_000;

    /**
     * Takes a while for large schematics, so do not call this on the main thread.
     */
    static SchematicPreview load(SchematicNode node) throws IOException {
        try (Clipboard clipboard = new SchematicData(node).load()) {
            BlockVector3 size = clipboard.getDimensions();
            if ((long) size.x() * size.y() * size.z() > MAX_VOLUME) {
                throw new IOException("Schematic " + node.getId() + " is too large for a preview");
            }

            int scale = Math.ceilDiv(Math.max(size.x(), Math.max(size.y(), size.z())), MAX_LENGTH);
            BlockModel model = new Sampler(clipboard, size, scale).toModel();
            while (model.boxes().size() > MAX_BOXES) {
                scale++;
                model = new Sampler(clipboard, size, scale).toModel();
            }
            return new SchematicPreview(model, size);
        }
    }

    /**
     * Combines cubes of blocks to one block each, so large schematics do not need too many entities.
     */
    private static class Sampler {

        private static final int[][] DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

        private final Clipboard clipboard;
        private final BlockVector3 size;
        private final int scale;
        private final BlockData[][][] blocks;
        /**
         * The blocks that can be seen from outside, others only cost entities.
         */
        private final boolean[][][] visible;

        private Sampler(Clipboard clipboard, BlockVector3 size, int scale) {
            this.clipboard = clipboard;
            this.size = size;
            this.scale = scale;
            this.blocks = new BlockData[Math.ceilDiv(size.x(), scale)][Math.ceilDiv(size.y(), scale)][Math.ceilDiv(size.z(), scale)];
            for (int x = 0; x < blocks.length; x++) {
                for (int y = 0; y < blocks[x].length; y++) {
                    for (int z = 0; z < blocks[x][y].length; z++) {
                        blocks[x][y][z] = mostFrequentBlock(x * scale, y * scale, z * scale);
                    }
                }
            }
            this.visible = new boolean[blocks.length][blocks[0].length][blocks[0][0].length];
            findVisible();
        }

        /**
         * @return null if there are no visible blocks
         */
        private BlockData mostFrequentBlock(int fromX, int fromY, int fromZ) {
            BlockVector3 corner = clipboard.getMinimumPoint();
            Map<BlockState, Integer> counts = new HashMap<>();
            for (int x = fromX; x < Math.min(fromX + scale, size.x()); x++) {
                for (int y = fromY; y < Math.min(fromY + scale, size.y()); y++) {
                    for (int z = fromZ; z < Math.min(fromZ + scale, size.z()); z++) {
                        BlockState block = clipboard.getBlock(corner.add(x, y, z));
                        BlockMaterial material = block.getBlockType().getMaterial();
                        // Block displays do not show liquids
                        if (!material.isAir() && !material.isLiquid()) counts.merge(block, 1, Integer::sum);
                    }
                }
            }
            return counts.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(entry -> BukkitAdapter.adapt(entry.getKey()))
                    .orElse(null);
        }

        private BlockModel toModel() {
            return BlockModel.of(blocks.length, blocks[0].length, blocks[0][0].length, (x, y, z) -> visible[x][y][z] ? blocks[x][y][z] : null);
        }

        /**
         * Goes from the outside through air, glass and everything else that does not hide what is behind it.
         */
        private void findVisible() {
            Deque<int[]> open = new ArrayDeque<>();
            for (int x = 0; x < blocks.length; x++) {
                for (int y = 0; y < blocks[x].length; y++) {
                    for (int z = 0; z < blocks[x][y].length; z++) {
                        boolean outside = x == 0 || y == 0 || z == 0
                                || x == blocks.length - 1 || y == blocks[x].length - 1 || z == blocks[x][y].length - 1;
                        if (outside) see(x, y, z, open);
                    }
                }
            }
            while (!open.isEmpty()) {
                int[] position = open.poll();
                for (int[] direction : DIRECTIONS) {
                    see(position[0] + direction[0], position[1] + direction[1], position[2] + direction[2], open);
                }
            }
        }

        private void see(int x, int y, int z, Deque<int[]> open) {
            if (x < 0 || y < 0 || z < 0 || x >= blocks.length || y >= blocks[x].length || z >= blocks[x][y].length) return;
            if (visible[x][y][z]) return;

            visible[x][y][z] = true;
            BlockData block = blocks[x][y][z];
            if (block == null || !block.getMaterial().isOccluding()) open.add(new int[]{x, y, z});
        }
    }
}
