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

import de.steamwar.checksystem.command.*
import de.steamwar.checksystem.listener.*
import de.steamwar.checksystem.selfcheck.*
import de.steamwar.command.SWCommand
import de.steamwar.core.WorldIdentifier
import de.steamwar.core.worldedit.SteamEdit
import de.steamwar.message.Message
import de.steamwar.sql.GameModeConfig
import de.steamwar.sql.SchematicNode
import org.bukkit.GameRule
import org.bukkit.Material
import org.bukkit.event.Listener
import org.bukkit.plugin.java.JavaPlugin
import java.io.File

/**
 * Runs a check server: pastes the schematic of `-DcheckSchemID` into an arena of the game mode `-Dconfig`, so that it
 * can be checked. The questions and the result of a check stay in the CheckCommand of the VelocityCore.
 *
 * With `-DselfCheckVersion` the owner checks this revision alone, see [SelfCheck].
 */
class CheckSystem : JavaPlugin() {

    companion object {
        lateinit var plugin: CheckSystem
            private set
        lateinit var message: Message
            private set
    }

    lateinit var session: CheckSession
        private set

    override fun onEnable() {
        plugin = this
        message = Message("de.steamwar.checksystem.CheckSystem", classLoader)

        val schematic = Integer.getInteger("checkSchemID")?.let { SchematicNode.getSchematicNode(it) }
        val gameMode = System.getProperty("config")?.let { GameModeConfig.getByFileName<Material>(File(it)) }
        if (schematic == null || gameMode == null) {
            logger.severe("Can not check schematic ${System.getProperty("checkSchemID")} with config ${System.getProperty("config")}")
            server.shutdown()
            return
        }

        System.getProperty("arenaMap")?.let { WorldIdentifier.setArena(it) }
        SteamEdit.init()

        val selfCheckVersion = Integer.getInteger("selfCheckVersion")
        session = CheckSession(schematic, gameMode, selfCheckVersion ?: -1)
        session.arena.world.setGameRule(GameRule.REDUCED_DEBUG_INFO, false)
        session.arena.world.setGameRule(GameRule.LOCATOR_BAR, false)

        registerListeners(
            ServerLifecycle(session.gameMode),
            ArenaProtection(session),
            ExplosionListener(session),
        )
        registerCommands(HiderHighlightCommand(session), TechAreaCommand(session))
        if (selfCheckVersion == null) enableCheck() else enableSelfCheck(selfCheckVersion)

        if (!session.gameMode.Arena.Leaveable) {
            registerListeners(ArenaBorder(session.arena))
        }
    }

    private fun enableCheck() {
        val access = CheckAccess(session)
        registerListeners(access, CopyProtection())
        registerCommands(
            GamemodeCommand(),
            ResetArenaCommand(session),
            ResetTargetCommand(session),
            StateCommand(session),
            TntCommand(session),
        )
        if (session.gameMode.SelfCheck.Enabled) {
            val overlay = CheckOverlay(session, access)
            session.onPaste = overlay::update
            registerCommands(OverlayCommand(overlay))
        }
        server.scheduler.runTask(this, Runnable { session.pasteSchematics() })
    }

    private fun enableSelfCheck(version: Int) {
        val selfCheck = SelfCheck(session, version)
        registerListeners(SelfCheckAccess(session, selfCheck), SelfCheckProtection(session, selfCheck))
        registerCommands(SelfCheckCommand(selfCheck))
    }

    private fun registerListeners(vararg listeners: Listener) = listeners.forEach { server.pluginManager.registerEvents(it, this) }

    private fun registerCommands(vararg commands: SWCommand) = commands.forEach {
        it.setMessage(message)
        it.register()
    }
}
