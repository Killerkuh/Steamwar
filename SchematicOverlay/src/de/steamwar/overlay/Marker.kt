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
import kotlin.math.max

/**
 * How the elements of a schematic look, the messages use the same colors.
 */
enum class MarkerStyle(val rgb: Int, val size: Float) {
    /** Around a cannon that exceeded a limit */
    VIOLATION(0xFF00FF, 2f),
    CANNON(0xFF0000, 1f),
    LIGHT(0xFFFF00, 1f),
    SHIELD(0x00FFFF, 1f),
    BRIDGE(0x00FF00, 1f),
    LOOKOUT(0xFFFFFF, 1f),
}

/**
 * The outlines of the [boxes] in the world.
 *
 * @param label text above the boxes, visible through blocks
 */
class Marker(val style: MarkerStyle, boxes: Collection<Box>, val label: String? = null) {

    constructor(style: MarkerStyle, box: Box, label: String? = null) : this(style, listOf(box), label)

    val bounds = Box(
        boxes.minOf { it.minX }, boxes.minOf { it.minY }, boxes.minOf { it.minZ },
        boxes.maxOf { it.maxX }, boxes.maxOf { it.maxY }, boxes.maxOf { it.maxZ },
    )

    /** Corners of blocks, neighbouring boxes share them */
    val points: Set<BlockPosition> = boxes.flatMapTo(LinkedHashSet(), ::outline)

    internal fun squaredDistance(x: Double, y: Double, z: Double): Double {
        val dx = outside(x, bounds.minX, bounds.maxX)
        val dy = outside(y, bounds.minY, bounds.maxY)
        val dz = outside(z, bounds.minZ, bounds.maxZ)
        return dx * dx + dy * dy + dz * dz
    }

    private fun outside(value: Double, min: Int, max: Int) = max(max(min - value, value - max), 0.0)

    private fun outline(box: Box): List<BlockPosition> {
        val edges = 4 * (box.maxX - box.minX + box.maxY - box.minY + box.maxZ - box.minZ)
        val step = 1 + edges / MAX_EDGE_POINTS
        val points = mutableListOf<BlockPosition>()
        for (x in positions(box.minX, box.maxX, step)) {
            for (y in positions(box.minY, box.maxY, step)) {
                for (z in positions(box.minZ, box.maxZ, step)) {
                    val borders = listOf(x == box.minX || x == box.maxX, y == box.minY || y == box.maxY, z == box.minZ || z == box.maxZ)
                    if (borders.count { it } >= 2) points += BlockPosition(x, y, z)
                }
            }
        }
        return points
    }

    private fun positions(min: Int, max: Int, step: Int) = (min until max step step) + max

    private companion object {
        /** Bigger boxes get gaps between the points */
        const val MAX_EDGE_POINTS = 120
    }
}

/** The points to draw of one marker. */
internal data class VisiblePoints(val style: MarkerStyle, val points: List<BlockPosition>)

/**
 * Picks at most [limit] points for a viewer at this position: cannons that exceeded a limit first, then the nearest elements.
 */
internal fun Collection<Marker>.visiblePoints(x: Double, y: Double, z: Double, limit: Int): List<VisiblePoints> {
    val byImportance = sortedWith(compareBy<Marker> { it.style != MarkerStyle.VIOLATION }.thenBy { it.squaredDistance(x, y, z) })
    var remaining = limit
    return byImportance.takeWhile { remaining > 0 }.map { marker ->
        val points = marker.points.take(remaining)
        remaining -= points.size
        VisiblePoints(marker.style, points)
    }
}
