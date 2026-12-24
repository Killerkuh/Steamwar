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

package de.steamwar.fightsystem.highlight;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ShellTest {

    @Test
    public void interpolatesAndClamps() {
        Shell shell = new Shell();
        shell.record(10, 0, 0, 0, Side.BLUE);
        shell.record(11, 10, 0, 0, Side.NONE);

        assertEquals(5, shell.at(10.5).getX(), 0.001);
        assertEquals(0, shell.at(3).getX(), 0.001);
        assertEquals(10, shell.at(99).getX(), 0.001);
        assertEquals(Side.BLUE, shell.getOrigin());
    }

    @Test
    public void overwritesTheSameTickAndFillsGaps() {
        Shell shell = new Shell();
        shell.record(10, 0, 0, 0, Side.BLUE);
        shell.record(11, 1, 0, 0, Side.BLUE);
        shell.record(11, 2, 0, 0, Side.BLUE);
        shell.record(14, 8, 0, 0, Side.BLUE);

        assertEquals(14, shell.getLastTick());
        assertEquals(2, shell.at(11).getX(), 0.001);
        assertEquals(2, shell.at(13).getX(), 0.001);
        assertEquals(8, shell.at(14).getX(), 0.001);
    }
}
