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

class LookoutTest {

    @Test
    fun countsTheTransparentBlocksTowardsTheEnemy() {
        for (toEnemy in Direction.entries) {
            val blocks = TestBlocks()
            // Room of 3x2x3 blocks with a wall around it
            val room = Box(10, 5, 10, 13, 7, 13)
            val walls = Box(9, 4, 9, 14, 8, 14)
            blocks.solid += walls.positions().filter { it !in room }
            val center = BlockPosition(11, 5, 11)
            val window = center + toEnemy + toEnemy
            val upperWindow = window.copy(y = 6)
            blocks.solid -= setOf(window, upperWindow)
            assertEquals(2, Lookout.transparentBlocks(room, Box(0, 0, 0, 30, 20, 30), toEnemy, blocks), "$toEnemy")

            blocks.solid += upperWindow + toEnemy
            assertEquals(1, Lookout.transparentBlocks(room, Box(0, 0, 0, 30, 20, 30), toEnemy, blocks), "$toEnemy")
        }
    }
}
