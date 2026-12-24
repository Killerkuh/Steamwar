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
import de.steamwar.checksystem.arena.ArenaSide
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Waterlogged
import org.bukkit.entity.EntityType
import org.bukkit.entity.TNTPrimed
import org.bukkit.entity.WindCharge
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.scheduler.BukkitTask
import java.util.*

/**
 * The rules that only apply in a running fight: explosions remove water and wind charges are limited.
 */
class FightRules(private val session: CheckSession) : Listener {

    private val arena = session.arena
    private val config = session.gameMode.Arena

    /** The side the TNT was ignited on */
    private val tntSides = mutableMapOf<UUID, ArenaSide>()
    private var windChargeTask: BukkitTask? = null

    fun enable() {
        Bukkit.getPluginManager().registerEvents(this, CheckSystem.plugin)
        if (config.WindchargeLimit >= 0 || !config.WindchargesCanCrossMiddle || !config.WindchargesCanLeaveRegion) {
            windChargeTask = Bukkit.getScheduler().runTaskTimer(CheckSystem.plugin, Runnable { limitWindCharges() }, 1, 1)
        }
    }

    fun disable() {
        HandlerList.unregisterAll(this)
        windChargeTask?.cancel()
        windChargeTask = null
        tntSides.clear()
    }

    private fun sideOf(location: Location) = arena.sides.firstOrNull { location in it.extendRegion }

    @EventHandler
    fun onSpawn(event: EntitySpawnEvent) {
        if (event.entity is TNTPrimed) sideOf(event.location)?.let { tntSides[event.entity.uniqueId] = it }
    }

    @EventHandler(ignoreCancelled = true)
    fun onExplode(event: EntityExplodeEvent) {
        val tntSide = tntSides.remove(event.entity.uniqueId)

        if (event.entityType == EntityType.WIND_CHARGE) {
            if (!config.WindchargesInteractWithBlocks) event.blockList().clear()
            if (!config.WindchargesDestroyWater) return
        }
        if (event.entity is TNTPrimed && !session.tntDamage) return

        event.yield = 0f
        if (config.WaterDamage && tntSide != null && event.location !in tntSide.extendRegion) {
            val center = event.location.block
            for (y in -1..1) for (z in -1..1) for (x in -1..1) drain(center.getRelative(x, y, z))
        }
        event.blockList().forEach { block -> NEIGHBOURS.forEach { drain(block.getRelative(it)) } }
    }

    /**
     * Removes the liquid of the block and everything that flowed on from it.
     */
    private fun drain(start: Block) {
        val pending = ArrayDeque(listOf(start))
        while (pending.isNotEmpty()) {
            val block = pending.removeFirst()
            if (sideOf(block.location) == null || !removeLiquid(block)) continue
            // The water a ship swims in flows back anyway
            if (block.y >= arena.blue.region.minY + config.WaterDepth) NEIGHBOURS.mapTo(pending, block::getRelative)
        }
    }

    private fun removeLiquid(block: Block): Boolean {
        val liquid = block.type in LIQUIDS || (block.blockData as? Waterlogged)?.isWaterlogged == true
        if (liquid) block.type = Material.AIR
        return liquid
    }

    private fun limitWindCharges() {
        val middle = arena.spawn.blockZ
        val counts = mutableMapOf<ArenaSide, Int>()

        arena.world.getEntitiesByClass(WindCharge::class.java).forEach { windCharge ->
            val location = windCharge.location
            val next = location.clone().add(windCharge.velocity)
            val side = sideOf(location)

            val crossesMiddle = middle in minOf(location.blockZ, next.blockZ)..maxOf(location.blockZ, next.blockZ)
            val leavesSide = side == null || next !in side.extendRegion
            val overLimit = side != null && config.WindchargeLimit >= 0 && counts.merge(side, 1, Int::plus)!! > config.WindchargeLimit

            if (crossesMiddle && !config.WindchargesCanCrossMiddle || leavesSide && !config.WindchargesCanLeaveRegion || overLimit) {
                windCharge.remove()
            }
        }
    }

    private companion object {
        val LIQUIDS = setOf(Material.WATER, Material.LAVA, Material.BUBBLE_COLUMN)
        val NEIGHBOURS = listOf(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)
    }
}
