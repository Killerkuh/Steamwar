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

import de.steamwar.checksystem.arena.ArenaSide
import de.steamwar.detection.*
import net.minecraft.core.BlockPos
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.PistonMoveReaction
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.entity.FallingBlock
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntitySpawnEvent

fun Block.toBlockPosition() = BlockPosition(x, y, z)

/**
 * Passes what happens in the [world] to the detection of the cannons, searchlights and shields of one [side].
 */
class SchematicObserver(private val world: World, private val side: ArenaSide, private val frame: SchematicFrame) : Listener {

    private val ownRegion = side.extendRegion.toBox()
    private val dimensions = side.region.toBox()
    private val blocks = WorldBlocks(world)

    private val searchlightDetector = SearchlightDetector(frame, ownRegion, dimensions, blocks)

    // One for every time the schematic was pasted
    private val cannonDetectors = mutableListOf<CannonDetector>()
    private val shieldDetectors = mutableListOf<ShieldDetector>()

    init {
        schematicPasted()
    }

    /** The [cannons] do not contain TNT that did not explode yet */
    val tntFlying get() = world.getEntitiesByClass(TNTPrimed::class.java).isNotEmpty()

    fun cannons() = cannonDetectors.flatMap { it.sightings() }

    fun shields(cannons: List<CannonSighting>) = shieldDetectors.flatMap { detector -> detector.shields(cannons.map { it.cannon }) }.distinct()

    /** World positions of all light sources the enemy can see */
    fun visibleLights() = searchlightDetector.snapshot()

    /** @param off the [visibleLights] while the searchlights were off */
    fun searchlights(off: Set<BlockPosition>) = searchlightDetector.detect(off)

    fun lookout(region: Box) = MarkedLookout(frame.toRelative(region), Lookout.transparentBlocks(region, dimensions, frame.toEnemy, blocks))

    /**
     * Call when the schematic is pasted again: automatic cannons are loaded and moved blocks are back at their place.
     */
    fun schematicPasted() {
        cannonDetectors += CannonDetector(frame, ownRegion, CannonDetector.projectileZone(ownRegion, frame.toEnemy))
        shieldDetectors += ShieldDetector(frame, dimensions, ownRegion)
    }

    /**
     * Only loading counts as input of the player. Triggering a loaded cannon again and again is what makes it automatic.
     */
    fun tntLoaded(block: Block) = cannonDetectors.last().playerInput(block.toBlockPosition(), Bukkit.getCurrentTick().toLong())

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSpawn(event: EntitySpawnEvent) {
        val tnt = event.entity as? TNTPrimed ?: return
        val ignitedByExplosion = tnt.fuseTicks < TNT_FUSE
        cannonDetectors.last().tntSpawned(tnt.entityId, event.location.block.toBlockPosition(), Bukkit.getCurrentTick().toLong(), ignitedByExplosion)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onExplode(event: EntityExplodeEvent) {
        if (event.entity is TNTPrimed) cannonDetectors.last().tntExploded(event.entity.entityId, event.location.block.toBlockPosition())
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPistonExtend(event: BlockPistonExtendEvent) = blocksPushed(event.blocks, event.direction)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPistonRetract(event: BlockPistonRetractEvent) = blocksPushed(event.blocks, event.direction)

    private fun blocksPushed(blocks: List<Block>, direction: BlockFace) = blocksMoved(
        blocks.filter { it.pistonMoveReaction != PistonMoveReaction.BREAK }
            .map { BlockMove(it.toBlockPosition(), it.getRelative(direction).toBlockPosition()) }
    )

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onFallingBlockLands(event: EntityChangeBlockEvent) {
        val fallingBlock = event.entity as? FallingBlock ?: return
        // The same event is called when the block starts to fall
        if (event.to.isAir) return

        val origin = fallingBlock.origin ?: return
        blocksMoved(listOf(BlockMove(origin.block.toBlockPosition(), event.block.toBlockPosition())))
    }

    private fun blocksMoved(moves: List<BlockMove>) = shieldDetectors.last().blocksMoved(moves)

    private class WorldBlocks(world: World) : BlockView {

        private val level = (world as CraftWorld).handle

        private fun state(position: BlockPosition) = level.getBlockState(BlockPos(position.x, position.y, position.z))

        override fun isLightSource(position: BlockPosition) = state(position).lightEmission >= MIN_LIGHT

        override fun isTransparent(position: BlockPosition) = !state(position).canOcclude()
    }

    private companion object {
        const val TNT_FUSE = 80

        // Redstone torches have 7, they switch with the redstone of the searchlights
        const val MIN_LIGHT = 8
    }
}
