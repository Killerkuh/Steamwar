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

/** Read access to the blocks of the world, implemented by the adapters. */
interface BlockView {

    /** Whether the block currently emits light and can be a searchlight. */
    fun isLightSource(position: BlockPosition): Boolean

    /** Whether one can look through the block, true for air. */
    fun isTransparent(position: BlockPosition): Boolean
}

/** Whether nothing blocks the straight view from the position to the enemy-side face of the dimensions. */
internal fun BlockView.seesEnemy(position: BlockPosition, dimensions: Box, toEnemy: Direction): Boolean =
    generateSequence(position + toEnemy) { it + toEnemy }
        .take(dimensions.blocksToFace(position, toEnemy).coerceAtLeast(0))
        .all(this::isTransparent)
