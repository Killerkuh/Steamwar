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

import de.steamwar.checksystem.CheckSession
import de.steamwar.checksystem.CheckSystem
import de.steamwar.sql.SteamwarUser
import org.bukkit.GameMode
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerLoginEvent
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Only the owner may join a self-check, and gets no rights that could influence the result.
 */
class SelfCheckAccess(private val session: CheckSession, private val selfCheck: SelfCheck) : Listener {

    @EventHandler
    fun onLogin(event: PlayerLoginEvent) {
        if (SteamwarUser.get(event.player.uniqueId)?.getId() == session.schematic.owner) return

        event.disallow(PlayerLoginEvent.Result.KICK_OTHER, CheckSystem.message.parse("CHECK_JOIN_DENIED", event.player))
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        event.joinMessage(null)

        val player = event.player
        // All check servers share one ops.json, the owner may be a checker who got op in another check
        player.isOp = false
        player.gameMode = GameMode.SURVIVAL
        player.isInvulnerable = true
        player.allowFlight = true
        player.isFlying = true
        player.teleport(session.arena.spawn)
        selfCheck.start(player)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        event.quitMessage(null)
    }
}
