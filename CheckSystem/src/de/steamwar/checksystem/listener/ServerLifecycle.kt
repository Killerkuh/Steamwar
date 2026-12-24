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
import de.steamwar.sql.GameModeConfig
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Stops the server if nobody joins or everybody left.
 */
class ServerLifecycle(gameMode: GameModeConfig<*, *>) : Listener {

    init {
        Bukkit.getScheduler().runTaskLater(CheckSystem.plugin, Runnable {
            if (Bukkit.getOnlinePlayers().isEmpty()) Bukkit.shutdown()
        }, gameMode.Times.NoPlayersOnlineDuration * 20L)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        if (Bukkit.getOnlinePlayers().all { it == event.player }) Bukkit.shutdown()
    }
}
