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
import java.sql.Timestamp
import java.time.ZonedDateTime

/**
 * Escalation of [Punishment.PunishmentType.SchemCheckRequired]. While it is active, the owner may not approve their
 * schematics themselves.
 *
 * The steps are counted from the punishments themselves: every punishment given by the system user is one step.
 * Punishments given by a checker are none, and lifting the punishment starts again at the first step.
 */
object SchemCheckEscalation {
    private const val SYSTEM_USER = -1
    private const val RESET_MONTHS = 12L
    private val TYPE = Punishment.PunishmentType.SchemCheckRequired

    /**
     * @return whether every submission of [user] has to be checked by a checker. Always reads from the database.
     */
    @JvmStatic
    fun isActive(user: SteamwarUser) =
        Punishment.getPunsihmentOfPlayer(user.getId(), TYPE)?.isCurrent() ?: false

    /**
     * @return whether rejecting [node] is a rejection of its self approval. False for a new submission after a self
     * approval, submitting resets the approval state. Has to be read before the type of [node] changes.
     */
    @JvmStatic
    fun isSelfApproved(node: SchematicNode) =
        node.approvalState != SchematicNode.ApprovalState.NONE && CheckedSchematic.getLastAccepted(node)?.kind == CheckedSchematic.Kind.SELF

    /**
     * @param config the game mode of the locked [node]
     * @return whether withdrawing [node] counts like a rejection of its self approval, so the owner gets the next step
     */
    @JvmStatic
    fun isWithdrawalRejection(node: SchematicNode, config: GameModeConfig<*, *>) =
        isSelfApproved(node) && (node.approvalState == SchematicNode.ApprovalState.QUEUED_HARD ||
                SchematicReport.isThresholdReached(node, NodeData.getRevisions(node), config))

    /**
     * @param config the game mode of the submitted [node]
     * @return whether the owner can withdraw [node] and approve it themselves instead of waiting for a checker. False if
     * they already did a self check of this version, then a checker has to look at it.
     */
    @JvmStatic
    fun canReplaceManualCheck(node: SchematicNode, config: GameModeConfig<*, *>): Boolean {
        if (!config.SelfCheck.Enabled || config.isAfterDeadline) return false
        // Prepared schematics are extended, a checker has to compare both versions
        if (!node.schemtype.check() || node.isLocked() || node.isPrepared()) return false

        val owner = SteamwarUser.byId(node.owner) ?: return false
        if (isActive(owner) || Punishment.getPunsihmentOfPlayer(node.owner, Punishment.PunishmentType.NoSchemSubmitting)?.isCurrent() == true) return false
        return SchematicIndex.get(node, NodeData.getRevisions(node)).none { it.source == SchematicIndex.Source.SELF_CHECK }
    }

    /**
     * Gives [user] the next step. A running punishment is never shortened, a permanent one stays as it is.
     *
     * @return the new punishment, or null if the user is already punished permanently
     */
    @JvmStatic
    fun escalate(user: SteamwarUser, reason: String): Punishment? =
        useDb {
            val history = Punishment.getAllPunishmentsOfPlayer(user.getId()).filter { it.type == TYPE }.reversed()
            val current = history.lastOrNull()?.takeIf { it.isCurrent() }
            if (current != null && current.isPerma()) return@useDb null

            val now = ZonedDateTime.now()
            val steps = countSteps(history.map { Entry(it.punisher, it.startTime, it.endTime, it.isPerma()) }, now)
            val end = stepEnd(steps + 1, now)?.let { Timestamp.from(it.toInstant()) }
            val endTime = if (end == null) Punishment.PERMA_TIME else listOfNotNull(end, current?.endTime).max()
            user.punish(TYPE, endTime, reason, SYSTEM_USER, end == null)
            user.getPunishment(TYPE)
        }

    internal data class Entry(val punisher: Int, val start: Timestamp, val end: Timestamp, val perma: Boolean) {
        // Lifting a punishment stores one that ends immediately
        val lifted get() = !perma && !end.after(start)
    }

    /**
     * @param history oldest first
     * @return the number of steps that still count at [now]
     */
    internal fun countSteps(history: List<Entry>, now: ZonedDateTime): Int {
        val steps = history.takeLastWhile { !it.lifted }
            .filter { it.punisher == SYSTEM_USER }
            .map { it.start.toInstant().atZone(now.zone) }
        val gaps = (steps + now).zipWithNext { previous, next -> next < previous.plusMonths(RESET_MONTHS) }
        return gaps.takeLastWhile { it }.count()
    }

    /**
     * @return the end of the punishment, null if it is permanent
     */
    internal fun stepEnd(step: Int, now: ZonedDateTime): ZonedDateTime? =
        when (step) {
            1 -> now.plusMonths(1)
            2 -> now.plusMonths(3)
            else -> null
        }
}
