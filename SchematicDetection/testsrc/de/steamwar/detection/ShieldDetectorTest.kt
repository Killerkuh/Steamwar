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

class ShieldDetectorTest {

    private val arena = TestArena(true)
    private val detector = ShieldDetector(arena.frame, arena.dimensions, arena.ownRegion)

    private fun push(from: Collection<BlockPosition>, z: Int) = detector.blocksMoved(
        from.map { BlockMove(arena.frame.toWorld(it), arena.frame.toWorld(it.copy(z = it.z + z))) }
    )

    private fun wall(x: IntRange, y: IntRange, z: Int) = x.flatMap { blockX -> y.map { BlockPosition(blockX, it, z) } }

    @Test
    fun pushedWallIsOneShieldAtItsFurthestPosition() {
        push(wall(5..9, 5..9, 20), 1)
        push(wall(5..9, 5..9, 21), 1)
        push(wall(5..9, 5..9, 22), 1)
        val extended = listOf(Shield(wall(5..9, 5..9, 23).toSet()))
        assertEquals(extended, detector.shields(emptyList()))

        push(wall(5..9, 5..9, 23), -1)
        push(wall(5..9, 5..9, 22), -1)
        assertEquals(extended, detector.shields(emptyList()))
    }

    @Test
    fun blocksPushedInARowKeepTheirIdentity() {
        val row = listOf(BlockPosition(5, 5, 21), BlockPosition(5, 5, 22))
        push(listOf(BlockPosition(5, 5, 21)), 1)
        push(row, 1)
        assertEquals(setOf(BlockPosition(5, 5, 22), BlockPosition(5, 5, 23)), detector.shields(emptyList()).single().blocks)
    }

    @Test
    fun singleExtendingBlocksAreNoShield() {
        push(listOf(BlockPosition(5, 5, 21)), 1)
        push(listOf(BlockPosition(5, 5, 22)), 1)
        push(listOf(BlockPosition(12, 5, 21)), 1)
        assertEquals(emptyList(), detector.shields(emptyList()))
    }

    @Test
    fun movementInsideTheSchematicAndFlyingMachinesAreNoShields() {
        push(wall(5..9, 5..9, 10), 1)
        for (z in 21..29) push(wall(20..22, 5..6, z), 1)
        assertEquals(emptyList(), detector.shields(emptyList()))
    }

    @Test
    fun launchDevicesAreNoShieldButAShieldInFrontOfACannonIs() {
        val cannon = Cannon(setOf(BlockPosition(6, 6, 15)), 1, 8, 1, false, null)
        push(wall(5..7, 5..7, 21), 1)
        push(wall(20..30, 5..7, 21), 1)
        assertEquals(listOf(Shield(wall(20..30, 5..7, 22).toSet())), detector.shields(listOf(cannon)))
        assertEquals(1, detector.shields(listOf(cannon.copy(ignitionPoints = setOf(BlockPosition(25, 6, 15))))).count { it.blocks.size == 33 })
    }
}
