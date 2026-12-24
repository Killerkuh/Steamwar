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

/**
 * Tuning of the cannon detection, distances are in blocks.
 *
 * @param cannonDistance ignition points up to this far apart belong to the same cannon
 * @param inputDistance a player input counts for the nearest cannon up to this far away
 * @param shotWindowTicks projectiles ignited within this many ticks after the first one belong to the same shot
 * @param maxManualShots a manual cannon may fire this many shots per loading (Crossbow), more make it an auto cannon
 */
data class CannonSettings @JvmOverloads constructor(
    val cannonDistance: Double = 3.0,
    val inputDistance: Double = 6.0,
    val shotWindowTicks: Int = 10,
    val maxManualShots: Int = 3
)

/**
 * Measurements of a cannon.
 *
 * @param ignitionPoints where its projectiles were ignited, relative to the schematic
 * @param shots number of shots fired
 * @param projectiles most projectiles in a single shot
 * @param longestBurst most shots fired without a player input in between
 * @param automatic whether a burst was too long for a manual cannon
 * @param minShotTicks shortest time in game ticks between two shots of an automatic burst, null for manual cannons
 */
data class Cannon(
    val ignitionPoints: Set<BlockPosition>,
    val shots: Int,
    val projectiles: Int,
    val longestBurst: Int,
    val automatic: Boolean,
    val minShotTicks: Int?
) {

    internal fun merge(other: Cannon) = Cannon(
        ignitionPoints + other.ignitionPoints,
        shots + other.shots,
        maxOf(projectiles, other.projectiles),
        maxOf(longestBurst, other.longestBurst),
        automatic || other.automatic,
        listOfNotNull(minShotTicks, other.minShotTicks).minOrNull()
    )
}

/** Projectiles of a cannon that were ignited together. */
data class Shot(val firstTick: Long, val lastTick: Long, val projectiles: Int) {

    /** Compares both ends, so a first or last projectile that missed the enemy half does not shorten the time. */
    internal fun ticksSince(previous: Shot) = maxOf(firstTick - previous.firstTick, lastTick - previous.lastTick).toInt()
}

/** Consecutive shots without a player input in between. */
data class Burst(val shots: List<Shot>, val automatic: Boolean)

/** A cannon as one [CannonDetector] saw it. */
data class CannonSighting(val cannon: Cannon, val bursts: List<Burst>)
