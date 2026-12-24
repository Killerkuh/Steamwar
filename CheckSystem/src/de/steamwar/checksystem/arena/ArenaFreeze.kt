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
import org.bukkit.scheduler.BukkitTask

/**
 * Stops redstone and block updates while blocks are placed, otherwise half pasted cannons fire or fall apart.
 */
class ArenaFreeze : Listener {

    private var thaw: BukkitTask? = null
    private val afterThaw = mutableListOf<() -> Unit>()

    /**
     * Stays frozen for some more ticks after a paste, its updates are spread over them.
     */
    fun duringPaste(paste: () -> Unit) {
        if (thaw == null) start() else thaw?.cancel()
        try {
            paste()
        } finally {
            thaw = Bukkit.getScheduler().runTaskLater(CheckSystem.plugin, Runnable { thaw() }, THAW_TICKS)
        }
    }

    /**
     * Freezes only the [action], blocks placed directly afterwards cause updates again.
     */
    fun during(action: () -> Unit) {
        if (thaw != null) return action()

        start()
        try {
            action()
        } finally {
            stop()
        }
    }

    /**
     * Runs the [action] as soon as blocks cause updates.
     */
    fun whenThawed(action: () -> Unit) {
        if (thaw == null) action() else afterThaw += action
    }

    private fun thaw() {
        thaw = null
        stop()
        val actions = afterThaw.toList()
        afterThaw.clear()
        actions.forEach { it() }
    }

    private fun start() = Bukkit.getPluginManager().registerEvents(this, CheckSystem.plugin)

    private fun stop() = HandlerList.unregisterAll(this)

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

    private companion object {
        const val THAW_TICKS = 3L
    }
}
