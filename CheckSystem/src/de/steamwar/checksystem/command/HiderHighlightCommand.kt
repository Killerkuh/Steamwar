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

package de.steamwar.checksystem.command

import de.steamwar.checksystem.CheckSession
import de.steamwar.checksystem.CheckSystem
import de.steamwar.command.SWCommand
import de.steamwar.entity.RBlockDisplay
import de.steamwar.entity.REntity
import de.steamwar.entity.REntityServer
import de.steamwar.techhider.ObfuscationConfig
import net.minecraft.core.BlockPos
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.entity.Player
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * Highlights the blocks the tech hider hides although they have no full hitbox. Enemies recognize the hidden block by
 * its hitbox.
 */
class HiderHighlightCommand(private val session: CheckSession) : SWCommand("hiderhighlight") {

    private val entityServer = REntityServer()
    private val obfuscation = ObfuscationConfig.of(session.gameMode.Techhider)

    @Register(description = ["HIDERHIGHLIGHT_HELP"])
    fun toggle(player: Player) {
        if (player in entityServer.players) {
            entityServer.removePlayer(player)
            CheckSystem.message.send("HIDERHIGHLIGHT_OFF", player)
            return
        }

        val highlighted = rebuild()
        entityServer.addPlayer(player)
        CheckSystem.message.send("HIDERHIGHLIGHT_ON", player, highlighted)
    }

    private fun rebuild(): Int {
        entityServer.entities.forEach(REntity::die)

        val world = session.arena.world
        val level = (world as CraftWorld).handle
        val position = BlockPos.MutableBlockPos()
        var highlighted = 0
        session.arena.blue.region.forEachBlock { x, y, z ->
            val state = level.getBlockState(position.set(x, y, z))
            if (!obfuscation.hidesBlockState(state) || state.isCollisionShapeFullBlock(level, position)) return@forEachBlock

            val display = RBlockDisplay(entityServer, Location(world, x.toDouble(), y.toDouble(), z.toDouble()))
            display.setBlock(HIGHLIGHT)
            display.setTransform(TRANSFORM)
            highlighted++
        }
        return highlighted
    }

    private companion object {
        val HIGHLIGHT = Material.RED_STAINED_GLASS.createBlockData()

        // Slightly bigger than the block, otherwise the surfaces flicker
        val TRANSFORM = Transformation(Vector3f(-0.005f), Quaternionf(), Vector3f(1.01f), Quaternionf())
    }
}
