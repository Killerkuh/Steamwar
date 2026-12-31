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

package de.steamwar.velocitycore.commands;

import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserPerm;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.chat.ChatFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.Comparator;
import java.util.List;

/**
 * Replaces the /glist command of Velocity. In contrast to /list every server is shown on its own.
 */
@Linked
public class GlistCommand extends SWCommand {

    public GlistCommand() {
        super("glist", UserPerm.ADMINISTRATION);
    }

    @Override
    protected boolean hasPermission(SimpleCommand.Invocation invocation) {
        SteamwarUser user = Chatter.of(invocation.source()).user();
        return user.hasPerm(UserPerm.ADMINISTRATION) || user.hasPerm(UserPerm.MODERATION);
    }

    @Register(description = "GLIST_USAGE")
    @Register("all")
    public void glist(Chatter sender) {
        sender.system("GLIST_TOTAL", VelocityCore.getProxy().getPlayerCount());
        VelocityCore.getProxy().getAllServers().stream()
                .sorted(Comparator.comparing(server -> server.getServerInfo().getName(), String.CASE_INSENSITIVE_ORDER))
                .forEach(server -> sendServer(sender, server));
    }

    private static void sendServer(Chatter sender, RegisteredServer server) {
        List<Player> players = server.getPlayersConnected().stream()
                .sorted(Comparator.comparing(Player::getUsername, String.CASE_INSENSITIVE_ORDER))
                .toList();
        if (players.isEmpty()) return;

        Component serverName = sender.parse("LIST_COMMAND", server.getServerInfo().getName(), players.size(), "");
        if (!players.contains(sender.getPlayer())) {
            // /join checks whether the sender may enter the server
            String command = "/join " + players.get(0).getUsername();
            serverName = serverName
                    .hoverEvent(HoverEvent.showText(sender.parse("GLIST_SERVER_HOVER", command)))
                    .clickEvent(ClickEvent.suggestCommand(command));
        }

        Component playerNames = Component.join(JoinConfiguration.separator(Component.text(", ", NamedTextColor.DARK_GRAY)), players.stream()
                .map(player -> ChatFormat.withPlayerInfo(sender, SteamwarUser.get(player.getUniqueId()), Component.text(player.getUsername(), NamedTextColor.GRAY)))
                .toList());
        sender.sendMessage(Component.text().append(serverName).append(playerNames).build());
    }
}
