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

import de.steamwar.checksystem.CheckSystem
import de.steamwar.detection.Box
import de.steamwar.sql.SchematicIndex.Element
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.entity.Player
import org.bukkit.scheduler.BukkitTask

/**
 * Shows the [player] the elements of a schematic as particles, nobody else sees them.
 */
class ElementOverlay(private val player: Player) {

    private var task: BukkitTask? = null

    /**
     * Replaces what was shown before.
     *
     * @param elements world coordinates
     */
    fun show(elements: Map<Element, Collection<Box>>) {
        task?.cancel()
        val points = elements.map { (element, boxes) ->
            Particle.DustOptions(COLORS.getValue(element), 1f) to boxes.flatMap(::outline)
        }
        task = Bukkit.getScheduler().runTaskTimer(CheckSystem.plugin, Runnable {
            for ((color, locations) in points) {
                locations.forEach { player.spawnParticle(Particle.DUST, it, 1, 0.0, 0.0, 0.0, 0.0, color, true) }
            }
        }, 0, PERIOD_TICKS)
    }

    private fun outline(box: Box): List<Location> {
        val points = mutableListOf<Location>()
        for (x in box.minX..box.maxX) {
            for (y in box.minY..box.maxY) {
                for (z in box.minZ..box.maxZ) {
                    val borders = listOf(x == box.minX || x == box.maxX, y == box.minY || y == box.maxY, z == box.minZ || z == box.maxZ)
                    if (borders.count { it } >= 2) points += Location(player.world, x.toDouble(), y.toDouble(), z.toDouble())
                }
            }
        }
        return points
    }

    private companion object {
        const val PERIOD_TICKS = 10L

        val COLORS = mapOf(
            Element.CANNON to Color.RED,
            Element.LIGHT to Color.YELLOW,
            Element.SHIELD to Color.AQUA,
            Element.BRIDGE to Color.LIME,
            Element.LOOKOUT to Color.WHITE,
        )
    }
}
