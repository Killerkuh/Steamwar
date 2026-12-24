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

import de.steamwar.core.SWPlayer
import de.steamwar.detection.BlockPosition
import de.steamwar.detection.Box
import de.steamwar.detection.SchematicFrame
import de.steamwar.message.Message
import de.steamwar.sql.SchematicViolation
import net.md_5.bungee.api.chat.ClickEvent
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.plugin.Plugin
import java.util.concurrent.Callable
import java.util.function.Function
import java.util.function.Supplier

/** What a player may see of the index. */
enum class OverlayAccess {
    NONE,

    /** Without the limits exceeded in fights */
    ELEMENTS,
    ALL,
}

/** @param name how the messages call the pasted schematic */
class OverlaySide(internal val name: Supplier<String>, internal val frame: SchematicFrame)

/**
 * Shows the index of the pasted schematics to everybody with the right for it, until they turn it off with `/overlay`.
 *
 * @param access asked for every player before anything is sent to them
 */
class SchematicOverlay(private val plugin: Plugin, private val access: Function<Player, OverlayAccess>) : Listener {

    private val message = Message("de.steamwar.overlay.SchematicOverlay", SchematicOverlay::class.java.classLoader)
    private val contents = LinkedHashMap<OverlaySide, OverlayContent>()
    private var closed = false

    init {
        Bukkit.getPluginManager().registerEvents(this, plugin)
    }

    /**
     * Shows what the [loader] returns, replaces what was shown for this side before.
     *
     * @param loader runs asynchronously
     */
    fun load(side: OverlaySide, loader: Callable<OverlayContent>) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            val content = loader.call()
            Bukkit.getScheduler().runTask(plugin, Runnable { loaded(side, content) })
        })
    }

    private fun loaded(side: OverlaySide, content: OverlayContent) {
        if (closed || contents[side] == content) return

        contents[side] = content
        Bukkit.getOnlinePlayers().forEach { show(it, setOf(side)) }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) = show(event.player, contents.keys)

    fun toggle(player: Player) {
        if (access.apply(player) == OverlayAccess.NONE) return

        val viewer = viewer(player)
        viewer.enabled = !viewer.enabled
        if (viewer.enabled) {
            message.send("OVERLAY_ON", player)
            show(player, contents.keys)
        } else {
            message.send("OVERLAY_OFF", player)
            viewer.overlay.clear()
        }
    }

    fun close() {
        closed = true
        HandlerList.unregisterAll(this)
        Bukkit.getOnlinePlayers().forEach { SWPlayer.of(it).removeComponent(Viewer::class.java) }
    }

    /** @param described the sides to send a summary of */
    private fun show(player: Player, described: Set<OverlaySide>) {
        val access = access.apply(player)
        if (access == OverlayAccess.NONE || contents.isEmpty()) return
        val viewer = viewer(player)
        if (!viewer.enabled) return

        viewer.overlay.show(contents.flatMap { (side, content) -> markers(player, side.frame, content, access) })
        described.forEach { describe(player, it, contents.getValue(it), access) }
    }

    private fun viewer(player: Player) =
        SWPlayer.of(player).getComponentOrDefault(Viewer::class.java) { Viewer(ElementOverlay(plugin, player)) }

    private fun describe(player: Player, side: OverlaySide, content: OverlayContent, access: OverlayAccess) {
        when (content) {
            is OverlayContent.Missing -> message.send("OVERLAY_MISSING_$content", player, side.name.get())
            is OverlayContent.Index -> {
                val elements = content.elements
                message.send(
                    "OVERLAY_INDEX", player, message.parse("OVERLAY_TOGGLE", player), ClickEvent(ClickEvent.Action.RUN_COMMAND, "/overlay"),
                    side.name.get(), content.cannons.size, elements.lights.size, elements.shields.size, count(elements.bridge), count(elements.lookout),
                )
                if (access == OverlayAccess.ALL) {
                    content.exceededLimits.forEach { message.sendPrefixless("OVERLAY_LIMIT", player, text(player, it)) }
                }
            }
        }
    }

    private fun count(region: Any?) = if (region == null) 0 else 1

    private fun text(player: Player, exceeded: ExceededLimit): String {
        // Players know the time between two shots in seconds
        val inTicks = exceeded.kind == SchematicViolation.Kind.AUTO_CANNON_TOO_FAST
        fun readable(value: Int): Number = if (inTicks) value / 20.0 else value
        return message.parse("OVERLAY_LIMIT_${exceeded.kind}", player, readable(exceeded.measured), readable(exceeded.limit))
    }

    private fun markers(player: Player, frame: SchematicFrame, content: OverlayContent, access: OverlayAccess): List<Marker> {
        if (content !is OverlayContent.Index) return emptyList()

        fun blocks(positions: Collection<BlockPosition>) = positions.map { frame.toWorld(Box.between(it, it)) }

        val markers = mutableListOf<Marker>()
        for ((id, indexed) in content.cannons) {
            val ignitionPoints = indexed.cannon.ignitionPoints
            markers += Marker(MarkerStyle.CANNON, blocks(ignitionPoints))

            val exceeded = content.exceededLimits.filter { it.cannon == id }
            if (access == OverlayAccess.ALL && exceeded.isNotEmpty()) {
                markers += Marker(MarkerStyle.VIOLATION, frame.toWorld(Box.around(ignitionPoints)).withMargin(), exceeded.joinToString("\n") { text(player, it) })
            }
        }
        val elements = content.elements
        blocks(elements.lights).mapTo(markers) { Marker(MarkerStyle.LIGHT, it) }
        elements.shields.mapTo(markers) { Marker(MarkerStyle.SHIELD, blocks(it.blocks)) }
        elements.bridge?.let { markers += Marker(MarkerStyle.BRIDGE, frame.toWorld(it)) }
        elements.lookout?.let { markers += Marker(MarkerStyle.LOOKOUT, frame.toWorld(it.region)) }
        return markers
    }

    private fun Box.withMargin() = Box(minX - 1, minY - 1, minZ - 1, maxX + 1, maxY + 1, maxZ + 1)

    private class Viewer(val overlay: ElementOverlay) : SWPlayer.Component {

        var enabled = true

        override fun onUnmount(player: SWPlayer) = overlay.clear()
    }
}
