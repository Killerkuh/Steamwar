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
import org.jetbrains.exposed.v1.javatime.CurrentTimestamp
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.update
import java.sql.Timestamp

/**
 * Limits that a schematic exceeded in a fight. They outlive the schematic, so the error rate of the detection can be evaluated.
 */
object SchematicViolationTable : IntIdTable("SchematicViolation", "SchematicViolationId") {
    val node = optReference("NodeId", SchematicNodeTable, onDelete = ReferenceOption.SET_NULL)
    val version = integer("Version")
    val fight = optReference("FightId", FightTable, onDelete = ReferenceOption.SET_NULL).index()
    val replayTick = integer("ReplayTick").nullable()
    val cannon = optReference("CannonId", SchematicIndexTable, onDelete = ReferenceOption.SET_NULL).index()
    val kind = enumerationByName("Kind", 32, SchematicViolation.Kind::class)
    val measured = integer("Measured")
    val limit = integer("LimitValue")
    val createdAt = timestamp("CreatedAt").defaultExpression(CurrentTimestamp)

    init {
        index(false, node, version)
    }
}

class SchematicViolation(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<SchematicViolation>(SchematicViolationTable) {
        /**
         * @param version the revision of the [NodeData], see [NodeData.getRevisions]
         * @param fight `null` during a fight, its id only exists once it ended, see [setFight]
         * @param replayTick ticks since the start of the replay, `null` if the violation is about the number of elements
         * @param cannon the id of the cannon in the [SchematicIndex], `null` if the violation is not about a single cannon
         * @return the id of the new violation
         */
        @JvmStatic
        fun create(node: SchematicNode, version: Int, fight: Int?, replayTick: Int?, cannon: Int?, kind: Kind, measured: Int, limit: Int): Int =
            useDb {
                SchematicViolationTable.insertAndGetId {
                    it[this.node] = node.id
                    it[this.version] = version
                    it[this.fight] = fight?.let { id -> EntityID(id, FightTable) }
                    it[this.replayTick] = replayTick
                    it[this.cannon] = cannon?.let { id -> EntityID(id, SchematicIndexTable) }
                    it[this.kind] = kind
                    it[this.measured] = measured
                    it[this.limit] = limit
                }.value
            }

        /**
         * Links violations created during a fight to it.
         */
        @JvmStatic
        fun setFight(violations: Collection<Int>, fight: Int) {
            useDb {
                SchematicViolationTable.update({ SchematicViolationTable.id inList violations }) {
                    it[this.fight] = EntityID(fight, FightTable)
                }
            }
        }

        /**
         * @return the violations of this version, oldest first
         */
        @JvmStatic
        fun get(node: SchematicNode, version: Int) =
            useDb {
                find { (SchematicViolationTable.node eq node.id) and (SchematicViolationTable.version eq version) }.orderBy(SchematicViolationTable.id to SortOrder.ASC).toList()
            }
    }

    private val nodeEntityId by SchematicViolationTable.node
    val nodeId: Int?
        get() = nodeEntityId?.value
    val version by SchematicViolationTable.version
    private val fightId by SchematicViolationTable.fight
    val fight: Int?
        get() = fightId?.value
    val replayTick by SchematicViolationTable.replayTick
    private val cannonId by SchematicViolationTable.cannon
    val cannon: Int?
        get() = cannonId?.value
    val kind by SchematicViolationTable.kind
    val measured by SchematicViolationTable.measured
    val limit by SchematicViolationTable.limit
    val createdAt by SchematicViolationTable.createdAt.transform({ it.toInstant() }, { Timestamp.from(it) })

    /**
     * The violated limit of [GameModeConfig.SelfCheckConfig.LimitsConfig]. The cannon kinds are named like the
     * `CannonViolationKind` of the detection.
     */
    enum class Kind {
        TOO_MANY_CANNONS,
        TOO_MANY_AUTO_CANNONS,
        TOO_MANY_PROJECTILES,
        AUTO_CANNON_TOO_FAST,
        AUTO_CANNON_TOO_FEW_SHOTS,
        TOO_MANY_LIGHTS,
    }
}
