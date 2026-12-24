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

import kotlin.math.abs

/**
 * Tuning of the shield detection.
 *
 * @param minBlocks smaller groups are single extending blocks and no shield
 * @param launchDeviceDistance blocks at most this far beside the line of fire of a cannon belong to its launch device
 */
data class ShieldSettings @JvmOverloads constructor(
    val minBlocks: Int = 2,
    val launchDeviceDistance: Int = 2
)

/** @param from where the block was before, for falling blocks where they started to fall */
data class BlockMove(val from: BlockPosition, val to: BlockPosition)

/** @param blocks where the blocks were at their furthest, relative to the schematic */
data class Shield(val blocks: Set<BlockPosition>)

/**
 * Finds shields from blocks that are pushed out of the schematic. All positions passed in are world positions.
 *
 * @param dimensions allowed dimensions of the schematic, without the extension
 * @param ownRegion region including the extension, blocks leaving it are flying machines and no shield
 */
class ShieldDetector @JvmOverloads constructor(
    private val frame: SchematicFrame,
    private val dimensions: Box,
    private val ownRegion: Box,
    private val settings: ShieldSettings = ShieldSettings()
) {

    private class PushedBlock(var furthest: BlockPosition)

    private val pushedBlocks = HashMap<BlockPosition, PushedBlock>()
    private val blocks = LinkedHashSet<PushedBlock>()

    /** Pass all blocks moved by one piston event together, as they take each other's place. */
    fun blocksMoved(moves: Collection<BlockMove>) {
        // The common case in a fight: technology moving inside the schematic
        if (moves.all { it.to in dimensions && it.from !in pushedBlocks }) return

        val moved = moves.map { it.to to pushedBlocks.remove(it.from) }
        for ((position, known) in moved) {
            if (position !in ownRegion) {
                blocks.remove(known)
                continue
            }
            if (known == null && position in dimensions) continue

            val block = known ?: PushedBlock(position).also(blocks::add)
            if (dimensions.overshoot(position) > dimensions.overshoot(block.furthest)) block.furthest = position
            pushedBlocks[position] = block
        }
    }

    /** All shields seen so far, also if they are retracted again. The launch devices of the given cannons are left out. */
    fun shields(cannons: List<Cannon>): List<Shield> {
        val ignitionPoints = cannons.flatMap { it.ignitionPoints }
        return blocks.mapTo(LinkedHashSet()) { frame.toRelative(it.furthest) }
            .groupConnected { a, b -> abs(a.x - b.x) <= 1 && abs(a.y - b.y) <= 1 && abs(a.z - b.z) <= 1 }
            .filter { it.size >= settings.minBlocks }
            .filter { group -> ignitionPoints.none { point -> group.all { isBesideLineOfFire(it, point) } } }
            .map(::Shield)
    }

    private fun isBesideLineOfFire(block: BlockPosition, ignitionPoint: BlockPosition): Boolean {
        val toEnemy = frame.relativeToEnemy
        val dx = block.x - ignitionPoint.x
        val dz = block.z - ignitionPoint.z
        val forward = dx * toEnemy.x + dz * toEnemy.z
        val sideways = if (toEnemy.x == 0) dx else dz
        return forward > 0 && abs(sideways) <= settings.launchDeviceDistance &&
            abs(block.y - ignitionPoint.y) <= settings.launchDeviceDistance
    }
}
