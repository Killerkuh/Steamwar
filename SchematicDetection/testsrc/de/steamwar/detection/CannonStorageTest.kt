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

package de.steamwar.detection

import kotlin.test.Test
import kotlin.test.assertEquals

class CannonStorageTest {

    @Test
    fun measurementsRebuildTheCannon() {
        val manual = Cannon(setOf(BlockPosition(5, 4, 10), BlockPosition(6, 4, -1)), 3, 8, 1, false, null)
        val automatic = manual.copy(longestBurst = 7, automatic = true, minShotTicks = 80)

        assertEquals(manual, cannonFromMeasurements(manual.toMeasurements()))
        assertEquals(automatic, cannonFromMeasurements(automatic.toMeasurements()))
    }

    /** Rows of older versions have to stay readable. */
    @Test
    fun storedFormatIsStable() {
        val stored = """{"ignitionPoints":[{"x":5,"y":4,"z":10}],"shots":2,"projectiles":8,"longestBurst":1,"automatic":false}"""
        assertEquals(stored, Cannon(setOf(BlockPosition(5, 4, 10)), 2, 8, 1, false, null).toMeasurements())
    }
}
