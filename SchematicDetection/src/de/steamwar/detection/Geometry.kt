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

import kotlin.math.sqrt

data class BlockPosition(val x: Int, val y: Int, val z: Int) {

    operator fun plus(direction: Direction) = BlockPosition(x + direction.x, y, z + direction.z)

    fun distance(other: BlockPosition): Double {
        val dx = (x - other.x).toDouble()
        val dy = (y - other.y).toDouble()
        val dz = (z - other.z).toDouble()
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}

/** Smallest distance between any two of the positions. */
internal fun Collection<BlockPosition>.distance(others: Collection<BlockPosition>): Double =
    minOf { position -> others.minOf(position::distance) }

/** Splits the positions into groups whose members are transitively connected. */
internal fun Collection<BlockPosition>.groupConnected(connected: (BlockPosition, BlockPosition) -> Boolean): List<Set<BlockPosition>> {
    val remaining = LinkedHashSet(this)
    val groups = mutableListOf<Set<BlockPosition>>()
    while (remaining.isNotEmpty()) {
        val open = ArrayDeque(listOf(remaining.first()))
        remaining.remove(open.first())
        val group = LinkedHashSet<BlockPosition>()
        while (open.isNotEmpty()) {
            val current = open.removeFirst()
            group += current
            val neighbours = remaining.filter { connected(current, it) }
            remaining.removeAll(neighbours.toSet())
            open += neighbours
        }
        groups += group
    }
    return groups
}

/** Cuboid of blocks, the minimum is inclusive and the maximum exclusive like in the `Region` of the FightSystem. */
data class Box(val minX: Int, val minY: Int, val minZ: Int, val maxX: Int, val maxY: Int, val maxZ: Int) {

    /** The corner with the lowest coordinates. */
    val first get() = BlockPosition(minX, minY, minZ)

    /** The corner with the highest coordinates, still part of the box. */
    val last get() = BlockPosition(maxX - 1, maxY - 1, maxZ - 1)

    operator fun contains(position: BlockPosition) =
        position.x in minX until maxX && position.y in minY until maxY && position.z in minZ until maxZ

    fun positions(): Sequence<BlockPosition> = sequence {
        for (y in minY until maxY) {
            for (z in minZ until maxZ) {
                for (x in minX until maxX) {
                    yield(BlockPosition(x, y, z))
                }
            }
        }
    }

    /** How many blocks the position lies outside of this box, 0 inside. */
    internal fun overshoot(position: BlockPosition) = maxOf(
        maxOf(minX - position.x, position.x - maxX + 1, 0),
        maxOf(minY - position.y, position.y - maxY + 1, 0),
        maxOf(minZ - position.z, position.z - maxZ + 1, 0)
    )

    /** Number of blocks between the position and the face of this box in the given direction. */
    internal fun blocksToFace(position: BlockPosition, direction: Direction) = when (direction) {
        Direction.NORTH -> position.z - minZ
        Direction.SOUTH -> maxZ - 1 - position.z
        Direction.WEST -> position.x - minX
        Direction.EAST -> maxX - 1 - position.x
    }

    companion object {

        /** The smallest box with both positions, which can be any opposite corners. */
        @JvmStatic
        fun between(a: BlockPosition, b: BlockPosition) = Box(
            minOf(a.x, b.x), minOf(a.y, b.y), minOf(a.z, b.z),
            maxOf(a.x, b.x) + 1, maxOf(a.y, b.y) + 1, maxOf(a.z, b.z) + 1
        )

        /** The smallest box with all positions, there has to be at least one. */
        @JvmStatic
        fun around(positions: Collection<BlockPosition>) = between(
            BlockPosition(positions.minOf { it.x }, positions.minOf { it.y }, positions.minOf { it.z }),
            BlockPosition(positions.maxOf { it.x }, positions.maxOf { it.y }, positions.maxOf { it.z })
        )
    }
}

enum class Direction(val x: Int, val z: Int) {

    NORTH(0, -1),
    SOUTH(0, 1),
    WEST(-1, 0),
    EAST(1, 0);

    fun opposite() = when (this) {
        NORTH -> SOUTH
        SOUTH -> NORTH
        WEST -> EAST
        EAST -> WEST
    }
}

/**
 * Converts between the world and coordinates relative to the schematic. The relative coordinates start at the minimum
 * corner of the unrotated schematic and stay the same however it is pasted into the arena.
 *
 * @param bounds exact cuboid the schematic occupies in the world after pasting, without any padding
 * @param rotated whether the schematic was pasted rotated by 180 degrees
 * @param toEnemy direction in the world from the schematic to the enemy
 */
data class SchematicFrame(val bounds: Box, val rotated: Boolean, val toEnemy: Direction) {

    /** Direction to the enemy in relative coordinates. */
    val relativeToEnemy: Direction
        get() = if (rotated) toEnemy.opposite() else toEnemy

    fun toRelative(world: BlockPosition) = if (rotated) {
        BlockPosition(bounds.maxX - 1 - world.x, world.y - bounds.minY, bounds.maxZ - 1 - world.z)
    } else {
        BlockPosition(world.x - bounds.minX, world.y - bounds.minY, world.z - bounds.minZ)
    }

    fun toWorld(relative: BlockPosition) = if (rotated) {
        BlockPosition(bounds.maxX - 1 - relative.x, relative.y + bounds.minY, bounds.maxZ - 1 - relative.z)
    } else {
        BlockPosition(relative.x + bounds.minX, relative.y + bounds.minY, relative.z + bounds.minZ)
    }

    fun toRelative(world: Box) = Box.between(toRelative(world.first), toRelative(world.last))

    fun toWorld(relative: Box) = Box.between(toWorld(relative.first), toWorld(relative.last))
}
