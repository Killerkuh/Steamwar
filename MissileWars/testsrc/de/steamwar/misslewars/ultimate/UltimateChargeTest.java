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


package de.steamwar.misslewars.ultimate;

import org.junit.Test;

import static org.junit.Assert.*;

public class UltimateChargeTest {

    @Test
    public void reportsCompletionExactlyOnce() {
        UltimateCharge charge = new UltimateCharge();
        assertFalse(charge.add(99.9));
        assertFalse(charge.isReady());
        assertEquals(99, charge.getPercent());
        assertTrue(charge.add(5));
        assertTrue(charge.isReady());
        assertEquals(100, charge.getPercent());
        assertFalse(charge.add(5));
    }

    @Test
    public void resetStartsOver() {
        UltimateCharge charge = new UltimateCharge();
        charge.add(UltimateCharge.FULL);
        charge.reset();
        assertFalse(charge.isReady());
        assertEquals(0, charge.getPercent());
        assertTrue(charge.add(UltimateCharge.FULL));
    }
}
