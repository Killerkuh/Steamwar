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

import com.google.gson.Gson
import de.steamwar.sql.SchematicIndex
import de.steamwar.sql.SchematicIndex.Element
import de.steamwar.sql.SchematicNode
import de.steamwar.sql.internal.useDb

/**
 * Everything a self-check finds besides the cannons, relative to the schematic.
 *
 * @param bridge region marked by the owner, null without a self-check
 * @param lookout region marked by the owner, null without a self-check
 */
data class SchematicElements(
    val lights: Set<BlockPosition>,
    val shields: List<Shield>,
    val bridge: Box?,
    val lookout: MarkedLookout?
)

/** @param transparentBlocks see [Lookout.transparentBlocks] */
data class MarkedLookout(val region: Box, val transparentBlocks: Int)

/**
 * Keeps the [SchematicElements] of a schematic version in the `SchematicIndex` table, the cannons are in the
 * [CannonStorage]. There is one row per light, shield and marked region.
 */
object ElementStorage {

    private val ELEMENTS = listOf(Element.LIGHT, Element.SHIELD, Element.BRIDGE, Element.LOOKOUT)

    @JvmStatic
    fun load(node: SchematicNode, version: Int): SchematicElements {
        val rows = SchematicIndex.get(node, version).groupBy { it.element }
        return SchematicElements(
            rows[Element.LIGHT].orEmpty().mapTo(LinkedHashSet()) { it.region.toBox().first },
            rows[Element.SHIELD].orEmpty().map { shieldFromMeasurements(it.measurements) },
            rows[Element.BRIDGE]?.first()?.region?.toBox(),
            rows[Element.LOOKOUT]?.first()?.let { MarkedLookout(it.region.toBox(), transparentBlocksFromMeasurements(it.measurements)) }
        )
    }

    /** Replaces what an earlier self-check of the same version found. */
    @JvmStatic
    fun recordSelfCheck(node: SchematicNode, version: Int, elements: SchematicElements) = useDb {
        SchematicIndex.deleteFromSelfCheck(node, version, ELEMENTS)

        fun create(element: Element, box: Box, measurements: String = "{}") {
            val region = SchematicIndex.Region(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)
            SchematicIndex.createFromSelfCheck(node, version, element, region, measurements)
        }
        elements.lights.forEach { create(Element.LIGHT, Box.between(it, it)) }
        elements.shields.forEach { create(Element.SHIELD, Box.around(it.blocks), it.toMeasurements()) }
        elements.bridge?.let { create(Element.BRIDGE, it) }
        elements.lookout?.let { create(Element.LOOKOUT, it.region, it.toMeasurements()) }
    }

    private fun SchematicIndex.Region.toBox() = Box(minX, minY, minZ, maxX, maxY, maxZ)
}

private val gson = Gson()

private data class LookoutMeasurements(val transparentBlocks: Int)

/** The property names are the stored format, renaming one makes old rows unreadable. */
internal fun Shield.toMeasurements(): String = gson.toJson(this)

internal fun shieldFromMeasurements(measurements: String): Shield = gson.fromJson(measurements, Shield::class.java)

internal fun MarkedLookout.toMeasurements(): String = gson.toJson(LookoutMeasurements(transparentBlocks))

internal fun transparentBlocksFromMeasurements(measurements: String): Int =
    gson.fromJson(measurements, LookoutMeasurements::class.java).transparentBlocks
