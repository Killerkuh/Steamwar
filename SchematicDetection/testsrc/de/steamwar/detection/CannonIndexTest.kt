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
import kotlin.test.assertTrue

class CannonIndexTest {

    private val limits = CannonLimits(
        cannons = 9,
        autoCannons = 2,
        projectiles = 8,
        mainCannonProjectiles = 12,
        autoCannonMinShots = 5,
        autoCannonMinTicks = 80
    )
    private val cannon = BlockPosition(5, 4, 10)
    private val other = BlockPosition(15, 4, 10)

    private fun sightings(play: TestArena.() -> Unit) = TestArena().apply(play).detector.sightings()

    private fun TestArena.autoCannon(position: BlockPosition, shots: Int, ticks: Int) {
        load(50, position)
        repeat(shots) { shot(100L + it * ticks, position) }
    }

    private fun kinds(sightings: List<CannonSighting>) = CannonIndex.EMPTY
        .record(sightings, DetectionSource.SELF_CHECK)
        .violations(limits, sightings)
        .map { it.kind }

    @Test
    fun selfCheckFixesImmediatelyAndFightsAfterTheSecond() {
        val seen = sightings { manualShot(100, cannon) }
        assertTrue(CannonIndex.EMPTY.record(seen, DetectionSource.SELF_CHECK).cannons.single().fixed)

        val first = CannonIndex.EMPTY.record(seen, DetectionSource.FIGHT)
        assertFalse(first.cannons.single().fixed)
        val second = first.record(seen, DetectionSource.FIGHT).cannons.single()
        assertTrue(second.fixed)
        assertEquals(2, second.sightings)
        assertEquals(2, second.cannon.shots)
    }

    @Test
    fun swivelModulesDoNotCreateFixedCannons() {
        var index = CannonIndex.EMPTY.record(sightings { manualShot(100, cannon) }, DetectionSource.SELF_CHECK)
        // Swivelled to the left, to the right and to both sides in the same fight
        for (offsets in listOf(listOf(-2), listOf(2), listOf(-2, 2), listOf(-2, 2))) {
            val seen = sightings {
                offsets.forEachIndexed { shot, offset ->
                    manualShot(100L + shot * 400, cannon.copy(x = cannon.x + offset))
                }
            }
            index = index.record(seen, DetectionSource.FIGHT)
        }
        assertEquals(5, index.cannons.single().sightings)
    }

    @Test
    fun sameSchematicOnBothTeamsCountsAsOneFight() {
        val seen = sightings { manualShot(100, cannon) }
        val index = CannonIndex.EMPTY.record(seen + seen, DetectionSource.FIGHT)
        assertEquals(1, index.cannons.single().sightings)
        assertFalse(index.cannons.single().fixed)
    }

    @Test
    fun knownCannonsKeepTheirPlace() {
        val index = CannonIndex.EMPTY
            .record(sightings { manualShot(100, other) }, DetectionSource.FIGHT)
            .record(sightings { manualShot(100, cannon); manualShot(100, other) }, DetectionSource.FIGHT)
        assertEquals(listOf(2, 1), index.cannons.map { it.sightings })
    }

    @Test
    fun compliantSchematicHasNoViolations() {
        assertEquals(emptyList(), kinds(sightings {
            repeat(6) { manualShot(100, BlockPosition(1 + it * 4, 4, 10)) }
            manualShot(100, BlockPosition(25, 4, 10), 12)
            autoCannon(BlockPosition(29, 4, 10), 5, 80)
            autoCannon(BlockPosition(33, 4, 10), 7, 100)
        }))
    }

    @Test
    fun onlyFixedCannonsCountTowardsTheLimit() {
        val tenCannons = sightings {
            repeat(10) { manualShot(100, BlockPosition(1 + it % 5 * 5, 4 + it / 5 * 8, 10)) }
        }
        val afterOneFight = CannonIndex.EMPTY.record(tenCannons, DetectionSource.FIGHT)
        assertEquals(emptyList(), afterOneFight.violations(limits, tenCannons))

        val violation = afterOneFight.record(tenCannons, DetectionSource.FIGHT).violations(limits, tenCannons).single()
        assertEquals(CannonViolation(CannonViolationKind.TOO_MANY_CANNONS, 10, 9, null, null), violation)
    }

    @Test
    fun tooManyAutoCannons() {
        assertEquals(listOf(CannonViolationKind.TOO_MANY_AUTO_CANNONS), kinds(sightings {
            repeat(3) { autoCannon(BlockPosition(5 + it * 10, 4, 10), 5, 80) }
        }))
    }

    @Test
    fun onlyTheMainCannonMayFireMoreProjectiles() {
        val selfCheck = sightings { manualShot(100, cannon, 12); manualShot(100, other) }
        val index = CannonIndex.EMPTY.record(selfCheck, DetectionSource.SELF_CHECK)
        assertEquals(emptyList(), index.violations(limits, selfCheck))

        // A single shot of another cannon is enough, even if the main cannon stays silent
        val fight = sightings { manualShot(100, other); manualShot(500, other, 10) }
        val violation = index.record(fight, DetectionSource.FIGHT).violations(limits, fight).single()
        assertEquals(CannonViolationKind.TOO_MANY_PROJECTILES, violation.kind)
        assertEquals(10, violation.measured)
        assertEquals(8, violation.limit)
        assertEquals(500, violation.tick)
    }

    @Test
    fun autoCannonIsNeverTheMainCannon() {
        assertEquals(listOf(CannonViolationKind.TOO_MANY_PROJECTILES), kinds(sightings {
            load(50, cannon)
            repeat(5) { shot(100L + it * 80, cannon, 10) }
        }))
    }

    @Test
    fun tooFastAndTooFewShots() {
        val seen = sightings { autoCannon(cannon, 4, 40) }
        val violations = CannonIndex.EMPTY.record(seen, DetectionSource.SELF_CHECK).violations(limits, seen)
        assertEquals(
            listOf(CannonViolationKind.AUTO_CANNON_TOO_FAST to 40, CannonViolationKind.AUTO_CANNON_TOO_FEW_SHOTS to 4),
            violations.map { it.kind to it.measured }
        )
    }

    @Test
    fun damagedAutoCannonIsNoViolation() {
        val index = CannonIndex.EMPTY.record(sightings { autoCannon(cannon, 6, 80) }, DetectionSource.SELF_CHECK)
        val fight = sightings { autoCannon(cannon, 4, 80) }
        assertEquals(emptyList(), index.record(fight, DetectionSource.FIGHT).violations(limits, fight))
    }
}
