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

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.bukkit.Material;

/**
 * Items in the hotbar while a mode is recorded, in this order.
 */
@Getter
@RequiredArgsConstructor
enum CrewTool {
    /** Everything works as usual, changed settings are noticed */
    HAND(Material.FEATHER, 0),
    TNT(Material.TNT, 1),
    /** Has the clicked TNT placed after everything else */
    ORDER(Material.ARROW, 2),
    /** Has a block clicked until another one is as wanted */
    UNTIL(Material.REDSTONE_TORCH, 3),
    CONDITION(Material.OBSERVER, 4),
    WAIT(Material.CLOCK, 5),
    SAVE(Material.LIME_DYE, 6),
    /** The slot between is for picked blocks, and against discarding by accident */
    CANCEL(Material.BARRIER, 8);

    private final Material icon;
    private final int slot;

    /**
     * @return whether the item does something else than usual blocks and items
     */
    boolean isSpecial() {
        return this != HAND && this != TNT;
    }
}
