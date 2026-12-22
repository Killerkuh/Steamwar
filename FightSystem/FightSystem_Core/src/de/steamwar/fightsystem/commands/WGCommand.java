/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightWorld;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.linkage.Linked;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

@Linked
public class WGCommand extends FightSWCommand {

    public WGCommand() {
        super(ArenaMode.Check, FightState.All, "resetwg");
    }

    @Register
    public void execute(Player player) {
        // Loading the backup world runs queued commands. A reset in there would unload the world
        // before the outer reset or paste copies from it. The scheduler does not run during the load.
        Bukkit.getScheduler().runTask(FightSystem.getPlugin(), () -> {
            FightWorld.resetWorld();
            Fight.getBlueTeam().pasteSchem();
            Fight.getRedTeam().pasteSchem();
        });
    }
}
