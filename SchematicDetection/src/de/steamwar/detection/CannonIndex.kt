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

enum class DetectionSource {

    SELF_CHECK,
    FIGHT
}

/**
 * @param sightings number of self-checks and fights the cannon was seen in
 * @param fixed whether the cannon counts towards the limits, see [CannonIndex.record]
 */
data class IndexedCannon(val cannon: Cannon, val sightings: Int, val fixed: Boolean)

/** All limits are the highest or lowest allowed value. [autoCannonMinTicks] is in game ticks, 20 per second. */
data class CannonLimits(
    val cannons: Int,
    val autoCannons: Int,
    val projectiles: Int,
    val mainCannonProjectiles: Int,
    val autoCannonMinShots: Int,
    val autoCannonMinTicks: Int
)

enum class CannonViolationKind {

    TOO_MANY_CANNONS,
    TOO_MANY_AUTO_CANNONS,
    TOO_MANY_PROJECTILES,
    AUTO_CANNON_TOO_FAST,
    AUTO_CANNON_TOO_FEW_SHOTS
}

/**
 * @param tick when the shot in question was ignited, null if the violation is about the number of cannons
 * @param cannon the cannon in question, null if the violation is about the number of cannons
 */
data class CannonViolation(
    val kind: CannonViolationKind,
    val measured: Int,
    val limit: Int,
    val tick: Long?,
    val cannon: Cannon?
)

/**
 * All cannons known of one version of a schematic. A new version starts with [EMPTY].
 *
 * @param cannonDistance same as [CannonSettings.cannonDistance]
 */
class CannonIndex @JvmOverloads constructor(
    val cannons: List<IndexedCannon>,
    private val cannonDistance: Double = CannonSettings().cannonDistance
) {

    /**
     * Adds what was seen in one self-check or one fight. If both teams of a fight use the schematic, pass the sightings
     * of both together, so the fight counts once. A cannon becomes fixed in a self-check or in its second fight.
     *
     * Known cannons keep their place in [cannons] and new ones are appended, so callers can match them to stored rows.
     */
    fun record(sightings: List<CannonSighting>, source: DetectionSource): CannonIndex {
        val updated = cannons.toMutableList()
        val counted = HashSet<Int>()
        for (sighting in sightings) {
            var index = updated.indexOfNearest(sighting.cannon)
            if (index == -1) {
                index = updated.size
                updated += IndexedCannon(sighting.cannon, 0, false)
            } else {
                updated[index] = updated[index].copy(cannon = updated[index].cannon.merge(sighting.cannon))
            }
            if (counted.add(index)) {
                val known = updated[index]
                val count = known.sightings + 1
                val fixed = known.fixed || source == DetectionSource.SELF_CHECK || count >= FIGHTS_UNTIL_FIXED
                updated[index] = known.copy(sightings = count, fixed = fixed)
            }
        }
        return CannonIndex(updated, cannonDistance)
    }

    /**
     * Checks the fixed cannons of this index and every shot of the [sightings], which must be recorded already.
     * Reports only the worst case per cannon and kind.
     */
    fun violations(limits: CannonLimits, sightings: List<CannonSighting>): List<CannonViolation> {
        val violations = mutableListOf<CannonViolation>()
        val fixed = cannons.count { it.fixed }
        if (fixed > limits.cannons) {
            violations += CannonViolation(CannonViolationKind.TOO_MANY_CANNONS, fixed, limits.cannons, null, null)
        }
        val automatic = cannons.count { it.fixed && it.cannon.automatic }
        if (automatic > limits.autoCannons) {
            violations += CannonViolation(CannonViolationKind.TOO_MANY_AUTO_CANNONS, automatic, limits.autoCannons, null, null)
        }

        val mainCannon = mainCannon()
        for (sighting in sightings) {
            val known = cannons[cannons.indexOfNearest(sighting.cannon)]
            val projectileLimit = if (known === mainCannon) limits.mainCannonProjectiles else limits.projectiles
            violations += listOfNotNull(
                tooManyProjectiles(sighting, projectileLimit),
                tooFast(sighting, limits.autoCannonMinTicks),
                tooFewShots(sighting, known.cannon, limits.autoCannonMinShots)
            )
        }
        return violations
    }

    /** The manual cannon with the most projectiles, null if there are only auto cannons. */
    fun mainCannon(): IndexedCannon? = cannons.filter { !it.cannon.automatic }.maxByOrNull { it.cannon.projectiles }

    private fun tooManyProjectiles(sighting: CannonSighting, limit: Int): CannonViolation? {
        val shot = sighting.bursts.flatMap { it.shots }.maxBy { it.projectiles }
        if (shot.projectiles <= limit) return null
        return CannonViolation(CannonViolationKind.TOO_MANY_PROJECTILES, shot.projectiles, limit, shot.firstTick, sighting.cannon)
    }

    private fun tooFast(sighting: CannonSighting, limit: Int): CannonViolation? {
        val (previous, shot) = sighting.bursts.filter { it.automatic }
            .flatMap { it.shots.zipWithNext() }
            .minByOrNull { (previous, shot) -> shot.ticksSince(previous) } ?: return null
        val ticks = shot.ticksSince(previous)
        if (ticks >= limit) return null
        return CannonViolation(CannonViolationKind.AUTO_CANNON_TOO_FAST, ticks, limit, shot.firstTick, sighting.cannon)
    }

    /** Uses the longest known burst, as an auto cannon damaged in a fight may stop early. */
    private fun tooFewShots(sighting: CannonSighting, known: Cannon, limit: Int): CannonViolation? {
        if (known.longestBurst >= limit) return null
        val burst = sighting.bursts.filter { it.automatic }.maxByOrNull { it.shots.size } ?: return null
        return CannonViolation(CannonViolationKind.AUTO_CANNON_TOO_FEW_SHOTS, known.longestBurst, limit, burst.shots.first().firstTick, sighting.cannon)
    }

    /** Position of the [cannon] in [cannons], -1 if it is not recorded. */
    internal fun indexOf(cannon: Cannon) = cannons.indexOfNearest(cannon)

    private fun List<IndexedCannon>.indexOfNearest(cannon: Cannon): Int {
        val (index, distance) = map { it.cannon.ignitionPoints.distance(cannon.ignitionPoints) }
            .withIndex()
            .minByOrNull { it.value } ?: return -1
        return if (distance <= cannonDistance) index else -1
    }

    companion object {

        private const val FIGHTS_UNTIL_FIXED = 2

        @JvmField
        val EMPTY = CannonIndex(emptyList())
    }
}
