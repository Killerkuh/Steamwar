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

import de.steamwar.checksystem.CheckSystem
import de.steamwar.checksystem.arena.CheckArena
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerTeleportEvent

/**
 * Keeps the players in the arena.
 */
class ArenaBorder(private val arena: CheckArena) : Listener {

    @EventHandler(ignoreCancelled = true)
    fun onMove(event: PlayerMoveEvent) = stay(event)

    @EventHandler(ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) = stay(event)

    private fun stay(event: PlayerMoveEvent) {
        if (event.to in arena.playerRegion) return

        if (event.from in arena.playerRegion) event.isCancelled = true else event.setTo(arena.spawn)
        CheckSystem.message.sendPrefixless("NO_ARENA_LEAVING", event.player, ChatMessageType.ACTION_BAR)
    }
}
