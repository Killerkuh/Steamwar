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

package de.steamwar.checksystem.command

import de.steamwar.checksystem.CheckSession
import de.steamwar.checksystem.CheckSystem
import de.steamwar.command.SWCommand
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * Loading the backup world runs queued commands. A reset in there would unload the world before the outer reset copied
 * from it. The scheduler does not run during the load.
 */
private fun runReset(reset: () -> Unit) {
    Bukkit.getScheduler().runTask(CheckSystem.plugin, Runnable { reset() })
}

class ResetArenaCommand(private val session: CheckSession) : SWCommand("resetwg") {

    @Register(description = ["RESETWG_HELP"])
    fun reset(player: Player) = runReset(session::resetArena)
}

class ResetTargetCommand(private val session: CheckSession) : SWCommand("resettb") {

    @Register(description = ["RESETTB_HELP"])
    fun reset(player: Player) = runReset(session::pasteTarget)
}

class StateCommand(private val session: CheckSession) : SWCommand("state") {

    @Register(description = ["STATE_HELP"])
    fun toggle(player: Player) = runReset {
        session.togglePhase()
        CheckSystem.message.broadcast("STATE_${session.phase.name}")
    }
}
