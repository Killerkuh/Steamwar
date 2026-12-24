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
import de.steamwar.messages.Chatter;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.FightQueue;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

@Linked
@EventMode(false)
public class FightCommand extends SWCommand {

    public FightCommand() {
        super("fight", "f");
    }

    private static void getModes(Chatter sender, String precommand, boolean historic) {
        Component start = Component.empty();
        for (GameModeConfig<String, String> mode : ArenaMode.getAllModes()) {
            if (!mode.isActive() || mode.Server.Historic != historic) continue;

            String command = precommand + mode.getChatName();
            start = start.append(Component
                    .text(mode.getChatName() + " ")
                    .color(NamedTextColor.GRAY)
                    .decorate(TextDecoration.BOLD)
                    .hoverEvent(HoverEvent.showText(Component.text(("§e" + command))))
                    .clickEvent(ClickEvent.runCommand(command)));
        }

        sender.sendMessage(start);
    }

    static void createArena(PlayerChatter sender, String precommand, GameModeConfig<String, String> arenaMode, String map, FightCallback callback) {
        if (arenaMode == null) {
            getModes(sender, precommand, false);
            return;
        }

        if (map == null) {
            map = arenaMode.getRandomMap();
        }

        callback.run(sender, arenaMode, map);
    }

    static void searchOpponent(PlayerChatter sender, String precommand, GameModeConfig<String, String> arenaMode, String map, boolean historic) {
        if (arenaMode == null) {
            FightQueue.sendList(sender, historic);
            getModes(sender, precommand, historic);
            return;
        }

        FightQueue.toggle(sender, arenaMode, map);
    }

    @Register
    public void fight(@Validator("arenaPlayer") PlayerChatter sender, @Mapper("nonHistoricArenaMode") @OptionalValue("") @AllowNull GameModeConfig<String, String> arenaMode, @Mapper("arenaMap") @OptionalValue("") @AllowNull String map) {
        searchOpponent(sender, "/fight ", arenaMode, map, false);
    }

    @Register(value = "accept", noTabComplete = true)
    public void accept(@Validator("arenaPlayer") PlayerChatter sender, String opponent, @Mapper("nonHistoricArenaMode") GameModeConfig<String, String> arenaMode, @Mapper("arenaMap") @OptionalValue("") @AllowNull String map) {
        FightQueue.accept(sender, opponent, arenaMode, map);
    }

    @Register(value = "leave", noTabComplete = true)
    public void leave(PlayerChatter sender, @Mapper("nonHistoricArenaMode") GameModeConfig<String, String> arenaMode) {
        FightQueue.leave(sender, arenaMode);
    }

    public interface FightCallback {
        void run(PlayerChatter player, GameModeConfig<String, String> mode, String map);
    }
}
