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
package de.steamwar.fightsystem.ai.crew;

import de.steamwar.command.PreviousArguments;
import de.steamwar.command.TypeMapper;
import de.steamwar.command.TypeValidator;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.commands.FightSWCommand;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.utils.DevWatchers;
import de.steamwar.linkage.Linked;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.stream.Stream;

/**
 * Makes visible what the bots do, for those who watch them on a dev server.
 */
@Linked
public class CrewCommand extends FightSWCommand {

    public CrewCommand() {
        super(DevWatchers.ENABLED, FightState.All, "crew");
    }

    @Register(value = "view", description = "CREW_HELP_VIEW")
    public void view(@Validator("crewWatcher") Player player) {
        boolean open = CrewViewers.get(player) != null;
        if (open) {
            CrewViewers.close(player);
        } else {
            CrewViewers.open(player);
        }
        FightSystem.getMessage().send(open ? "CREW_VIEW_OFF" : "CREW_VIEW_ON", player);
    }

    @Register(value = {"view", "all"}, description = "CREW_HELP_VIEW_ALL")
    public void viewAll(@Validator("crewWatcher") Player player) {
        CrewViewers.open(player).showAll();
        FightSystem.getMessage().send("CREW_VIEW_ALL", player);
    }

    @Register(value = "view", description = "CREW_HELP_VIEW_BOT")
    public void viewBot(@Validator("crewWatcher") Player player, CrewAI bot) {
        CrewViewers.toggle(player, bot);
    }

    @Validator(value = "crewWatcher", local = true)
    public TypeValidator<Player> watcherValidator() {
        return (sender, player, messageSender) -> {
            if (DevWatchers.isWatching(player)) return true;
            messageSender.send("CREW_VIEW_NOT_WATCHING");
            return false;
        };
    }

    @ClassMapper(value = CrewAI.class, local = true)
    public TypeMapper<CrewAI> botMapper() {
        return new TypeMapper<>() {
            @Override
            public CrewAI map(CommandSender sender, PreviousArguments previousArguments, String s) {
                return bots().filter(bot -> bot.getEntity().getName().equalsIgnoreCase(s)).findFirst().orElse(null);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String s) {
                return bots().map(bot -> bot.getEntity().getName()).sorted().toList();
            }
        };
    }

    private static Stream<CrewAI> bots() {
        return CrewAI.crews().stream().flatMap(crew -> crew.getBots().stream());
    }
}
