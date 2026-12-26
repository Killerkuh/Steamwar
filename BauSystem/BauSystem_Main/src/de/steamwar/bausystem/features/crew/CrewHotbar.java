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

package de.steamwar.bausystem.features.crew;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.utils.ItemUtils;
import de.steamwar.inventory.SWItem;
import lombok.RequiredArgsConstructor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.List;

/**
 * Replaces the hotbar of a player with the {@link CrewTool}s as long as they are needed.
 */
@RequiredArgsConstructor
class CrewHotbar {

    private static final int SIZE = 9;
    private static final String TAG = "crew_";

    private final Player player;
    /** What the player had before, null if there are no tools */
    private ItemStack[] own;

    /**
     * @return whether something has changed
     */
    boolean show(boolean tools) {
        if (tools == (own != null)) return false;

        PlayerInventory inventory = player.getInventory();
        if (tools) {
            own = new ItemStack[SIZE];
            for (int slot = 0; slot < SIZE; slot++) {
                own[slot] = inventory.getItem(slot);
                inventory.setItem(slot, null);
            }
            for (CrewTool tool : CrewTool.values()) {
                inventory.setItem(tool.getSlot(), item(tool));
            }
            inventory.setHeldItemSlot(CrewTool.HAND.getSlot());
            return true;
        }

        // They may have been moved
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (tool(inventory.getItem(slot)) != null) inventory.setItem(slot, null);
        }
        for (int slot = 0; slot < SIZE; slot++) {
            inventory.setItem(slot, own[slot]);
        }
        own = null;
        return true;
    }

    private ItemStack item(CrewTool tool) {
        String key = "CREW_TOOL_" + tool.name();
        List<String> lore = Lore.split(BauSystem.MESSAGE.parse(key + "_HINT", player));
        ItemStack item = new SWItem(tool.getIcon(), BauSystem.MESSAGE.parse(key, player), lore, false, null).getItemStack();
        ItemUtils.setItem(item, TAG + tool.name());
        return item;
    }

    /**
     * @return the tool in the main hand, null for everything else
     */
    CrewTool held() {
        return tool(player.getInventory().getItemInMainHand());
    }

    static CrewTool tool(ItemStack item) {
        for (CrewTool tool : CrewTool.values()) {
            if (ItemUtils.isItem(item, TAG + tool.name())) return tool;
        }
        return null;
    }
}
