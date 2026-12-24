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

package de.steamwar.bausystem.features.shipyard.hull;

/**
 * What a block of a generated hull is used for, the {@link Palette} decides which material it gets.
 */
public enum HullPart {
    AIR,
    HULL,
    ACCENT,
    KEEL,
    DECK,
    STRUCTURE,
    GLASS,
    DETAIL,
    LIGHT;

    private static final HullPart[] VALUES = values();

    static HullPart byId(byte id) {
        return VALUES[id];
    }
}
