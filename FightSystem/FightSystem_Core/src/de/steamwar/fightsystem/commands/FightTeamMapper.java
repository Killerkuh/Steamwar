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

import de.steamwar.command.PreviousArguments;
import de.steamwar.command.TypeMapper;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightTeam;
import org.bukkit.command.CommandSender;

import java.util.Collection;

public class FightTeamMapper implements TypeMapper<FightTeam> {

    @Override
    public FightTeam map(CommandSender sender, PreviousArguments previousArguments, String input) {
        return Fight.getTeamByName(input);
    }

    @Override
    public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String input) {
        return Fight.teams().stream().map(FightTeam::getName).toList();
    }
}
