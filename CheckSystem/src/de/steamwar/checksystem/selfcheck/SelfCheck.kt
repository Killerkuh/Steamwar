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

import de.steamwar.checksystem.CheckSession
import de.steamwar.checksystem.CheckSystem
import de.steamwar.detection.*
import de.steamwar.overlay.ElementOverlay
import de.steamwar.overlay.Marker
import de.steamwar.overlay.MarkerStyle
import net.md_5.bungee.api.ChatMessageType
import net.md_5.bungee.api.chat.ClickEvent
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * Leads the owner through the proof that the schematic follows the rules. Every step has to be answered in order. The
 * schematic is only submitted at the end, leaving the server before changes nothing.
 *
 * It can not be proven that the owner fired every cannon or turned on every searchlight. So the owner sees what was
 * detected and has to confirm that it is everything.
 */
class SelfCheck(private val session: CheckSession, version: Int) {

    private enum class Step {
        CANNONS,
        CANNONS_CONFIRM,
        LIGHTS_OFF,
        LIGHTS_ON,
        LIGHTS_CONFIRM,
        BRIDGE,
        LOOKOUT,
        RULES,
        BLOCKED,
        CLOSED,
    }

    private val result = SelfCheckResult(session.schematic, version, session.gameMode)
    private val rules = session.gameMode.SelfCheck.Confirmations

    private lateinit var player: Player
    private lateinit var frame: SchematicFrame
    private lateinit var observer: SchematicObserver
    private lateinit var overlay: ElementOverlay

    private var step = Step.CANNONS

    /** Number of the question the player has to answer next */
    private var question = 0

    /** False while the arena is being reset */
    private var ready = false

    private val loadedTnt = mutableSetOf<Block>()
    private var cannons = emptyList<CannonSighting>()
    private var lightsWhileOff = emptySet<BlockPosition>()
    private var lights = emptySet<BlockPosition>()
    private var corners = arrayOfNulls<BlockPosition>(2)
    private var bridge: Box? = null
    private var lookout: MarkedLookout? = null
    private lateinit var measurements: Measurements
    private var confirmedRules = 0

    /**
     * Call when the owner joined.
     */
    fun start(player: Player) {
        this.player = player
        // Intact cannons can be fired several times
        session.tntDamage = false

        val mayStart = result.mayStart()
        if (mayStart != SelfCheckResult.Submission.DONE) {
            close(mayStart.message)
            return
        }
        val frame = session.arena.blue.frame
        if (frame == null) {
            close("SCHEMATIC_UNLOADABLE")
            return
        }

        this.frame = frame
        overlay = ElementOverlay(CheckSystem.plugin, player)
        observer = SchematicObserver(session.arena.world, session.arena.blue, frame)
        Bukkit.getPluginManager().registerEvents(observer, CheckSystem.plugin)
        send("SELFCHECK_INTRO", session.schematic.name)
        pasteAndAsk()
    }

    /**
     * Pastes the schematic like it was submitted, so that no step depends on what happened in the one before.
     */
    private fun pasteAndAsk() {
        ready = false
        // Resetting inside of a command is not possible, see runReset
        Bukkit.getScheduler().runTask(CheckSystem.plugin, Runnable {
            session.restartFight {
                loadedTnt.clear()
                observer.schematicPasted()
                giveItems()
                ready = true
                ask()
            }
        })
    }

    private fun giveItems() {
        player.inventory.clear()
        val item = if (step == Step.BRIDGE || step == Step.LOOKOUT) ItemStack(MARKER) else ItemStack(Material.TNT, Material.TNT.maxStackSize)
        player.inventory.setItem(0, item)
    }

    /**
     * Sends what the player has to do now.
     */
    fun ask() {
        if (!isReady()) return

        when (step) {
            Step.CANNONS, Step.LIGHTS_OFF, Step.BRIDGE, Step.LOOKOUT -> {
                send("SELFCHECK_$step")
                sendNext("SELFCHECK_NEXT")
            }

            Step.LIGHTS_ON -> {
                val stillVisible = ownLightsWhileOff().size
                if (stillVisible > 0) send("SELFCHECK_LIGHTS_WHILE_OFF", stillVisible)
                send("SELFCHECK_LIGHTS_ON")
                sendNext("SELFCHECK_NEXT")
            }

            Step.CANNONS_CONFIRM -> {
                sendCannons()
                sendNext("SELFCHECK_CANNONS_ALL")
            }

            Step.LIGHTS_CONFIRM -> {
                send("SELFCHECK_LIGHTS_CONFIRM", lights.size)
                sendNext("SELFCHECK_LIGHTS_ALL")
            }

            Step.RULES -> {
                send("SELFCHECK_RULE", confirmedRules + 1, rules.size, rules[confirmedRules])
                sendNext("SELFCHECK_RULE_CONFIRM")
            }

            Step.BLOCKED -> {
                send("SELFCHECK_BLOCKED")
                sendButton("SELFCHECK_MANUAL", "manual")
            }

            Step.CLOSED -> return
        }
        sendButton("SELFCHECK_ABORT", "abort")
    }

    private fun sendCannons() {
        // The same cannon can be seen once per paste
        val detected = CannonIndex.EMPTY.record(cannons, DetectionSource.SELF_CHECK).cannons.map { it.cannon }
        send("SELFCHECK_CANNONS_CONFIRM", detected.size)
        for ((index, cannon) in detected.withIndex()) {
            val minShotTicks = cannon.minShotTicks
            if (minShotTicks == null) {
                send("SELFCHECK_CANNON_MANUAL", index + 1, cannon.projectiles, cannon.shots)
            } else {
                send("SELFCHECK_CANNON_AUTOMATIC", index + 1, cannon.projectiles, cannon.longestBurst, minShotTicks / 20.0)
            }
        }
    }

    /**
     * @param answered the question the player answers
     */
    fun next(answered: Int) {
        if (!isReady() || answered != question) return
        question++

        when (step) {
            Step.CANNONS -> showCannons()
            Step.CANNONS_CONFIRM -> {
                // The player may have fired again since the cannons were shown
                if (observer.tntFlying || observer.cannons() != cannons) {
                    showCannons()
                } else {
                    step = Step.LIGHTS_OFF
                    pasteAndAsk()
                }
            }

            Step.LIGHTS_OFF -> {
                lightsWhileOff = observer.visibleLights()
                show(MarkerStyle.LIGHT to ownLightsWhileOff().map { Box.between(it, it) })
                proceed(Step.LIGHTS_ON)
            }

            Step.LIGHTS_ON -> {
                lights = observer.searchlights(lightsWhileOff)
                show(MarkerStyle.LIGHT to lightBoxes())
                proceed(Step.LIGHTS_CONFIRM)
            }

            Step.LIGHTS_CONFIRM -> {
                overlay.clear()
                proceed(Step.BRIDGE)
            }

            Step.BRIDGE -> {
                bridge = markedRegion()?.let(frame::toRelative) ?: return ask()
                corners = arrayOfNulls(2)
                overlay.clear()
                proceed(Step.LOOKOUT)
            }

            Step.LOOKOUT -> {
                lookout = markedRegion()?.let(observer::lookout) ?: return ask()
                evaluate()
            }

            Step.RULES -> {
                confirmedRules++
                confirmRules()
            }

            Step.BLOCKED, Step.CLOSED -> return
        }
    }

    private fun proceed(next: Step) {
        step = next
        giveItems()
        ask()
    }

    private fun showCannons() {
        if (observer.tntFlying) {
            send("SELFCHECK_TNT_FLYING")
            ask()
            return
        }
        cannons = observer.cannons()
        show(MarkerStyle.CANNON to cannonBoxes())
        proceed(Step.CANNONS_CONFIRM)
    }

    /**
     * Sets one corner of the region the player has to mark.
     */
    fun mark(location: Location, first: Boolean) {
        if (!isReady() || step != Step.BRIDGE && step != Step.LOOKOUT) return
        if (location !in session.arena.blue.region) {
            send("SELFCHECK_MARK_OUTSIDE")
            return
        }

        corners[if (first) 0 else 1] = location.block.toBlockPosition()
        val region = markedRegion()
        if (region == null) {
            send("SELFCHECK_MARKED_CORNER")
            return
        }
        show(markedStyle() to listOf(region))
        send("SELFCHECK_MARKED", region.maxX - region.minX, region.maxY - region.minY, region.maxZ - region.minZ)
    }

    private fun markedStyle() = if (step == Step.BRIDGE) MarkerStyle.BRIDGE else MarkerStyle.LOOKOUT

    private fun markedRegion(): Box? {
        val (first, second) = corners
        return if (first == null || second == null) null else Box.between(first, second)
    }

    private fun evaluate() {
        val elements = SchematicElements(lights, observer.shields(cannons), bridge, lookout)
        measurements = Measurements(cannons, elements)
        val findings = result.findings(measurements)
        show(
            MarkerStyle.CANNON to cannonBoxes(),
            MarkerStyle.LIGHT to lightBoxes(),
            MarkerStyle.SHIELD to elements.shields.flatMap { shield -> shield.blocks.map { frame.toWorld(Box.between(it, it)) } },
            MarkerStyle.BRIDGE to listOfNotNull(bridge?.let(frame::toWorld)),
            MarkerStyle.LOOKOUT to listOfNotNull(lookout?.region?.let(frame::toWorld)),
        )
        if (findings.isEmpty()) {
            confirmRules()
            return
        }

        send("SELFCHECK_FINDINGS")
        findings.forEach { send(it.message, *it.parameters) }
        proceed(Step.BLOCKED)
    }

    private fun confirmRules() {
        if (confirmedRules < rules.size) {
            proceed(Step.RULES)
            return
        }

        val submission = result.approve(measurements)
        when (submission) {
            SelfCheckResult.Submission.DONE -> close("SELFCHECK_APPROVED")
            SelfCheckResult.Submission.MANUAL_ONLY -> {
                send(submission.message)
                proceed(Step.BLOCKED)
            }

            else -> close(submission.message)
        }
    }

    fun requestManualCheck() {
        if (!isReady() || step != Step.BLOCKED) return

        val submission = result.requestManualCheck(measurements)
        when (submission) {
            SelfCheckResult.Submission.DONE -> close("SELFCHECK_MANUAL_REQUESTED")
            SelfCheckResult.Submission.TOO_MANY -> send(submission.message)
            else -> close(submission.message)
        }
    }

    /**
     * Pastes the schematic again. The cannons measured so far stay measured, the searchlights are measured again.
     */
    fun reset() {
        if (!isReady()) return
        if (step == Step.LIGHTS_ON || step == Step.LIGHTS_CONFIRM) {
            step = Step.LIGHTS_OFF
            overlay.clear()
        }
        question++
        pasteAndAsk()
    }

    fun abort() {
        if (step != Step.CLOSED) close("SELFCHECK_ABORTED")
    }

    fun tntLoaded(block: Block) {
        loadedTnt += block
        observer.tntLoaded(block)
        // The stack never runs out
        Bukkit.getScheduler().runTask(CheckSystem.plugin, Runnable { giveItems() })
    }

    /**
     * @return if the player loaded the TNT, TNT of the schematic may not be removed
     */
    fun tntUnloaded(block: Block) = loadedTnt.remove(block) && block.type == Material.TNT

    private fun show(vararg elements: Pair<MarkerStyle, Collection<Box>>) =
        overlay.show(elements.flatMap { (style, boxes) -> boxes.map { Marker(style, it) } })

    private fun cannonBoxes() = cannons.flatMap { it.cannon.ignitionPoints }.map { frame.toWorld(Box.between(it, it)) }

    /** Without the lights of the arena around the schematic */
    private fun ownLightsWhileOff() = lightsWhileOff.filter { it in frame.bounds }

    private fun lightBoxes() = lights.map { frame.toWorld(Box.between(it, it)) }

    private fun isReady() = ready && step != Step.CLOSED

    private fun close(message: String) {
        step = Step.CLOSED
        send(message)
        Bukkit.getScheduler().runTaskLater(CheckSystem.plugin, Runnable { Bukkit.shutdown() }, CLOSE_TICKS)
    }

    private fun send(message: String, vararg parameters: Any) = CheckSystem.message.send(message, player, *parameters)

    private fun sendNext(label: String) = sendButton(label, "next $question")

    private fun sendButton(label: String, action: String) =
        CheckSystem.message.send(label, false, player, ChatMessageType.SYSTEM, null, ClickEvent(ClickEvent.Action.RUN_COMMAND, "/selfcheck $action"))

    companion object {
        /** The item the player marks regions with */
        val MARKER = Material.BLAZE_ROD

        private const val CLOSE_TICKS = 100L
    }
}
