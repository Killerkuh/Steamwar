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

import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.bukkit.BukkitWorld
import com.sk89q.worldedit.extent.clipboard.Clipboard
import com.sk89q.worldedit.function.operation.Operations
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.math.Vector3
import com.sk89q.worldedit.math.transform.AffineTransform
import com.sk89q.worldedit.session.ClipboardHolder
import com.sk89q.worldedit.world.block.BlockTypes
import de.steamwar.checksystem.CheckSystem
import de.steamwar.detection.BlockPosition
import de.steamwar.detection.Box
import de.steamwar.detection.Direction
import de.steamwar.detection.SchematicFrame
import de.steamwar.sql.GameModeConfig
import de.steamwar.sql.NoClipboardException
import de.steamwar.sql.SchematicData
import de.steamwar.sql.SchematicNode
import org.bukkit.ChatColor
import org.bukkit.DyeColor
import org.bukkit.Material
import org.bukkit.util.Vector
import java.io.IOException
import java.util.logging.Level

/**
 * One side of the arena with its schematic, the side is reset with every [paste].
 *
 * @param rotated if the schematic is turned by 180 degrees, so that both schematics face each other
 */
class ArenaSide(
    private val arena: CheckArena,
    private val gameMode: GameModeConfig<Material, String>,
    val region: Region,
    private val colorPrefix: String,
    private val blueToRed: Vector,
    isBlue: Boolean,
    rotated: Boolean,
) {

    /** The schematic with the space its moving parts may use */
    val extendRegion = region.expand(gameMode.Arena.BorderFromSchematic)

    val rotated = rotated && gameMode.Schematic.Rotate

    private val toEnemy = toEnemy(blueToRed, isBlue)

    private var clipboard: Clipboard? = null
    val loaded get() = clipboard != null

    /** Where exactly the schematic is pasted, null if it could not be loaded */
    val frame get() = clipboard?.let { SchematicFrame(pastedBox(it), rotated, toEnemy) }

    /**
     * @param revision the latest one if it is lower than 1
     */
    fun load(schematic: SchematicNode, revision: Int = -1) {
        clipboard = try {
            SchematicData(schematic, revision).load()
        } catch (e: IOException) {
            logUnloadable(schematic, e)
            null
        } catch (e: NoClipboardException) {
            logUnloadable(schematic, e)
            null
        }
        if (schematic.replaceColor()) clipboard?.let(::replaceTeamColor)
    }

    private fun logUnloadable(schematic: SchematicNode, e: Exception) =
        CheckSystem.plugin.logger.log(Level.SEVERE, e) { "Could not load schematic ${schematic.getId()}" }

    private fun replaceTeamColor(clipboard: Clipboard) {
        val color = TEAM_COLORS.getValue(ChatColor.getByChar(ChatColor.getLastColors(colorPrefix).last())!!)
        val replacements = COLORED_BLOCKS.associate { block ->
            BlockTypes.get("pink_$block")!!.defaultState.toBaseBlock() to BlockTypes.get("${color.name.lowercase()}_$block")!!.defaultState.toBaseBlock()
        }
        clipboard.region.forEach { position ->
            replacements[clipboard.getFullBlock(position)]?.let { clipboard.setBlock(position, it) }
        }
    }

    internal fun paste() {
        arena.resetRegion(extendRegion)

        val clipboard = clipboard ?: return
        val editSession = WorldEdit.getInstance().newEditSession(BukkitWorld(arena.world))
        val holder = ClipboardHolder(clipboard)
        holder.transform = transform
        Operations.completeBlindly(holder.createPaste(editSession).to(pasteOrigin(clipboard)).build())
        editSession.flushSession()
    }

    private val transform get() = AffineTransform().rotateY(if (rotated) 180.0 else 0.0)

    private fun pasteOrigin(clipboard: Clipboard): BlockVector3 {
        val offset = pasteOffset(clipboard)
            .add(clipboard.origin.toVector3())
            .subtract(clipboard.minimumPoint.toVector3())
        return Vector3.at(region.centerX, region.minY.toDouble(), region.centerZ).add(transform.apply(offset)).toBlockPoint()
    }

    private fun pastedBox(clipboard: Clipboard): Box {
        fun pasted(corner: BlockVector3): BlockPosition {
            val position = pasteOrigin(clipboard).add(transform.apply(corner.subtract(clipboard.origin).toVector3()).toBlockPoint())
            return BlockPosition(position.x(), position.y(), position.z())
        }
        return Box.between(pasted(clipboard.minimumPoint), pasted(clipboard.maximumPoint))
    }

    private fun pasteOffset(clipboard: Clipboard): Vector3 {
        val size = clipboard.dimensions
        val aligned = gameMode.Schematic.PasteAligned
        val waterDepth = gameMode.Arena.WaterDepth
        // The rotation turns around the corner of a block
        val rotation = if (rotated) 1 else 0
        return Vector3.at(
            rotation + if (aligned && blueToRed.blockX != 0) region.sizeX / 2.0 - size.x() else -size.x() / 2.0,
            if (waterDepth != 0) (waterDepth - waterDepth(clipboard)).toDouble() else 0.0,
            rotation + if (aligned && blueToRed.blockZ != 0) region.sizeZ / 2.0 - size.z() else -size.z() / 2.0,
        )
    }

    /** The schematics of these game modes are saved with the water around them */
    private fun waterDepth(clipboard: Clipboard): Int {
        val corner = clipboard.minimumPoint.add(0, 0, 1)
        return (0 until clipboard.dimensions.y()).takeWhile { !clipboard.getBlock(corner.add(0, it, 0)).blockType.material.isAir }.count()
    }

    /**
     * Replaces the blocks the game mode replaces at the start of a fight.
     */
    fun applyReplacements() {
        if (gameMode.Schematic.ReplacementsWithoutBlockUpdates.isNotEmpty()) {
            arena.freeze.during { gameMode.Schematic.ReplacementsWithoutBlockUpdates.forEach(::replace) }
        }
        gameMode.Schematic.ReplacementsWithBlockUpdates.forEach(::replace)
    }

    fun replace(target: Material, replacement: Material) = region.forEachBlock { x, y, z ->
        val block = arena.world.getBlockAt(x, y, z)
        if (block.type == target) block.type = replacement
    }

    private companion object {
        fun toEnemy(blueToRed: Vector, isBlue: Boolean): Direction {
            val toRed = when {
                blueToRed.blockZ > 0 -> Direction.SOUTH
                blueToRed.blockZ < 0 -> Direction.NORTH
                blueToRed.blockX > 0 -> Direction.EAST
                else -> Direction.WEST
            }
            return if (isBlue) toRed else toRed.opposite()
        }

        val COLORED_BLOCKS = listOf("wool", "terracotta", "stained_glass", "stained_glass_pane", "concrete", "concrete_powder", "carpet")

        val TEAM_COLORS = mapOf(
            ChatColor.WHITE to DyeColor.WHITE,
            ChatColor.GOLD to DyeColor.ORANGE,
            ChatColor.LIGHT_PURPLE to DyeColor.MAGENTA,
            ChatColor.BLUE to DyeColor.LIGHT_BLUE,
            ChatColor.YELLOW to DyeColor.YELLOW,
            ChatColor.GREEN to DyeColor.LIME,
            ChatColor.RED to DyeColor.RED,
            ChatColor.DARK_GRAY to DyeColor.GRAY,
            ChatColor.DARK_AQUA to DyeColor.CYAN,
            ChatColor.DARK_PURPLE to DyeColor.PURPLE,
            ChatColor.DARK_BLUE to DyeColor.BLUE,
            ChatColor.AQUA to DyeColor.CYAN,
            ChatColor.DARK_GREEN to DyeColor.GREEN,
            ChatColor.DARK_RED to DyeColor.RED,
            ChatColor.BLACK to DyeColor.BLACK,
            ChatColor.GRAY to DyeColor.LIGHT_GRAY,
        )
    }
}
