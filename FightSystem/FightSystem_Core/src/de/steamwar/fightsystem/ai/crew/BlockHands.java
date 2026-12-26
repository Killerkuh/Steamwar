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

import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.utils.DevWatchers;
import lombok.experimental.UtilityClass;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Material;
import org.bukkit.Note;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.Lectern;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.type.Comparator;
import org.bukkit.block.data.type.DaylightDetector;
import org.bukkit.block.data.type.NoteBlock;
import org.bukkit.block.data.type.Repeater;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;

import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * What a player could do to a block with bare hands. Callers have to check whether the bot can reach it.
 */
@UtilityClass
class BlockHands {

    /** Lecterns do not have their page as block state */
    private static final String PAGE = "page=";

    Block block(Cell cell) {
        return Config.world.getBlockAt(cell.x(), cell.y(), cell.z());
    }

    /**
     * @return everybody except for the one who places it and those who only watch
     */
    Collection<Entity> inTheWay(Block block, Entity placing) {
        return block.getWorld().getNearbyEntities(BoundingBox.of(block), other -> other instanceof LivingEntity && other != placing
                && !(other instanceof Player player && DevWatchers.isOnlyWatching(player)));
    }

    /**
     * @return whether something like a string is there, which does not move and has to be broken before anything can be placed
     */
    boolean isOccupied(Block block) {
        return block.isPassable() && !block.isReplaceable();
    }

    /**
     * @param counts which of the blocks around it can be used to place something against
     * @return whether a block could be placed there, against another one or instead of something like tall grass
     */
    boolean isHeld(Block block, Predicate<Cell> counts) {
        if (block.isReplaceable() && !block.getType().isAir() && !block.isLiquid()) return true;
        return Cell.of(block.getLocation()).neighbours().filter(counts).anyMatch(cell -> !block(cell).isReplaceable());
    }

    boolean isPlate(Block block) {
        return block.getType().name().endsWith("PRESSURE_PLATE") || block.getType() == Material.TRIPWIRE;
    }

    /**
     * @param state can also be {@code AIR} or {@code BLOCK}
     */
    boolean fulfills(Block block, String state) {
        boolean empty = block.getType().isAir() || block.isLiquid();
        return switch (state) {
            case "AIR" -> empty;
            case "BLOCK" -> !empty;
            default -> matches(block, state);
        };
    }

    boolean matches(Block block, String state) {
        if (state.startsWith(PAGE)) return block.getState() instanceof Lectern lectern && state.equals(PAGE + lectern.getPage());

        String data = block.getBlockData().getAsString();
        int begin = data.indexOf('[');
        if (begin == -1) return false;
        return Arrays.asList(data.substring(begin + 1, data.length() - 1).split(",")).contains(state);
    }

    /**
     * Brings the block one click closer to the state.
     *
     * @return false if the block cannot be clicked, for example because it was destroyed
     */
    boolean adjust(Block block, String state) {
        if (!state.startsWith(PAGE)) return click(block);
        if (!(block.getState() instanceof Lectern lectern)) return false;

        try {
            lectern.setPage(Integer.parseInt(state.substring(PAGE.length())));
        } catch (IllegalArgumentException e) {
            return false;
        }
        return lectern.update();
    }

    boolean click(Block block) {
        ServerLevel level = ((CraftWorld) block.getWorld()).getHandle();
        BlockPos pos = new BlockPos(block.getX(), block.getY(), block.getZ());
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ButtonBlock button) {
            if (!state.getValue(ButtonBlock.POWERED)) button.press(state, level, pos, null);
            return true;
        }
        if (state.getBlock() instanceof LeverBlock lever) {
            lever.pull(state, level, pos, null);
            return true;
        }
        if (block.getType() == Material.IRON_DOOR || block.getType() == Material.IRON_TRAPDOOR) return false;
        if (state.getBlock() instanceof DoorBlock door) {
            door.setOpen(null, level, state, pos, !state.getValue(DoorBlock.OPEN));
            return true;
        }

        BlockData data = block.getBlockData();
        switch (data) {
            case Repeater repeater -> repeater.setDelay(repeater.getDelay() % repeater.getMaximumDelay() + 1);
            case Comparator comparator -> comparator.setMode(comparator.getMode() == Comparator.Mode.COMPARE ? Comparator.Mode.SUBTRACT : Comparator.Mode.COMPARE);
            case DaylightDetector detector -> detector.setInverted(!detector.isInverted());
            case NoteBlock noteBlock -> noteBlock.setNote(new Note((noteBlock.getNote().getId() + 1) % 25));
            case Openable openable -> openable.setOpen(!openable.isOpen());
            default -> {
                return false;
            }
        }
        block.setBlockData(data);
        // Comparators only calculate their new output on their next tick
        if (data instanceof Comparator) level.scheduleTick(pos, state.getBlock(), 2);
        return true;
    }

    /**
     * @return false if there is no such block, or it would fall off because the one holding it is missing
     */
    boolean canRepair(Block block, BlockData data, BlockSupply blocks) {
        return blocks.has(data) && block.canPlace(data) && isHeld(block, neighbour -> true);
    }

    /**
     * @return the best of the items, or none if the hand is as good
     */
    ItemStack fastestTool(Block block, ItemStack[] items) {
        return Stream.concat(Stream.of(new ItemStack(Material.AIR)), Arrays.stream(items).filter(Objects::nonNull))
                .min(java.util.Comparator.comparingInt(item -> breakTicks(block, item)))
                .orElseThrow();
    }

    /**
     * @return how long a player with this item needs to break the block, -1 if it is unbreakable
     */
    int breakTicks(Block block, ItemStack tool) {
        float hardness = block.getType().getHardness();
        return hardness < 0 ? -1 : (int) Math.ceil(hardness * (block.isPreferredTool(tool) ? 30 : 100) / block.getDestroySpeed(tool));
    }

    /**
     * @return the amount of TNT taken, at most one stack
     */
    int takeTnt(Block block, int limit) {
        if (!(block.getState(false) instanceof Container container)) return 0;

        Inventory inventory = container.getInventory();
        int slot = inventory.first(Material.TNT);
        if (slot == -1) return 0;

        ItemStack stack = inventory.getItem(slot);
        int taken = Math.min(limit, stack.getAmount());
        stack.setAmount(stack.getAmount() - taken);
        inventory.setItem(slot, stack);
        return taken;
    }
}
