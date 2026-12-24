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
import org.jetbrains.exposed.v1.jdbc.insertIgnoreAndGetId
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import java.sql.Timestamp

/**
 * Reports of players against one version of a schematic. They outlive the schematic, so the share of unfounded reports
 * of a reporter stays correct.
 */
object SchematicReportTable : IntIdTable("SchematicReport", "SchematicReportId") {
    val node = optReference("NodeId", SchematicNodeTable, onDelete = ReferenceOption.SET_NULL)
    val version = integer("Version")
    val reporter = reference("Reporter", SteamwarUserTable)
    val rule = varchar("Rule", 255)
    val text = text("Text").nullable()
    val fight = optReference("FightId", FightTable, onDelete = ReferenceOption.SET_NULL).index()
    val origin = enumerationByName("Source", 16, SchematicReport.Source::class)
    val points = integer("Points")
    val status = enumerationByName("Status", 16, SchematicReport.Status::class).default(SchematicReport.Status.OPEN)
    val createdAt = timestamp("CreatedAt").defaultExpression(CurrentTimestamp)

    init {
        uniqueIndex(node, version, reporter)
        index(false, reporter, status)
    }
}

class SchematicReport(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<SchematicReport>(SchematicReportTable) {
        /**
         * @param version the revision of the [NodeData], see [NodeData.getRevisions]
         * @param rule the key of the limit or the text of the confirmation that was violated
         * @param fight `null` during a fight, its id only exists once it ended, see [setFight]
         * @return the id of the new report, or `null` if [reporter] already reported this version
         */
        @JvmStatic
        fun create(node: SchematicNode, version: Int, reporter: SteamwarUser, rule: String, text: String?, source: Source, fight: Int?): Int? =
            useDb {
                SchematicReportTable.insertIgnoreAndGetId {
                    it[this.node] = node.id
                    it[this.version] = version
                    it[this.reporter] = reporter.id
                    it[this.rule] = rule.take(255)
                    it[this.text] = text
                    it[this.fight] = fight?.let { id -> EntityID(id, FightTable) }
                    it[this.origin] = source
                    it[this.points] = source.points
                }?.value
            }

        /**
         * Links reports created during a fight to it.
         */
        @JvmStatic
        fun setFight(reports: Collection<Int>, fight: Int) {
            useDb {
                SchematicReportTable.update({ SchematicReportTable.id inList reports }) {
                    it[this.fight] = EntityID(fight, FightTable)
                }
            }
        }

        /**
         * @return the reports against this version, oldest first
         */
        @JvmStatic
        fun get(node: SchematicNode, version: Int) =
            useDb {
                find { (SchematicReportTable.node eq node.id) and (SchematicReportTable.version eq version) }.orderBy(SchematicReportTable.id to SortOrder.ASC).toList()
            }

        /**
         * @return the sum of the points of all open reports against this version
         */
        @JvmStatic
        fun getOpenPoints(node: SchematicNode, version: Int): Int =
            useDb {
                val sum = SchematicReportTable.points.sum()
                SchematicReportTable.select(sum)
                    .where { (SchematicReportTable.node eq node.id) and (SchematicReportTable.version eq version) and (SchematicReportTable.status eq Status.OPEN) }
                    .single()[sum]
                    ?: 0
            }

        /**
         * @return the open reports against any version, oldest first. After [closeOutdated], those against an older
         * version belong to one that reached the threshold.
         */
        @JvmStatic
        fun getOpen(node: SchematicNode) =
            useDb {
                find { (SchematicReportTable.node eq node.id) and (SchematicReportTable.status eq Status.OPEN) }.orderBy(SchematicReportTable.id to SortOrder.ASC).toList()
            }

        /**
         * @param config the game mode of the schematic
         * @return if the open reports against this version are enough to queue it for a recheck
         */
        @JvmStatic
        fun isThresholdReached(node: SchematicNode, version: Int, config: GameModeConfig<*, *>): Boolean =
            useDb {
                // Schematics approved before the self check existed have no entry that matches the version for sure
                val manuallyApproved = node.approvalState == SchematicNode.ApprovalState.MANUAL_APPROVED && version == NodeData.getRevisions(node)
                val threshold = if (manuallyApproved || CheckedSchematic.isManuallyApproved(node, version, config.Schematic.Type)) {
                    config.SelfCheck.ReportThresholdAfterManual
                } else {
                    config.SelfCheck.ReportThreshold
                }
                getOpenPoints(node, version) >= threshold
            }

        /**
         * Closes all open reports against the schematic after a checker decided about it.
         *
         * @param unfounded the ids of the reports the checker rejected
         * @param status of all others, [Status.CONFIRMED] if the schematic was declined
         */
        @JvmStatic
        fun closeOpen(node: SchematicNode, unfounded: Collection<Int>, status: Status) {
            useDb {
                val open = (SchematicReportTable.node eq node.id) and (SchematicReportTable.status eq Status.OPEN)
                SchematicReportTable.update({ open and (SchematicReportTable.id inList unfounded) }) {
                    it[this.status] = Status.UNFOUNDED
                }
                SchematicReportTable.update({ open }) {
                    it[this.status] = status
                }
            }
        }

        /**
         * Closes the open reports against older versions, except for versions that reached the threshold. Points only
         * count for their own version, so outdated reports have no effect even before this is called.
         *
         * @param config the game mode of the schematic
         */
        @JvmStatic
        fun closeOutdated(node: SchematicNode, config: GameModeConfig<*, *>) {
            useDb {
                val current = NodeData.getRevisions(node)
                val outdated = getOpen(node).map { it.version }.distinct()
                    .filter { it < current && !isThresholdReached(node, it, config) }
                if (outdated.isEmpty()) return@useDb

                SchematicReportTable.update({ (SchematicReportTable.node eq node.id) and (SchematicReportTable.version inList outdated) and (SchematicReportTable.status eq Status.OPEN) }) {
                    it[status] = Status.CLOSED
                }
            }
        }

        /**
         * @return how many reports of [reporter] have the [status]
         */
        @JvmStatic
        fun count(reporter: SteamwarUser, status: Status) =
            useDb {
                find { (SchematicReportTable.reporter eq reporter.id) and (SchematicReportTable.status eq status) }.count()
            }
    }

    private val nodeEntityId by SchematicReportTable.node
    val nodeId: Int?
        get() = nodeEntityId?.value
    val version by SchematicReportTable.version
    val reporter by SchematicReportTable.reporter.transform({ EntityID(it, SteamwarUserTable) }, { it.value })
    val rule by SchematicReportTable.rule
    val text by SchematicReportTable.text
    private val fightId by SchematicReportTable.fight
    val fight: Int?
        get() = fightId?.value
    val source by SchematicReportTable.origin
    val points by SchematicReportTable.points
    private var reportStatus by SchematicReportTable.status
    var status: Status
        get() = reportStatus
        set(value) = useDb { reportStatus = value }
    val createdAt by SchematicReportTable.createdAt.transform({ it.toInstant() }, { Timestamp.from(it) })

    /**
     * @property points how much a report from this source counts towards the report threshold
     */
    enum class Source(val points: Int) {
        FIGHT(2),
        REPLAY(1),
    }

    enum class Status {
        OPEN,
        CONFIRMED,

        /**
         * Rejected by a checker, counts against the reporter.
         */
        UNFOUNDED,

        /**
         * Expired or closed without a decision about this report, does not count against the reporter.
         */
        CLOSED,
    }
}
