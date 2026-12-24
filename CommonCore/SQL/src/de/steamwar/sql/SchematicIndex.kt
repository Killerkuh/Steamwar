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

package de.steamwar.sql

import de.steamwar.sql.internal.useDb
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.update

/**
 * The elements found in one version of a schematic.
 */
object SchematicIndexTable : IntIdTable("SchematicIndex", "SchematicIndexId") {
    val node = reference("NodeId", SchematicNodeTable, onDelete = ReferenceOption.CASCADE)
    val version = integer("Version")
    val element = enumerationByName("Element", 16, SchematicIndex.Element::class)
    val minX = integer("MinX")
    val minY = integer("MinY")
    val minZ = integer("MinZ")
    val maxX = integer("MaxX")
    val maxY = integer("MaxY")
    val maxZ = integer("MaxZ")
    val measurements = text("Measurements")
    val origin = enumerationByName("Source", 16, SchematicIndex.Source::class)
    val fight = optReference("FightId", FightTable, onDelete = ReferenceOption.SET_NULL).index()
    val sightings = integer("Sightings")
    val fixed = bool("Fixed")

    init {
        index(false, node, version)
    }
}

class SchematicIndex(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<SchematicIndex>(SchematicIndexTable) {
        /**
         * An element is fixed once it was seen in this many fights.
         */
        const val FIXED_SIGHTINGS = 2

        /**
         * Adds an element seen in the self check, it is fixed right away.
         *
         * @param version the revision of the [NodeData], see [NodeData.getRevisions]
         * @param measurements JSON object
         * @return the id of the new entry
         */
        @JvmStatic
        fun createFromSelfCheck(node: SchematicNode, version: Int, element: Element, region: Region, measurements: String) =
            create(node, version, element, region, measurements, Source.SELF_CHECK, null)

        /**
         * Adds an element first seen in a fight.
         *
         * @param version the revision of the [NodeData], see [NodeData.getRevisions]
         * @param measurements JSON object
         * @return the id of the new entry
         */
        @JvmStatic
        fun createFromFight(node: SchematicNode, version: Int, element: Element, region: Region, measurements: String, fight: Int) =
            create(node, version, element, region, measurements, Source.FIGHT, fight)

        private fun create(node: SchematicNode, version: Int, element: Element, region: Region, measurements: String, source: Source, fight: Int?): Int =
            useDb {
                SchematicIndexTable.insertAndGetId {
                    it[this.node] = node.id
                    it[this.version] = version
                    it[this.element] = element
                    it[this.minX] = region.minX
                    it[this.minY] = region.minY
                    it[this.minZ] = region.minZ
                    it[this.maxX] = region.maxX
                    it[this.maxY] = region.maxY
                    it[this.maxZ] = region.maxZ
                    it[this.measurements] = measurements
                    it[this.origin] = source
                    it[this.fight] = fight?.let { id -> EntityID(id, FightTable) }
                    it[this.sightings] = 1
                    it[this.fixed] = source == Source.SELF_CHECK
                }.value
            }

        /**
         * Counts another fight in which the element was seen and stores what is known about it now. Call it once per fight.
         */
        @JvmStatic
        fun addSighting(id: Int, region: Region, measurements: String) {
            useDb {
                // Two statements, MySQL evaluates the assignments of one update in their order
                SchematicIndexTable.update({ SchematicIndexTable.id eq id }) {
                    it[this.sightings] = sightings + 1
                    it[this.minX] = region.minX
                    it[this.minY] = region.minY
                    it[this.minZ] = region.minZ
                    it[this.maxX] = region.maxX
                    it[this.maxY] = region.maxY
                    it[this.maxZ] = region.maxZ
                    it[this.measurements] = measurements
                }
                SchematicIndexTable.update({ (SchematicIndexTable.id eq id) and (SchematicIndexTable.sightings greaterEq FIXED_SIGHTINGS) }) {
                    it[this.fixed] = true
                }
            }
        }

        /**
         * Removes what earlier self checks of this version found, so that a repeated one replaces it.
         */
        @JvmStatic
        fun deleteFromSelfCheck(node: SchematicNode, version: Int, elements: Collection<Element>) {
            useDb {
                SchematicIndexTable.deleteWhere {
                    (SchematicIndexTable.node eq node.id) and (SchematicIndexTable.version eq version) and
                            (SchematicIndexTable.origin eq Source.SELF_CHECK) and (SchematicIndexTable.element inList elements)
                }
            }
        }

        @JvmStatic
        fun get(node: SchematicNode, version: Int) =
            useDb {
                find { (SchematicIndexTable.node eq node.id) and (SchematicIndexTable.version eq version) }.toList()
            }
    }

    val nodeId by SchematicIndexTable.node.transform({ EntityID(it, SchematicNodeTable) }, { it.value })
    val version by SchematicIndexTable.version
    val element by SchematicIndexTable.element
    private val minX by SchematicIndexTable.minX
    private val minY by SchematicIndexTable.minY
    private val minZ by SchematicIndexTable.minZ
    private val maxX by SchematicIndexTable.maxX
    private val maxY by SchematicIndexTable.maxY
    private val maxZ by SchematicIndexTable.maxZ
    val region: Region
        get() = Region(minX, minY, minZ, maxX, maxY, maxZ)
    val measurements by SchematicIndexTable.measurements
    val source by SchematicIndexTable.origin
    private val fightId by SchematicIndexTable.fight
    val fight: Int?
        get() = fightId?.value
    val sightings by SchematicIndexTable.sightings
    val fixed by SchematicIndexTable.fixed

    /**
     * Block coordinates relative to the unrotated schematic, the minimum is inclusive and the maximum exclusive.
     */
    data class Region(val minX: Int, val minY: Int, val minZ: Int, val maxX: Int, val maxY: Int, val maxZ: Int)

    enum class Element {
        CANNON,
        LIGHT,
        SHIELD,
        BRIDGE,
        LOOKOUT,
    }

    enum class Source {
        SELF_CHECK,
        FIGHT,
    }
}
