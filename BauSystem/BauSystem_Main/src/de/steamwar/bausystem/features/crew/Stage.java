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
 * What a click on a block without a purpose adds to the recipe.
 */
@Getter
@RequiredArgsConstructor
public enum Stage {
    /** Blocks used during the setup, for example to extend the shields */
    SETUP(Material.SHIELD),
    /** Blocks starting the MG or SFA between the setup and the fight */
    STARTERS(Material.REDSTONE_TORCH),
    CANNONS(Material.TNT),
    /** Nothing gets recorded, everything works as usual */
    OPERATE(Material.LEVER);

    private final Material icon;
}
