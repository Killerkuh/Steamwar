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

import de.steamwar.checksystem.CheckPhase
import de.steamwar.checksystem.CheckSession
import de.steamwar.checksystem.CheckSystem
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.block.Block
import org.bukkit.block.PistonMoveReaction
import org.bukkit.block.data.type.Dispenser
import org.bukkit.block.data.type.DriedGhast
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.*
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.SpawnerSpawnEvent
import org.bukkit.event.inventory.FurnaceSmeltEvent
import org.bukkit.event.weather.WeatherChangeEvent

/**
 * The world rules that apply in every arena, no matter if the fight is running.
 */
class ArenaProtection(private val session: CheckSession) : Listener {

    private val arena = session.arena
    private val config = session.gameMode.Arena

    private fun inSide(block: Block) = arena.sides.any { block in it.extendRegion }

    @EventHandler
    fun onBlockPlace(event: BlockPlaceEvent) {
        if (inSide(event.block)) return

        event.isCancelled = true
        CheckSystem.message.sendPrefixless("NO_BLOCK_PLACE", event.player, ChatMessageType.ACTION_BAR)
    }

    @EventHandler
    fun onBlockBreak(event: BlockBreakEvent) {
        if (event.block.y >= arena.blue.extendRegion.minY) return

        event.isCancelled = true
        CheckSystem.message.sendPrefixless("NO_BLOCK_BREAK", event.player, ChatMessageType.ACTION_BAR)
    }

    @EventHandler
    fun onPistonExtend(event: BlockPistonExtendEvent) {
        val leaves = event.blocks.any { it.pistonMoveReaction != PistonMoveReaction.BREAK && !inSide(it.getRelative(event.direction)) }
        if (leaves) reportPushedOutside(event)
    }

    @EventHandler
    fun onPistonRetract(event: BlockPistonRetractEvent) {
        if (event.blocks.any { !inSide(it) }) reportPushedOutside(event)
    }

    private fun reportPushedOutside(event: BlockPistonEvent) {
        if (event.block !in arena.region) return
        // Missiles leave their side in the fight
        if (config.AllowMissiles && session.phase == CheckPhase.FIGHT) return

        CheckSystem.message.broadcastActionbar("PISTON_PUSHED_OUTSIDE")
    }

    @EventHandler
    fun onDispense(event: BlockDispenseEvent) {
        val block = event.block
        if (block !in arena.region) return

        val front = (block.blockData as? Dispenser)?.let { block.getRelative(it.facing) }
        if (event.item.type == Material.TNT || front?.isLiquid == true) event.isCancelled = true
    }

    /** Dragon eggs teleport when they are clicked */
    @EventHandler
    fun onBlockFromTo(event: BlockFromToEvent) {
        if (event.block.type != Material.DRAGON_EGG) return

        if (arena.sides.none { event.block in it.extendRegion && event.toBlock in it.extendRegion }) event.isCancelled = true
    }

    @EventHandler
    fun onBlockForm(event: BlockFormEvent) {
        if (event.block in arena.region && event.newState.type in config.DisabledBlockForms) event.isCancelled = true
    }

    @EventHandler
    fun onBlockFade(event: BlockFadeEvent) {
        if (config.DisableSnowMelt && event.block in arena.region && event.block.type in MELTING) event.isCancelled = true
    }

    @EventHandler
    fun onBlockGrow(event: BlockGrowEvent) {
        val block = event.block
        if (block.blockData is DriedGhast || Tag.CROPS.isTagged(block.type) || Tag.SAPLINGS.isTagged(block.type)) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onFurnaceSmelt(event: FurnaceSmeltEvent) {
        if (event.block in arena.region) event.isCancelled = true
    }

    @EventHandler
    fun onSpawnerSpawn(event: SpawnerSpawnEvent) {
        if (event.location in arena.region) event.isCancelled = true
    }

    @EventHandler
    fun onWeatherChange(event: WeatherChangeEvent) {
        event.isCancelled = true
    }

    @EventHandler
    fun onDamage(event: EntityDamageEvent) {
        if (event.entity is Player && session.phase == CheckPhase.SETUP) event.isCancelled = true
    }

    private companion object {
        val MELTING = setOf(Material.SNOW, Material.SNOW_BLOCK, Material.ICE)
    }
}
