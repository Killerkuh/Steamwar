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

import de.steamwar.command.SWCommand
import org.bukkit.entity.Player

class SelfCheckCommand(private val selfCheck: SelfCheck) : SWCommand("selfcheck") {

    @Register(description = ["SELFCHECK_HELP"])
    fun show(player: Player) = selfCheck.ask()

    /**
     * @param question the question the player answers, so that a second click does not answer the next one
     */
    @Register(value = ["next"], noTabComplete = true)
    fun next(player: Player, question: Int) = selfCheck.next(question)

    @Register(value = ["reset"], description = ["SELFCHECK_HELP_RESET"])
    fun reset(player: Player) = selfCheck.reset()

    @Register(value = ["manual"], noTabComplete = true)
    fun requestManualCheck(player: Player) = selfCheck.requestManualCheck()

    @Register(value = ["abort"], description = ["SELFCHECK_HELP_ABORT"])
    fun abort(player: Player) = selfCheck.abort()
}
