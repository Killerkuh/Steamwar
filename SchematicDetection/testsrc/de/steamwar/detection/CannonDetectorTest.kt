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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CannonDetectorTest {

    private val cannon = BlockPosition(5, 4, 10)

    @Test
    fun findsEveryCannonAndIgnoresPropellant() {
        val arena = TestArena()
        val cannons = (0 until 9).map { BlockPosition(1 + it * 4, 4, 10) }
        cannons.forEachIndexed { index, position -> arena.manualShot(100L + index, position) }

        val sightings = arena.detector.sightings()
        assertEquals(9, sightings.size)
        sightings.forEach {
            assertEquals(1, it.cannon.shots)
            assertEquals(8, it.cannon.projectiles)
            assertFalse(it.cannon.automatic)
        }
    }

    @Test
    fun relativePositionsDoNotDependOnTheRotation() {
        val (normal, rotated) = listOf(false, true).map { rotated ->
            TestArena(rotated).also { it.manualShot(100, cannon) }.detector.sightings()
        }
        assertEquals(normal, rotated)
        assertEquals(setOf(cannon, cannon.copy(y = 5)), normal.single().cannon.ignitionPoints)
    }

    @Test
    fun rotatedFrameConvertsBothWays() {
        val frame = TestArena(true).frame
        assertEquals(BlockPosition(36, 0, 121), frame.toWorld(BlockPosition(0, 0, 0)))
        assertEquals(BlockPosition(-2, 3, 25), frame.toRelative(frame.toWorld(BlockPosition(-2, 3, 25))))
        assertEquals(Direction.SOUTH, frame.relativeToEnemy)
    }

    @Test
    fun reloadedShotsAreManual() {
        val arena = TestArena()
        repeat(6) { arena.manualShot(100L + it * 400, cannon) }

        val sighting = arena.detector.sightings().single()
        assertEquals(6, sighting.cannon.shots)
        assertEquals(1, sighting.cannon.longestBurst)
        assertFalse(sighting.cannon.automatic)
        assertNull(sighting.cannon.minShotTicks)
    }

    @Test
    fun shotsWithoutInputAreAutomatic() {
        val arena = TestArena()
        val neighbour = cannon.copy(x = cannon.x + 5)
        arena.load(50, cannon)
        repeat(6) {
            arena.shot(100L + it * 80, cannon)
            // The crew of another cannon does not interrupt the auto cannon
            arena.manualShot(150L + it * 80, neighbour)
        }

        val (auto, manual) = arena.detector.sightings().map { it.cannon }.sortedBy { it.ignitionPoints.first().x }
        assertTrue(auto.automatic)
        assertEquals(6, auto.longestBurst)
        assertEquals(80, auto.minShotTicks)
        assertFalse(manual.automatic)
        assertEquals(6, manual.shots)
    }

    @Test
    fun crossbowIsManual() {
        val arena = TestArena()
        arena.load(50, cannon)
        repeat(3) { arena.shot(100L + it * 20, cannon) }

        val measured = arena.detector.sightings().single().cannon
        assertEquals(3, measured.longestBurst)
        assertFalse(measured.automatic)
    }

    @Test
    fun missingProjectilesDoNotShortenTheTimeBetweenShots() {
        val arena = TestArena()
        repeat(5) { shot ->
            // The first projectile of the third shot does not reach the enemy
            (0L..6L).filter { shot != 2 || it > 0 }.forEach { arena.tnt(100L + shot * 80 + it, cannon) }
        }
        assertEquals(80, arena.detector.sightings().single().cannon.minShotTicks)
    }

    @Test
    fun projectilesCountOnceTheyLeaveTheOwnHalf() {
        for (rotated in listOf(false, true)) {
            val arena = TestArena(rotated)
            val lastOwn = if (rotated) arena.ownRegion.minZ else arena.ownRegion.maxZ - 1
            val firstNeutral = lastOwn + arena.frame.toEnemy.z
            arena.tnt(100, cannon, BlockPosition(18, 5, lastOwn))
            assertEquals(emptyList(), arena.detector.sightings())

            arena.tnt(200, cannon, BlockPosition(18, 5, firstNeutral))
            assertEquals(1, arena.detector.sightings().single().cannon.projectiles)
        }
    }

    @Test
    fun bouncedProjectilesDoNotCreateCannons() {
        val arena = TestArena()
        arena.manualShot(100, cannon)
        // Thrown back into the own half
        arena.tnt(100, cannon, BlockPosition(30, 5, 20))
        // Stored TNT ignited by it, flying into the enemy half
        arena.tnt(180, BlockPosition(30, 5, 15), ignitedByExplosion = true)
        // Enemy TNT bouncing back from the own hull
        arena.detector.tntSpawned(1000, BlockPosition(18, 5, 100), 100, false)
        arena.detector.tntExploded(1000, BlockPosition(18, 5, 70))

        val measured = arena.detector.sightings().single().cannon
        assertEquals(8, measured.projectiles)
        assertEquals(1, measured.shots)
    }

    @Test
    fun withoutProjectilesThereAreNoCannons() {
        assertEquals(emptyList(), TestArena().detector.sightings())
    }
}
