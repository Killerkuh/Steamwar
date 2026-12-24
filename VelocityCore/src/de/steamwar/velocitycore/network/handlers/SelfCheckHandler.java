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

package de.steamwar.velocitycore.network.handlers;

import com.velocitypowered.api.proxy.Player;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.network.packets.PacketHandler;
import de.steamwar.network.packets.client.SelfCheckPacket;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.ServerStarter;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.commands.CheckCommand;

@Linked
public class SelfCheckHandler extends PacketHandler {

    @Handler
    public void handle(SelfCheckPacket packet) {
        Player player = VelocityCore.getProxy().getPlayer(SteamwarUser.byId(packet.getPlayer()).getUUID()).orElse(null);
        SchematicNode schematic = SchematicNode.byId(packet.getSchem());
        if (player == null || schematic == null || schematic.getOwner() != packet.getPlayer()) return;

        // The self check would stop the server of the running check
        if (CheckCommand.isChecking(player)) {
            Chatter.of(player).system("CHECK_SCHEMATIC_ALREADY_CHECKING");
            return;
        }

        SchematicType type = SchematicType.fromDB(packet.getSchemType());
        GameModeConfig<String, String> mode = ArenaMode.getBySchemType(type);
        if (!ServerStarter.supportsSelfCheck(mode)) {
            schematic.setSchemtype(type.checkType());
            Chatter.of(player).system("SELFCHECK_UNSUPPORTED");
            return;
        }

        Chatter.of(player).system("SELFCHECK_START");
        new ServerStarter().selfCheck(mode, mode.getRandomMap(), player, schematic.getId(), packet.getVersion()).start();
    }
}
