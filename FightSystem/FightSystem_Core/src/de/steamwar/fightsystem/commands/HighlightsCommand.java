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

package de.steamwar.fightsystem.commands;

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.highlight.HighlightDirector;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedInstance;
import org.bukkit.entity.Player;

@Linked
public class HighlightsCommand extends FightSWCommand {

    @LinkedInstance
    public HighlightDirector director;

    public HighlightsCommand() {
        super(ArenaMode.AntiTestCheckPrepare, FightState.All, "highlights");
    }

    @Register(description = "HIGHLIGHT_HELP")
    public void watch(@Validator Player player) {
        if (!director.toggle(player)) {
            FightSystem.getMessage().send("HIGHLIGHT_UNAVAILABLE", player);
        }
    }

    @Register(value = "auto", description = "HIGHLIGHT_AUTO_HELP")
    public void toggleAutomatic(@Validator Player player) {
        FightSystem.getMessage().send(director.toggleAutomatic(player) ? "HIGHLIGHT_AUTO_ON" : "HIGHLIGHT_AUTO_OFF", player);
    }
}
