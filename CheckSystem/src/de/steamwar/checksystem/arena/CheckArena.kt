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
import com.sk89q.worldedit.function.operation.ForwardExtentCopy
import com.sk89q.worldedit.function.operation.Operations
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import de.steamwar.core.CraftbukkitWrapper
import de.steamwar.sql.GameModeConfig
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.WorldCreator
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.entity.Player
import org.bukkit.util.Vector
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * The arena of the game mode: the sizes come from the [gameMode], the position from the config.yml of the [world].
 * The untouched arena is in the world folder backup.
 */
class CheckArena(val world: World, private val gameMode: GameModeConfig<Material, String>) {

    val freeze = ArenaFreeze()

    val blue: ArenaSide
    val red: ArenaSide
    val sides get() = listOf(blue, red)

    /** Both sides and the space around them */
    val region: Region

    /** Where the players may be */
    val playerRegion: Region

    /** Between both sides */
    val spawn: Location

    init {
        val config = YamlConfiguration.loadConfiguration(File(world.worldFolder, "config.yml"))
        val size = gameMode.Schematic.Size
        val border = gameMode.Arena.Schem2Border

        val blueCorner = Vector(config.getInt("BlueCorner.x"), config.getInt("BlueCorner.y"), config.getInt("BlueCorner.z"))
        val blueToRed = Vector(config.getInt("BlueToRed.x"), config.getInt("BlueToRed.y"), config.getInt("BlueToRed.z", size.z + 50))
        val redCorner = blueCorner.clone().add(blueToRed)

        val blueFacesRed = if (blueToRed.blockZ != 0) blueToRed.blockZ > 0 else blueToRed.blockX > 0
        blue = ArenaSide(this, gameMode, schematicRegion(blueCorner), gameMode.Blue.Prefix, blueToRed, true, !blueFacesRed)
        red = ArenaSide(this, gameMode, schematicRegion(redCorner), gameMode.Red.Prefix, blueToRed, false, blueFacesRed)

        region = Region(
            min(blue.region.minX, red.region.minX) - border.x,
            blue.extendRegion.minY,
            min(blue.region.minZ, red.region.minZ) - border.z,
            max(blue.region.maxX, red.region.maxX) + border.x,
            blue.extendRegion.maxY,
            max(blue.region.maxZ, red.region.maxZ) + border.z,
        )
        playerRegion = region.copy(minY = config.getInt("UnderBorder", blueCorner.blockY), maxY = world.maxHeight)
        spawn = Location(
            world,
            (blue.region.centerX + red.region.centerX) / 2,
            (blue.region.minY + red.region.minY + size.y) / 2.0,
            (blue.region.centerZ + red.region.centerZ) / 2,
        )

        world.isAutoSave = false
        region.forEachChunk { x, z -> world.setChunkForceLoaded(x, z, true) }
    }

    private fun schematicRegion(corner: Vector): Region {
        val size = gameMode.Schematic.Size
        return Region(corner.blockX, corner.blockY, corner.blockZ, corner.blockX + size.x, corner.blockY + size.y, corner.blockZ + size.z)
    }

    /**
     * Resets all blocks and removes all entities, both sides are empty afterwards.
     */
    fun reset() {
        withBackup { backup -> region.forEachChunk { x, z -> resetChunk(backup, x, z) } }

        world.entities
            .filter { it !is Player && (!gameMode.Arena.Leaveable || it.location in region) }
            .forEach { it.remove() }

        region.forEachChunk { x, z ->
            Bukkit.getOnlinePlayers().forEach { CraftbukkitWrapper.sendChunk(it, x, z) }
        }
    }

    private fun resetChunk(backup: World, x: Int, z: Int) {
        val chunk = (world as CraftWorld).handle.getChunk(x, z)
        val backupChunk = (backup as CraftWorld).handle.getChunk(x, z)

        backupChunk.sections.copyInto(chunk.sections)
        chunk.blockEntities.keys
            .filter { it !in backupChunk.blockEntities }
            .forEach { chunk.removeBlockEntity(it) }
        chunk.heightmaps.clear()
        chunk.heightmaps.putAll(backupChunk.heightmaps)
    }

    internal fun resetRegion(region: Region) = withBackup { backup ->
        val cuboid = CuboidRegion(
            BukkitWorld(backup),
            BlockVector3.at(region.minX, region.minY, region.minZ),
            BlockVector3.at(region.maxX - 1, region.maxY - 1, region.maxZ - 1),
        )
        val source = WorldEdit.getInstance().newEditSession(BukkitWorld(backup))
        val target = WorldEdit.getInstance().newEditSession(BukkitWorld(world))
        val copy = ForwardExtentCopy(source, cuboid, target, cuboid.minimumPoint)
        copy.isCopyingEntities = false
        Operations.completeBlindly(copy)
        target.flushSession()
    }

    private fun withBackup(action: (World) -> Unit) {
        val backup = checkNotNull(WorldCreator("${world.name}/backup").createWorld()) { "The arena ${world.name} has no backup" }
        action(backup)
        Bukkit.unloadWorld(backup, false)
    }
}
