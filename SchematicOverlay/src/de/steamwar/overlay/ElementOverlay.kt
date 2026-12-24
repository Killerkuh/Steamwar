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

package de.steamwar.overlay

import de.steamwar.entity.REntityServer
import de.steamwar.entity.RTextDisplay
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.entity.Display
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask

/**
 * Shows the [player] the elements of a schematic as particles, nobody else receives them.
 */
class ElementOverlay(private val plugin: Plugin, private val player: Player) {

    private var task: BukkitTask? = null
    private var labels: REntityServer? = null

    /**
     * Replaces what was shown before.
     */
    fun show(markers: Collection<Marker>) {
        clear()
        if (markers.isEmpty()) return

        task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable { draw(markers) }, 0, PERIOD_TICKS)
        if (markers.any { it.label != null }) {
            labels = REntityServer().also { server ->
                markers.forEach { showLabel(server, it) }
                server.addPlayer(player)
            }
        }
    }

    fun clear() {
        task?.cancel()
        task = null
        labels?.close()
        labels = null
    }

    private fun draw(markers: Collection<Marker>) {
        val viewer = player.location
        for ((style, points) in markers.visiblePoints(viewer.x, viewer.y, viewer.z, MAX_POINTS)) {
            val dust = Particle.DustOptions(Color.fromRGB(style.rgb), style.size)
            points.forEach { player.spawnParticle(Particle.DUST, it.x.toDouble(), it.y.toDouble(), it.z.toDouble(), 1, 0.0, 0.0, 0.0, 0.0, dust, true) }
        }
    }

    private fun showLabel(server: REntityServer, marker: Marker) {
        val label = marker.label ?: return
        val bounds = marker.bounds
        val display = RTextDisplay(server, Location(player.world, (bounds.minX + bounds.maxX) / 2.0, bounds.maxY + 0.5, (bounds.minZ + bounds.maxZ) / 2.0))
        display.setText(label)
        display.setBillboard(Display.Billboard.CENTER)
        display.setSeeThrough(true)
        display.setLineWidth(Int.MAX_VALUE)
        display.setViewRange(LABEL_RANGE)
    }

    private companion object {
        const val PERIOD_TICKS = 10L

        /** Every point is a packet */
        const val MAX_POINTS = 500

        /** In 64 blocks */
        const val LABEL_RANGE = 4f
    }
}
