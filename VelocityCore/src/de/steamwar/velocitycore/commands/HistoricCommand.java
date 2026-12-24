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

package de.steamwar.velocitycore.commands;

import de.steamwar.command.SWCommand;
import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.velocitycore.FightQueue;

@Linked
@EventMode(false)
public class HistoricCommand extends SWCommand {
    public HistoricCommand() {
        super("historic");
    }

    @Register
    public void historic(@Validator("arenaPlayer") PlayerChatter player, @Mapper("historicArenaMode") @OptionalValue("") @AllowNull GameModeConfig<String, String> arenaMode, @Mapper("arenaMap") @OptionalValue("") @AllowNull String map) {
        FightCommand.searchOpponent(player, "/historic ", arenaMode, map, true);
    }

    @Register(value = "accept", noTabComplete = true)
    public void accept(@Validator("arenaPlayer") PlayerChatter sender, String opponent, @Mapper("historicArenaMode") GameModeConfig<String, String> arenaMode, @Mapper("arenaMap") @OptionalValue("") @AllowNull String map) {
        FightQueue.accept(sender, opponent, arenaMode, map);
    }

    @Register(value = "leave", noTabComplete = true)
    public void leave(PlayerChatter sender, @Mapper("historicArenaMode") GameModeConfig<String, String> arenaMode) {
        FightQueue.leave(sender, arenaMode);
    }
}
