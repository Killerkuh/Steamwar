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

package de.steamwar.overlay

import de.steamwar.detection.BlockPosition
import de.steamwar.detection.Box
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkerTest {

    private fun block(x: Int) = Box(x, 0, 0, x + 1, 1, 1)

    @Test
    fun `neighbouring blocks share their corners`() {
        assertEquals(12, Marker(MarkerStyle.SHIELD, listOf(block(0), block(1))).points.size)
    }

    @Test
    fun `big regions keep their corners but get gaps`() {
        val region = Box(0, 0, 0, 100, 50, 100)
        val points = Marker(MarkerStyle.LOOKOUT, region).points
        assertTrue(points.size <= 200, "${points.size} points")
        assertTrue(points.containsAll(listOf(BlockPosition(0, 0, 0), BlockPosition(100, 50, 100), BlockPosition(100, 0, 0))))
    }

    @Test
    fun `violations come first and then the nearest elements up to the limit`() {
        val far = Marker(MarkerStyle.LIGHT, block(50))
        val near = Marker(MarkerStyle.LIGHT, block(10))
        val violation = Marker(MarkerStyle.VIOLATION, block(100))

        val visible = listOf(far, near, violation).visiblePoints(0.0, 0.0, 0.0, 20)

        assertEquals(listOf(MarkerStyle.VIOLATION, MarkerStyle.LIGHT, MarkerStyle.LIGHT), visible.map { it.style })
        assertEquals(listOf(8, 8, 4), visible.map { it.points.size })
        assertEquals(near.points.toList(), visible[1].points)
    }
}
