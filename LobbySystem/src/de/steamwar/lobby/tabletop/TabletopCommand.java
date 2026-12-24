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

package de.steamwar.lobby.tabletop;

import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeMapper;
import de.steamwar.linkage.Linked;
import de.steamwar.lobby.LobbySystem;
import de.steamwar.lobby.command.PortalCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;

@Linked
public class TabletopCommand extends SWCommand {

    public TabletopCommand() {
        super("tabletop");
    }

    @Register
    public void genericHelp(Player player, String... args) {
        if (PortalCommand.noPermissions(player)) return;
        LobbySystem.getMessage().sendPrefixless("COMMAND_HELP_HEAD", player, "tabletop");
        LobbySystem.getMessage().sendPrefixless("TABLETOP_COMMAND_CREATE_HELP", player);
        LobbySystem.getMessage().sendPrefixless("TABLETOP_COMMAND_LIST_HELP", player);
        LobbySystem.getMessage().sendPrefixless("TABLETOP_COMMAND_DELETE_HELP", player);
    }

    @Register(value = "create", description = "TABLETOP_COMMAND_CREATE_HELP")
    public void create(Player player, String id) {
        if (PortalCommand.noPermissions(player)) return;
        if (TabletopTable.getTable(id) != null) {
            LobbySystem.getMessage().send("TABLETOP_COMMAND_EXISTS", player, id);
            return;
        }

        new TabletopTable(id, player.getLocation());
        LobbySystem.config().save();
        LobbySystem.getMessage().send("TABLETOP_COMMAND_CREATED", player, id);
    }

    @Register(value = "list", description = "TABLETOP_COMMAND_LIST_HELP")
    public void list(Player player) {
        if (PortalCommand.noPermissions(player)) return;
        TabletopTable.getTables().forEach(table -> player.sendMessage(table.toString()));
    }

    @Register(value = "delete", description = "TABLETOP_COMMAND_DELETE_HELP")
    public void delete(Player player, TabletopTable table) {
        if (PortalCommand.noPermissions(player)) return;

        table.delete();
        LobbySystem.config().save();
        LobbySystem.getMessage().send("TABLETOP_COMMAND_DELETED", player, table.getId());
    }

    @ClassMapper(value = TabletopTable.class, local = true)
    public TypeMapper<TabletopTable> tableMapper() {
        return new TypeMapper<>() {
            @Override
            public TabletopTable map(CommandSender sender, String[] previousArguments, String s) {
                return TabletopTable.getTable(s);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, String[] previousArguments, String s) {
                return TabletopTable.getTables().stream().map(TabletopTable::getId).toList();
            }
        };
    }
}
