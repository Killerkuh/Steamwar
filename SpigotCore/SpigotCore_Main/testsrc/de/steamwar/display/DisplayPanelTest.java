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

import org.bukkit.Location;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DisplayPanelTest {

    private static final double EPSILON = 1e-9;

    @Test
    public void relativeToFollowsTheYawOnly() {
        // Looking south and to the ground, west is to the right
        Location south = DisplayPanel.relativeTo(new Location(null, 10, 20, 30, 0, 70), 2, 1, 0.5);
        assertEquals(9, south.getX(), EPSILON);
        assertEquals(20.5, south.getY(), EPSILON);
        assertEquals(32, south.getZ(), EPSILON);

        // Looking west, north is to the right
        Location west = DisplayPanel.relativeTo(new Location(null, 10, 20, 30, 90, 0), 2, 1, 0.5);
        assertEquals(8, west.getX(), EPSILON);
        assertEquals(29, west.getZ(), EPSILON);
    }
}
