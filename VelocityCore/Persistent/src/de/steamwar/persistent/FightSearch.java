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

package de.steamwar.persistent;

import com.velocitypowered.api.proxy.Player;

/**
 * A player looking for an opponent. Holds names only, as the configs behind them are replaced by a softreload.
 *
 * @param mode internal name of the gamemode
 * @param map  null if any map is okay
 */
public record FightSearch(Player player, String mode, String map) {

    public boolean mapMatches(FightSearch other) {
        return map == null || other.map == null || map.equals(other.map);
    }
}
