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
 * Finds the searchlights by comparing the light sources the enemy can see before and after the player turns them on. A
 * searchlight can be switched or covered. Scans blocks, so only use it once per step of the self-check and not in fights.
 *
 * @param region region to search in world coordinates
 * @param dimensions allowed dimensions of the schematic in world coordinates, without the extension
 */
class SearchlightDetector(
    private val frame: SchematicFrame,
    private val region: Box,
    private val dimensions: Box,
    private val blocks: BlockView
) {

    /** World positions of all light sources visible from the front, taken while the searchlights are off or covered. */
    fun snapshot(): Set<BlockPosition> = region.positions()
        .filterTo(HashSet()) { blocks.isLightSource(it) && blocks.seesEnemy(it, dimensions, frame.toEnemy) }

    /**
     * Call while the searchlights are on.
     *
     * @param off the [snapshot] from when they were off
     * @return relative positions of the light sources that became visible, compare their number with the limit
     */
    fun detect(off: Set<BlockPosition>): Set<BlockPosition> = (snapshot() - off).mapTo(LinkedHashSet(), frame::toRelative)
}
