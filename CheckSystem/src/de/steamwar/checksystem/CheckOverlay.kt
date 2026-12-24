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

package de.steamwar.checksystem

import de.steamwar.checksystem.listener.CheckAccess
import de.steamwar.overlay.OverlayAccess
import de.steamwar.overlay.OverlayContent
import de.steamwar.overlay.OverlaySide
import de.steamwar.overlay.SchematicOverlay
import de.steamwar.sql.SteamwarUser
import org.bukkit.entity.Player

/**
 * Shows the index of the checked version. The target on the red side is not checked and has no overlay.
 */
class CheckOverlay(private val session: CheckSession, private val checkAccess: CheckAccess) {

    private val overlay = SchematicOverlay(CheckSystem.plugin, ::access)
    private val side = session.arena.blue.frame?.let { OverlaySide({ session.schematic.name }, it) }

    /** The limits exceeded in fights are only for the checkers */
    private fun access(player: Player): OverlayAccess {
        val user = SteamwarUser.get(player.uniqueId) ?: return OverlayAccess.NONE
        return when {
            checkAccess.isOwner(user) -> OverlayAccess.ELEMENTS
            checkAccess.isChecker(user) -> OverlayAccess.ALL
            else -> OverlayAccess.NONE
        }
    }

    /**
     * Loads the index again, a schematic with a soft lock is still played during the check.
     */
    fun update() {
        if (side != null) overlay.load(side) { OverlayContent.load(session.schematic, session.version, null) }
    }

    fun toggle(player: Player) = overlay.toggle(player)
}
