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

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.persistent.Subserver;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.velocitycore.LobbyManager;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.chat.ChatFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

@Linked
public class ListCommand extends SWCommand {

    public ListCommand() {
        super("list");
    }

    public static synchronized SortedMap<String, List<Player>> getCustomTablist() {
        SortedMap<String, List<Player>> playerMap = new TreeMap<>();
        for (Player player : VelocityCore.getProxy().getAllPlayers()) {
            ServerConnection pserver = player.getCurrentServer().orElse(null);
            if (pserver == null) continue;

            if (Subserver.isBuild(Subserver.getSubserver(pserver.getServerInfo()))) {
                playerMap.computeIfAbsent("Bau", s -> new ArrayList<>()).add(player);
            } else {
                playerMap.computeIfAbsent(LobbyManager.displayName(pserver.getServerInfo()), s -> new ArrayList<>()).add(player);
            }
        }
        playerMap.forEach((server, players) -> players.sort((player, t1) -> player.getUsername().compareToIgnoreCase(t1.getUsername())));
        return playerMap;
    }

    @Register
    public void list(Chatter sender) {
        getCustomTablist().forEach((server, players) -> {
            String serverName = server.equals("Bau") ? sender.parseToLegacy("TABLIST_BAU") : server;
            String command = joinCommand(server, players.get(0));

            Component header = sender.parse("LIST_COMMAND", serverName, players.size())
                    .hoverEvent(HoverEvent.showText(sender.parse("LIST_COMMAND_HOVER", command)))
                    .clickEvent(ClickEvent.suggestCommand(command));
            Component playerList = Component.join(JoinConfiguration.separator(Component.text(", ", NamedTextColor.GRAY)), players.stream()
                    .map(player -> ChatFormat.withPlayerInfo(sender, SteamwarUser.get(player.getUniqueId()), Component.text(player.getUsername(), NamedTextColor.GRAY)))
                    .toList());
            sender.sendMessage(Component.text().append(header).append(playerList).build());
        });
    }

    /**
     * @param player any player on the server, used to join servers without an own command
     */
    private static String joinCommand(String server, Player player) {
        if (server.equals("Bau")) return "/bau";
        if (server.equals(VelocityCore.get().getConfig().getLobbyserver())) return "/l";

        boolean arena = VelocityCore.getProxy().getServer(server)
                .map(registeredServer -> Subserver.isArena(Subserver.getSubserver(registeredServer.getServerInfo())))
                .orElse(false);
        return arena ? "/arena " + server : "/join " + player.getUsername();
    }
}
