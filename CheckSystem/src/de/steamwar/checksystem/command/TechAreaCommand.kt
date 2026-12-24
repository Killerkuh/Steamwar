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
import de.steamwar.command.SWCommand
import de.steamwar.entity.CWireframe
import de.steamwar.entity.REntityServer
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * Shows the borders of the area the tech of the schematic has to be in.
 */
class TechAreaCommand(session: CheckSession) : SWCommand("techarea") {

    private val entityServer = REntityServer()

    init {
        val world = session.arena.world
        val region = session.arena.blue.region
        val inset = session.gameMode.Schematic.Inset
        CWireframe(entityServer)
            .setPos1And2(
                Location(world, (region.minX + inset.x).toDouble(), (region.minY + inset.bottom).toDouble(), (region.minZ + inset.z).toDouble()),
                Location(world, (region.maxX - inset.x - 1).toDouble(), (region.maxY - inset.top - 1).toDouble(), (region.maxZ - inset.z - 1).toDouble()),
            )
            .setBlock(Material.RED_CONCRETE.createBlockData())
    }

    @Register(description = ["TECHAREA_HELP"])
    fun toggle(player: Player) {
        if (player in entityServer.players) entityServer.removePlayer(player) else entityServer.addPlayer(player)
    }
}
