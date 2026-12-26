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

import de.steamwar.fightsystem.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.type.Door;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.util.BoundingBox;

import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The real blocks of the arena. Bots may only use it for blocks they see or touch, see {@link Knowledge}.
 */
public class ArenaBlocks implements BlockView {

    public static final ArenaBlocks INSTANCE = new ArenaBlocks();

    private static final Set<Material> WATER = EnumSet.of(Material.WATER, Material.BUBBLE_COLUMN, Material.KELP, Material.KELP_PLANT, Material.SEAGRASS, Material.TALL_SEAGRASS);

    private final Map<BlockState, BlockShape> shapes = new IdentityHashMap<>();

    private ArenaBlocks() {
    }

    @Override
    public BlockShape get(int x, int y, int z) {
        // Asked very often, creating the data every time would take too long
        BlockState state = ((CraftWorld) Config.world).getHandle().getBlockState(new BlockPos(x, y, z));
        BlockShape known = shapes.get(state);
        if (known != null) return known;

        Block block = Config.world.getBlockAt(x, y, z);
        BlockShape shape = shape(block, block.getBlockData());
        shapes.put(state, shape);
        return shape;
    }

    private static BlockShape shape(Block block, BlockData data) {
        Material type = data.getMaterial();
        if (type.isAir()) return BlockShape.EMPTY;
        if (WATER.contains(type)) return BlockShape.WATER;
        if (!(data instanceof Openable openable) || type == Material.IRON_DOOR || type == Material.IRON_TRAPDOOR) return shape(block, data, null, 0);

        Openable toggled = (Openable) openable.clone();
        toggled.setOpen(!openable.isOpen());
        int otherHalf = 0;
        if (data instanceof Door door) otherHalf = door.getHalf() == Bisected.Half.BOTTOM ? 1 : -1;
        return shape(block, data, shape(block, toggled, null, 0), otherHalf);
    }

    private static BlockShape shape(Block block, BlockData data, BlockShape toggled, int otherHalf) {
        Material type = data.getMaterial();
        List<BoundingBox> boxes = List.copyOf(data.getCollisionShape(block.getLocation()).getBoundingBoxes());
        return new BlockShape(boxes, Tag.CLIMBABLE.isTagged(type), isTransparent(type), isHazard(type), toggled, otherHalf);
    }

    private static boolean isTransparent(Material type) {
        String name = type.name();
        return name.contains("GLASS") || name.endsWith("FENCE") || name.endsWith("FENCE_GATE") || name.endsWith("BARS") || name.endsWith("CHAIN") || type == Material.BARRIER;
    }

    private static boolean isHazard(Material type) {
        return type == Material.LAVA || type == Material.FIRE || type == Material.SOUL_FIRE;
    }
}
