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
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Every lock of a schematic, with the reason for the checker. The proxy announces each entry once.
 */
object SchematicLockTable : IntIdTable("SchematicLock", "SchematicLockId") {
    val node = reference("NodeId", SchematicNodeTable, onDelete = ReferenceOption.CASCADE).index()
    val nodeType = varchar("NodeType", 16)
    val hard = bool("Hard")
    val cause = enumerationByName("Cause", 16, SchematicLock.Cause::class)
    val user = optReference("UserId", SteamwarUserTable)
    val reason = text("Reason").nullable()
    val fight = optReference("FightId", FightTable, onDelete = ReferenceOption.SET_NULL).index()
    val fightRunning = bool("FightRunning")
    val announced = bool("Announced").default(false).index()
    val createdAt = timestamp("CreatedAt").defaultExpression(CurrentTimestamp)
}

class SchematicLock(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<SchematicLock>(SchematicLockTable) {
        /**
         * How long the announcement of a soft lock waits for the end of the fight, because only then its replay is known.
         */
        private const val MAX_FIGHT_MINUTES = 30L

        /**
         * Only called by [SchematicNode], in the same transaction that locks the schematic.
         */
        internal fun create(node: SchematicNode, type: SchematicType, hard: Boolean, origin: Origin): Int =
            SchematicLockTable.insertAndGetId {
                it[this.node] = node.id
                it[this.nodeType] = type.toDB()
                it[this.hard] = hard
                it[this.cause] = origin.cause
                it[this.user] = origin.user?.id
                it[this.reason] = origin.reason
                it[this.fight] = origin.fight?.let { id -> EntityID(id, FightTable) }
                it[this.fightRunning] = origin.fightRunning
            }.value

        /**
         * Links locks created during a fight to it.
         */
        @JvmStatic
        fun setFight(locks: Collection<Int>, fight: Int) {
            useDb {
                SchematicLockTable.update({ SchematicLockTable.id inList locks }) {
                    it[this.fight] = EntityID(fight, FightTable)
                    it[this.fightRunning] = false
                }
            }
        }

        /**
         * @return the newest lock, for a locked schematic the one that is in effect
         */
        @JvmStatic
        fun getLatest(node: SchematicNode) =
            useDb {
                find { SchematicLockTable.node eq node.id }.orderBy(SchematicLockTable.id to SortOrder.DESC).limit(1).firstOrNull()
            }

        /**
         * @return the locks the proxy has to announce now, oldest first. Soft locks from a running fight are left out until
         * it is over.
         */
        @JvmStatic
        fun getUnannounced() =
            useDb {
                val fightOver = Instant.now().minus(MAX_FIGHT_MINUTES, ChronoUnit.MINUTES)
                find {
                    (SchematicLockTable.announced eq false) and
                            ((SchematicLockTable.hard eq true) or (SchematicLockTable.fightRunning eq false) or (SchematicLockTable.createdAt less fightOver))
                }.orderBy(SchematicLockTable.id to SortOrder.ASC).toList()
            }
    }

    val nodeId by SchematicLockTable.node.transform({ EntityID(it, SchematicNodeTable) }, { it.value })
    private val nodeType by SchematicLockTable.nodeType

    /**
     * The fight type the schematic was used as, `null` if it does not exist anymore
     */
    val type: SchematicType?
        get() = SchematicType.fromDB(nodeType)
    val hard by SchematicLockTable.hard
    val cause by SchematicLockTable.cause
    private val userId by SchematicLockTable.user

    /**
     * Who locked the schematic, only for [Cause.COMMAND]
     */
    val user: SteamwarUser?
        get() = userId?.let { SteamwarUser.byId(it.value) }
    val reason by SchematicLockTable.reason
    private val fightId by SchematicLockTable.fight
    val fight: Int?
        get() = fightId?.value
    private var wasAnnounced by SchematicLockTable.announced
    var announced: Boolean
        get() = wasAnnounced
        set(value) = useDb { wasAnnounced = value }
    val createdAt by SchematicLockTable.createdAt.transform({ it.toInstant() }, { Timestamp.from(it) })

    enum class Cause {
        /**
         * The reports reached the threshold.
         */
        REPORTS,

        /**
         * A limit was exceeded in a fight, see [SchematicViolation].
         */
        VIOLATION,

        /**
         * Locked with /lockschem.
         */
        COMMAND,
    }

    /**
     * @param user who locked the schematic, `null` if it was locked automatically
     * @param fight the fight or replay in which the schematic was locked, `null` if there is none or it is not over yet
     * @param fightRunning if [setFight] will be called once the fight is over
     */
    data class Origin(val cause: Cause, val user: SteamwarUser?, val reason: String?, val fight: Int?, val fightRunning: Boolean) {
        /**
         * An automatic lock.
         */
        constructor(cause: Cause, fight: Int?, fightRunning: Boolean) : this(cause, null, null, fight, fightRunning)
    }
}
