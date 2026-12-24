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

class SearchlightDetectorTest {

    @Test
    fun findsFourSearchlightsAndIgnoresTheRearFacingOne() {
        for (rotated in listOf(false, true)) {
            val arena = TestArena(rotated)
            val frame = arena.frame
            val blocks = TestBlocks()
            // Hull at the front with openings for the searchlights and a hull at the back
            val searchlights = listOf(4, 12, 24, 32).map { BlockPosition(it, 12, 19) }
            for (x in 0 until 37) {
                for (y in 0 until 26) {
                    if (searchlights.none { it.x == x && it.y == y }) blocks.solid += frame.toWorld(BlockPosition(x, y, 20))
                    blocks.solid += frame.toWorld(BlockPosition(x, y, 2))
                }
            }
            // Always on, although visible from the front
            blocks.lights += frame.toWorld(BlockPosition(18, 20, 21))

            val detector = SearchlightDetector(frame, arena.ownRegion, arena.dimensions, blocks)
            val off = detector.snapshot()
            blocks.lights += searchlights.map(frame::toWorld)
            // Facing backwards
            blocks.lights += frame.toWorld(BlockPosition(18, 12, 1))
            // Inside the hull
            blocks.lights += frame.toWorld(BlockPosition(18, 12, 10))

            assertEquals(searchlights.toSet(), detector.detect(off), "rotated: $rotated")
        }
    }

    @Test
    fun findsSearchlightsThatWereCovered() {
        val arena = TestArena()
        val blocks = TestBlocks()
        val searchlight = BlockPosition(4, 12, 19)
        val cover = arena.frame.toWorld(BlockPosition(4, 12, 20))
        blocks.lights += arena.frame.toWorld(searchlight)
        blocks.solid += cover

        val detector = SearchlightDetector(arena.frame, arena.ownRegion, arena.dimensions, blocks)
        val off = detector.snapshot()
        blocks.solid -= cover

        assertEquals(setOf(searchlight), detector.detect(off))
    }
}
