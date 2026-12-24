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

import de.steamwar.entity.CBox;
import de.steamwar.entity.CWireframe;
import de.steamwar.entity.REntityServer;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import de.steamwar.linkage.Linked;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

@Linked
public class TechareaCommand extends FightSWCommand {

    private static final int OPACITY = 51; // 20%

    private REntityServer entityServer = new REntityServer();

    public TechareaCommand() {
        super(ArenaMode.Check, FightState.All, "techarea");
        new OneShotStateDependent(ArenaMode.Check, FightState.All, () -> {
            if (!entityServer.getEntities().isEmpty()) return;
            Location min = Config.BlueInsetRegion.getMinLocation(Config.world);
            Location max = Config.BlueInsetRegion.getMaxLocation(Config.world).subtract(1, 1, 1);
            BlockData block = Material.RED_CONCRETE.createBlockData();

            CWireframe wireframe = new CWireframe(entityServer);
            wireframe.setPos1And2(min, max);
            wireframe.setBlock(block);

            CBox box = new CBox(entityServer);
            box.setColor(block.getMapColor().setAlpha(OPACITY));
            box.setPos1And2(min, max);
        });
    }

    @Register
    public void genericCommand(Player player) {
        if (entityServer.getPlayers().contains(player)) {
            entityServer.removePlayer(player);
        } else {
            entityServer.addPlayer(player);
        }
    }
}
