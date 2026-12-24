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

object Lookout {

    /**
     * Counts the block faces of the marked lookout through which one can look at the enemy: the lines from the back of
     * the region to the enemy-side face of the dimensions that only cross transparent blocks. Open air counts as well.
     *
     * @param region marked region in world coordinates, must not include the wall behind the lookout
     * @param dimensions allowed dimensions of the schematic in world coordinates, without the extension
     */
    @JvmStatic
    fun transparentBlocks(region: Box, dimensions: Box, toEnemy: Direction, blocks: BlockView): Int =
        region.positions()
            .filter { region.blocksToFace(it, toEnemy.opposite()) == 0 }
            .count { blocks.isTransparent(it) && blocks.seesEnemy(it, dimensions, toEnemy) }
}
