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

package de.steamwar.lobby.special.newyear;

import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedInstance;
import de.steamwar.lobby.LobbySystem;
import de.steamwar.lobby.command.PortalCommand;
import org.bukkit.entity.Player;

@Linked
public class NewYearCommand extends SWCommand {

    @LinkedInstance
    public NewYearShow newYearShow;

    public NewYearCommand() {
        super("newyearpreview");
    }

    @Register(noTabComplete = true)
    public void genericCommand(Player player) {
        if (PortalCommand.noPermissions(player)) return;
        if (newYearShow.isRealShowRunning()) {
            LobbySystem.getMessage().send("NEW_YEAR_PREVIEW_BLOCKED", player);
            return;
        }

        boolean running = newYearShow.togglePreview();
        LobbySystem.getMessage().send(running ? "NEW_YEAR_PREVIEW_STARTED" : "NEW_YEAR_PREVIEW_STOPPED", player);
    }
}
