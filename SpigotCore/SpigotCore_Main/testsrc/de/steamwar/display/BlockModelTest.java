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

import org.bukkit.block.data.BlockData;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.*;

public class BlockModelTest {

    /**
     * Real block data needs a server.
     */
    private static BlockData block(String name) {
        return (BlockData) Proxy.newProxyInstance(BlockModelTest.class.getClassLoader(), new Class[]{BlockData.class}, (proxy, method, args) -> switch (method.getName()) {
            case "equals" -> name.equals(String.valueOf(args[0]));
            case "hashCode" -> name.hashCode();
            case "toString" -> name;
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static final BlockData STONE = block("stone");
    private static final BlockData GLASS = block("glass");

    @Test
    public void boxesCoverExactlyTheBlocks() {
        Random random = new Random(1);
        for (int i = 0; i < 200; i++) {
            BlockData[][][] blocks = new BlockData[1 + random.nextInt(8)][1 + random.nextInt(8)][1 + random.nextInt(8)];
            for (BlockData[][] plane : blocks) {
                for (BlockData[] row : plane) {
                    for (int z = 0; z < row.length; z++) {
                        row[z] = new BlockData[]{null, STONE, STONE, GLASS}[random.nextInt(4)];
                    }
                }
            }

            BlockModel model = BlockModel.of(blocks.length, blocks[0].length, blocks[0][0].length, (x, y, z) -> blocks[x][y][z], block -> true);
            for (BlockModel.Box box : model.boxes()) {
                for (int x = box.x(); x < box.x() + box.sizeX(); x++) {
                    for (int y = box.y(); y < box.y() + box.sizeY(); y++) {
                        for (int z = box.z(); z < box.z() + box.sizeZ(); z++) {
                            assertSame(box.block(), blocks[x][y][z]);
                            blocks[x][y][z] = null;
                        }
                    }
                }
            }
            for (BlockData[][] plane : blocks) {
                for (BlockData[] row : plane) {
                    for (BlockData block : row) {
                        assertNull(block);
                    }
                }
            }
        }
    }

    @Test
    public void equalBlocksAreMergedFromTheBottomToTheTop() {
        BlockModel model = BlockModel.of(4, 3, 5, (x, y, z) -> block(y == 2 ? "glass" : "stone"), block -> true);

        assertEquals(List.of(
                new BlockModel.Box(0, 0, 0, 4, 2, 5, STONE),
                new BlockModel.Box(0, 2, 0, 4, 1, 5, GLASS)
        ), model.boxes());
    }

    @Test
    public void partialBlocksAreNotMerged() {
        BlockModel model = BlockModel.of(1, 2, 1, (x, y, z) -> STONE, block -> false);

        assertEquals(List.of(
                new BlockModel.Box(0, 0, 0, 1, 1, 1, STONE),
                new BlockModel.Box(0, 1, 0, 1, 1, 1, STONE)
        ), model.boxes());
    }
}
