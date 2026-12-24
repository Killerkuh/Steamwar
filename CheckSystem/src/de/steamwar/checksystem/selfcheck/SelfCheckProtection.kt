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
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.*
import org.bukkit.inventory.EquipmentSlot

/**
 * The owner may load cannons with TNT and use what triggers them. Everything else would change the schematic that is
 * measured, so it is forbidden.
 */
class SelfCheckProtection(private val session: CheckSession, private val selfCheck: SelfCheck) : Listener {

    @EventHandler(priority = EventPriority.LOWEST)
    fun onCommand(event: PlayerCommandPreprocessEvent) {
        if (event.message.removePrefix("/").substringBefore(' ').lowercase() in COMMANDS) return

        event.isCancelled = true
        CheckSystem.message.send("SELFCHECK_COMMAND_LOCKED", event.player)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onPlace(event: BlockPlaceEvent) {
        val replaced = event.blockReplacedState.type
        if (event.block.type != Material.TNT || event.block !in session.arena.blue.extendRegion || !(replaced.isAir || replaced == Material.WATER)) {
            event.isCancelled = true
            return
        }
        selfCheck.tntLoaded(event.block)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onBreak(event: BlockBreakEvent) {
        event.isDropItems = false
        if (!selfCheck.tntUnloaded(event.block)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onInteract(event: PlayerInteractEvent) {
        if (event.item?.type == SelfCheck.MARKER && event.action != Action.PHYSICAL) {
            event.isCancelled = true
            if (event.hand != EquipmentSlot.HAND) return
            val position = event.clickedBlock?.location ?: event.player.eyeLocation
            selfCheck.mark(position, event.action.isLeftClick)
            return
        }

        val block = event.clickedBlock ?: return
        if (isTrigger(block.type)) return
        // TNT can not be placed against a block that is denied, so only deny what would react
        if (event.action == Action.PHYSICAL || block.type.isInteractable && !placesOnly(event.player)) {
            event.setUseInteractedBlock(Event.Result.DENY)
        }
    }

    private fun isTrigger(type: Material) = type in TRIGGER_BLOCKS || TRIGGERS.any { it.isTagged(type) }

    /** Blocks do not react to a player that sneaks with an item in the hand */
    private fun placesOnly(player: Player) = player.isSneaking && !player.inventory.itemInMainHand.isEmpty

    // Trapped chests and lecterns may be opened as a trigger, but not emptied

    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onTakeBook(event: PlayerTakeLecternBookEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onDrop(event: PlayerDropItemEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onPickup(event: PlayerAttemptPickupItemEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onInteractEntity(event: PlayerInteractEntityEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onManipulateArmorStand(event: PlayerArmorStandManipulateEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onAttack(event: PrePlayerAttackEntityEvent) {
        event.isCancelled = true
    }

    private companion object {
        val COMMANDS = setOf("selfcheck", "techarea", "hiderhighlight")

        val TRIGGERS = listOf(Tag.BUTTONS, Tag.DOORS, Tag.TRAPDOORS, Tag.FENCE_GATES, Tag.PRESSURE_PLATES)
        val TRIGGER_BLOCKS = setOf(
            Material.LEVER, Material.TRIPWIRE, Material.NOTE_BLOCK, Material.BELL, Material.TRAPPED_CHEST, Material.LECTERN,
            // Does not react to TNT in the hand, so TNT can be placed next to it
            Material.TNT,
        )
    }
}
