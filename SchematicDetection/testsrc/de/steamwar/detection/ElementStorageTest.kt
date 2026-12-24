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

class ElementStorageTest {

    /** Rows of older versions have to stay readable. */
    @Test
    fun storedFormatIsStable() {
        val shield = Shield(setOf(BlockPosition(5, 4, 22), BlockPosition(6, 4, 22)))
        val storedShield = """{"blocks":[{"x":5,"y":4,"z":22},{"x":6,"y":4,"z":22}]}"""
        assertEquals(storedShield, shield.toMeasurements())
        assertEquals(shield, shieldFromMeasurements(storedShield))

        val storedLookout = """{"transparentBlocks":3}"""
        assertEquals(storedLookout, MarkedLookout(Box(0, 0, 0, 1, 1, 1), 3).toMeasurements())
        assertEquals(3, transparentBlocksFromMeasurements(storedLookout))
    }

    @Test
    fun boxesKeepTheirBlocksWhenConverted() {
        for (rotated in listOf(false, true)) {
            val frame = TestArena(rotated).frame
            val relative = Box(2, 3, 4, 7, 6, 5)
            val world = frame.toWorld(relative)

            assertEquals(relative.positions().map(frame::toWorld).toSet(), world.positions().toSet(), "rotated: $rotated")
            assertEquals(relative, frame.toRelative(world))
        }
    }
}
