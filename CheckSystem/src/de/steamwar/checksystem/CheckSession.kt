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

package de.steamwar.checksystem

import de.steamwar.checksystem.arena.ArenaSide
import de.steamwar.checksystem.arena.CheckArena
import de.steamwar.checksystem.listener.FightRules
import de.steamwar.sql.GameModeConfig
import de.steamwar.sql.NodeData
import de.steamwar.sql.SchematicNode
import org.bukkit.Bukkit
import org.bukkit.Material

enum class CheckPhase {
    /** The schematic is pasted like it was submitted */
    SETUP,

    /** The schematic is in the state it has in a running fight and the rules of the fight apply */
    FIGHT,
}

/**
 * The state of the running check: the [schematic] stands on the blue side of the [arena], the red side is the target for
 * its cannons.
 *
 * @param version the revision of the schematic to check, the latest one if it is lower than 1
 */
class CheckSession(val schematic: SchematicNode, val gameMode: GameModeConfig<Material, String>, version: Int = -1) {

    /** The checked revision */
    val version = if (version < 1) NodeData.getRevisions(schematic) else version

    val arena = CheckArena(Bukkit.getWorlds().first(), gameMode)

    var phase = CheckPhase.SETUP
        private set

    /** If exploding TNT destroys blocks */
    var tntDamage = true

    /** Runs every time the schematic is in its original state again */
    var onPaste: () -> Unit = {}

    private val fightRules = FightRules(this)

    init {
        arena.blue.load(schematic, this.version)
        if (schematic.isPrepared()) {
            // The revision before the preparation shows what the preparation changed
            arena.red.load(schematic, NodeData.getRevisions(schematic) - 1)
        } else {
            randomPublicSchematic()?.let { arena.red.load(it) }
        }
    }

    private fun randomPublicSchematic(): SchematicNode? =
        gameMode.Schematic.Publics.shuffled().firstNotNullOfOrNull { SchematicNode.getSchematicNode(it) }
            ?: (listOf(gameMode.Schematic.Type) + gameMode.Schematic.SubTypes).firstNotNullOfOrNull {
                SchematicNode.getAllSchematicsOfType(0, it.toDB()).randomOrNull()
            }

    fun togglePhase() {
        when (phase) {
            CheckPhase.SETUP -> {
                phase = CheckPhase.FIGHT
                fightRules.enable()
                applyReplacements(arena.sides)
            }

            CheckPhase.FIGHT -> pasteSchematics()
        }
    }

    /**
     * Resets the whole arena and starts the fight.
     *
     * @param started runs once the blocks cause updates again
     */
    fun restartFight(started: () -> Unit) {
        resetArena()
        togglePhase()
        arena.freeze.whenThawed(started)
    }

    /**
     * Resets the whole arena including everything outside of the two sides.
     */
    fun resetArena() {
        arena.reset()
        pasteSchematics()
    }

    fun pasteSchematics() {
        if (phase == CheckPhase.FIGHT) {
            phase = CheckPhase.SETUP
            fightRules.disable()
        }

        arena.freeze.duringPaste {
            arena.blue.paste()
            pasteDisarmedTarget()
        }
        onPaste()
    }

    fun pasteTarget() {
        arena.freeze.duringPaste { pasteDisarmedTarget() }
        if (phase == CheckPhase.FIGHT) applyReplacements(listOf(arena.red))
    }

    private fun applyReplacements(sides: List<ArenaSide>) = arena.freeze.whenThawed {
        // The sides may have been pasted again for the setup in the meantime
        if (phase == CheckPhase.FIGHT) sides.forEach(ArenaSide::applyReplacements)
    }

    private fun pasteDisarmedTarget() {
        arena.red.paste()
        // The target must not blow itself up
        arena.red.replace(Material.TNT, Material.RED_WOOL)
    }
}
