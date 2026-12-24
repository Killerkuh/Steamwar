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

package de.steamwar.checksystem.arena

import de.steamwar.checksystem.CheckSystem
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.*
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.player.PlayerInteractEvent

/**
 * Stops redstone and block updates while blocks are placed, otherwise half pasted cannons fire or fall apart.
 */
class ArenaFreeze private constructor() : Listener {

    companion object {
        // The updates of the placed blocks are spread over the next ticks
        private const val THAW_TICKS = 3L

        fun during(action: () -> Unit) {
            val freeze = ArenaFreeze()
            Bukkit.getPluginManager().registerEvents(freeze, CheckSystem.plugin)
            try {
                action()
            } finally {
                Bukkit.getScheduler().runTaskLater(CheckSystem.plugin, Runnable { HandlerList.unregisterAll(freeze) }, THAW_TICKS)
            }
        }
    }

    @EventHandler
    fun onPhysics(event: BlockPhysicsEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onPistonExtend(event: BlockPistonExtendEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onPistonRetract(event: BlockPistonRetractEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onGrow(event: BlockGrowEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onRedstone(event: BlockRedstoneEvent) {
        event.newCurrent = event.oldCurrent
    }

    @EventHandler
    fun onDispense(event: BlockDispenseEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onInventoryMove(event: InventoryMoveItemEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onExplode(event: BlockExplodeEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onItemSpawn(event: ItemSpawnEvent) {
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.LOW)
    fun onInteract(event: PlayerInteractEvent) {
        event.isCancelled = true
    }
}
