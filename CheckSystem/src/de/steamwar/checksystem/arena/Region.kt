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

package de.steamwar.checksystem.arena

import de.steamwar.detection.Box
import org.bukkit.Location
import org.bukkit.block.Block

/**
 * A box of blocks. The minimum is inclusive, the maximum exclusive.
 */
data class Region(val minX: Int, val minY: Int, val minZ: Int, val maxX: Int, val maxY: Int, val maxZ: Int) {

    val centerX get() = (minX + maxX) / 2.0
    val centerZ get() = (minZ + maxZ) / 2.0
    val sizeX get() = maxX - minX
    val sizeZ get() = maxZ - minZ

    fun contains(x: Int, y: Int, z: Int) = x in minX until maxX && y in minY until maxY && z in minZ until maxZ

    operator fun contains(block: Block) = contains(block.x, block.y, block.z)

    operator fun contains(location: Location) = contains(location.blockX, location.blockY, location.blockZ)

    fun toBox() = Box(minX, minY, minZ, maxX, maxY, maxZ)

    fun expand(blocks: Int) = Region(minX - blocks, minY - blocks, minZ - blocks, maxX + blocks, maxY + blocks, maxZ + blocks)

    inline fun forEachBlock(action: (x: Int, y: Int, z: Int) -> Unit) {
        for (x in minX until maxX) {
            for (z in minZ until maxZ) {
                for (y in minY until maxY) {
                    action(x, y, z)
                }
            }
        }
    }

    inline fun forEachChunk(action: (x: Int, z: Int) -> Unit) {
        for (x in (minX shr 4)..((maxX - 1) shr 4)) {
            for (z in (minZ shr 4)..((maxZ - 1) shr 4)) {
                action(x, z)
            }
        }
    }
}
