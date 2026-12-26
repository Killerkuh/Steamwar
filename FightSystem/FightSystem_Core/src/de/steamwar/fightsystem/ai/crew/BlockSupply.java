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

package de.steamwar.fightsystem.ai.crew;

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Objects;
import java.util.Optional;

/**
 * The blocks a bot got from its kit besides TNT.
 */
public class BlockSupply {

    private final Deque<ItemStack> stacks = new ArrayDeque<>();

    public BlockSupply(ItemStack[] kit) {
        Arrays.stream(kit).filter(Objects::nonNull).filter(stack -> stack.getType() != Material.TNT).map(ItemStack::clone).forEach(stacks::add);
    }

    public static boolean isBuildingBlock(Material type) {
        return type.isBlock() && type.isOccluding() && !type.hasGravity() && !type.isInteractable() && type != Material.TNT && type != Material.REDSTONE_BLOCK;
    }

    /**
     * @return how many building blocks are left
     */
    public int amount() {
        return stacks.stream().filter(stack -> isBuildingBlock(stack.getType())).mapToInt(ItemStack::getAmount).sum();
    }

    /**
     * @return the type of the building block, there has to be one
     */
    public Material use() {
        return take(stacks.stream().filter(stack -> isBuildingBlock(stack.getType())).findFirst().orElseThrow());
    }

    private Material take(ItemStack stack) {
        Material type = stack.getType();
        if (stack.subtract().isEmpty()) stacks.removeIf(ItemStack::isEmpty);
        return type;
    }

    private Optional<ItemStack> find(BlockData data) {
        return stacks.stream().filter(stack -> stack.getType() == data.getPlacementMaterial()).findFirst();
    }

    /**
     * @return whether there is the same block, building blocks can replace each other
     */
    public boolean has(BlockData data) {
        return find(data).isPresent() || (isBuildingBlock(data.getMaterial()) && amount() > 0);
    }

    /**
     * @return what to place instead of the block
     */
    public BlockData use(BlockData data) {
        Optional<ItemStack> same = find(data);
        if (same.isEmpty()) return use().createBlockData();

        take(same.get());
        return data;
    }
}
