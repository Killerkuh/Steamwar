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

package de.steamwar.checksystem.listener

import de.steamwar.checksystem.CheckSession
import de.steamwar.checksystem.CheckSystem
import de.steamwar.sql.SteamwarUser
import de.steamwar.sql.UserPerm
import org.bukkit.GameMode
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerLoginEvent
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Only the owner of the schematic and the checkers of the game mode may see the schematic.
 */
class CheckAccess(private val session: CheckSession) : Listener {

    private fun mayJoin(user: SteamwarUser?): Boolean {
        if (user == null) return false
        return isOwner(user) || isChecker(user)
    }

    fun isOwner(user: SteamwarUser) = user.getId() == session.schematic.owner

    fun isChecker(user: SteamwarUser): Boolean {
        if (user.hasPerm(UserPerm.ADMINISTRATION)) return true

        val checkers = session.gameMode.Checkers
        return if (checkers.isEmpty()) user.hasPerm(UserPerm.CHECK) else user.getId() in checkers
    }

    @EventHandler
    fun onLogin(event: PlayerLoginEvent) {
        if (mayJoin(SteamwarUser.get(event.player.uniqueId))) return

        event.disallow(PlayerLoginEvent.Result.KICK_OTHER, CheckSystem.message.parse("CHECK_JOIN_DENIED", event.player))
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        event.joinMessage(null)

        val player = event.player
        player.isOp = true
        player.gameMode = GameMode.SPECTATOR
        player.teleport(session.arena.spawn)
        if (!session.arena.blue.loaded) CheckSystem.message.send("SCHEMATIC_UNLOADABLE", player)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        event.quitMessage(null)
    }
}
