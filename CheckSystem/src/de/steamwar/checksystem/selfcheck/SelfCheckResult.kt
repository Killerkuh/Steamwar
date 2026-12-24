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

package de.steamwar.checksystem.selfcheck

import de.steamwar.detection.*
import de.steamwar.sql.*
import de.steamwar.sql.internal.useDb
import org.bukkit.Material
import java.sql.Timestamp
import java.time.Instant

/** What was detected during a self-check. */
class Measurements(val cannons: List<CannonSighting>, val elements: SchematicElements)

/** @param message key of the message, [parameters] belong to it */
class Finding(val message: String, vararg val parameters: Any)

/**
 * Compares the measurements of a self-check with the limits and submits the schematic. Every method reads the current
 * state from the database, because the schematic and the punishments of the owner can change during the check.
 *
 * @param schematic as it was when the check started
 * @param version the revision that is pasted and measured
 */
class SelfCheckResult(private val schematic: SchematicNode, private val version: Int, private val gameMode: GameModeConfig<Material, String>) {

    private val type = gameMode.Schematic.Type

    /** Null if schematics of the game mode are playable without a check */
    private val checkType = type.checkType()?.takeIf { it.check() }
    private val checkedType = schematic.schemtype
    private val limits = gameMode.SelfCheck.Limits
    private val startTime = Timestamp.from(Instant.now())

    enum class Submission(val message: String) {
        DONE("SELFCHECK_DONE"),

        /** Deleted or locked, or it has another version or type now */
        CHANGED("SELFCHECK_CHANGED"),
        NOT_ALLOWED("SELFCHECK_NOT_ALLOWED"),
        MANUAL_ONLY("SELFCHECK_MANUAL_ONLY"),
        TOO_MANY("SELFCHECK_TOO_MANY"),
    }

    /**
     * @return why the schematic can not be checked by its owner, [Submission.DONE] if it can
     */
    fun mayStart(): Submission {
        val node = SchematicNode.byId(schematic.getId())
        return when {
            node == null || node.isLocked() || NodeData.getRevisions(node) != version -> Submission.CHANGED
            node.schemtype.check() || node.schemtype == type || checkType == null || !gameMode.SelfCheck.Enabled -> Submission.NOT_ALLOWED
            !maySubmit() -> Submission.NOT_ALLOWED
            SchemCheckEscalation.isActive(owner()) -> Submission.MANUAL_ONLY
            else -> Submission.DONE
        }
    }

    /**
     * @return what forbids the owner to approve the schematic. Cannons known from fights with this version count too.
     */
    fun findings(measurements: Measurements): List<Finding> {
        val index = CannonStorage.load(schematic, version).record(measurements.cannons, DetectionSource.SELF_CHECK)
        val findings = index.violations(CannonStorage.limits(limits), measurements.cannons).mapTo(mutableListOf(), ::finding)
        if (measurements.cannons.isEmpty()) findings += Finding("SELFCHECK_FINDING_NO_CANNON")

        val lights = measurements.elements.lights.size
        if (lights > limits.Lights) findings += Finding("SELFCHECK_FINDING_TOO_MANY_LIGHTS", lights, limits.Lights)
        if (measurements.elements.lookout?.transparentBlocks == 0) findings += Finding("SELFCHECK_FINDING_NO_VIEW")
        return findings
    }

    private fun finding(violation: CannonViolation): Finding {
        val inTicks = violation.kind == CannonViolationKind.AUTO_CANNON_TOO_FAST
        fun value(value: Int): Any = if (inTicks) value / TICKS_PER_SECOND else value
        return Finding("SELFCHECK_FINDING_${violation.kind}", value(violation.measured), value(violation.limit))
    }

    fun approve(measurements: Measurements): Submission = useDb {
        when {
            !maySubmit() -> Submission.NOT_ALLOWED
            SchemCheckEscalation.isActive(owner()) -> Submission.MANUAL_ONLY
            !submit(measurements, type, SchematicNode.ApprovalState.SELF_APPROVED) -> Submission.CHANGED
            else -> {
                CheckedSchematic.createSelfApproval(schematic, type, startTime, Timestamp.from(Instant.now()))
                Submission.DONE
            }
        }
    }

    fun requestManualCheck(measurements: Measurements): Submission = useDb {
        when {
            !maySubmit() -> Submission.NOT_ALLOWED
            countQueued() >= MAX_QUEUED -> Submission.TOO_MANY
            !submit(measurements, checkType!!, SchematicNode.ApprovalState.NONE) -> Submission.CHANGED
            else -> Submission.DONE
        }
    }

    /**
     * Stores the measurements only together with the submission, an aborted self-check leaves nothing behind.
     */
    private fun submit(measurements: Measurements, newType: SchematicType, approvalState: SchematicNode.ApprovalState): Boolean {
        if (!schematic.setSchemtypeIfUnchanged(checkedType, version, newType, approvalState)) return false

        CannonStorage.recordSelfCheck(schematic, version, measurements.cannons)
        ElementStorage.recordSelfCheck(schematic, version, measurements.elements)
        return true
    }

    private fun owner() = SteamwarUser.byId(schematic.owner)!!

    private fun maySubmit() = !gameMode.isAfterDeadline &&
        Punishment.getPunsihmentOfPlayer(schematic.owner, Punishment.PunishmentType.NoSchemSubmitting)?.isCurrent() != true

    private fun countQueued() = SchematicType.values().filter { it.check() }
        .sumOf { SchematicNode.getAllSchematicsOfType(schematic.owner, it.toDB()).size }

    private companion object {
        const val TICKS_PER_SECOND = 20.0

        // Same limit as in the SchematicSystem
        const val MAX_QUEUED = 3
    }
}
