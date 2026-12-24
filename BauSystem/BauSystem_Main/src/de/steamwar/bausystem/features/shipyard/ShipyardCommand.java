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

package de.steamwar.bausystem.features.shipyard;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.features.shipyard.hull.Blueprint;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.utils.BauMemberUpdateEvent;
import de.steamwar.command.PreviousArguments;
import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeMapper;
import de.steamwar.core.SWPlayer;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedTimer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Generates the outside of ships and WarGears as a hologram and builds them into the build area.
 */
@Linked
public class ShipyardCommand extends SWCommand implements Listener {

    public ShipyardCommand() {
        super("shipyard", "werft");
    }

    @Register(description = "SHIPYARD_HELP")
    public void toggle(@Validator Player player) {
        Optional<Shipyard> shipyard = SWPlayer.of(player).getComponent(Shipyard.class);
        if (shipyard.isPresent()) {
            shipyard.get().close();
        } else {
            open(player, Blueprint.random(ThreadLocalRandom.current()));
        }
    }

    @Register(description = "SHIPYARD_HELP_CODE")
    public void load(@Validator Player player, @ErrorMessage("SHIPYARD_CODE_INVALID") Blueprint blueprint) {
        Optional<Shipyard> shipyard = SWPlayer.of(player).getComponent(Shipyard.class);
        if (shipyard.isPresent()) {
            shipyard.get().load(blueprint);
        } else {
            open(player, blueprint);
        }
    }

    private void open(Player player, Blueprint blueprint) {
        Region region = Region.getRegion(player.getLocation());
        if (region.getBuildArea().isEmpty()) {
            BauSystem.MESSAGE.send("SHIPYARD_NO_BUILD_AREA", player);
            return;
        }
        SWPlayer.of(player).setComponent(new Shipyard(player, region, blueprint));
        BauSystem.MESSAGE.send("SHIPYARD_OPENED", player);
    }

    @ClassMapper(value = Blueprint.class, local = true)
    public TypeMapper<Blueprint> blueprintMapper() {
        return new TypeMapper<>() {
            @Override
            public Blueprint map(CommandSender commandSender, PreviousArguments previousArguments, String s) {
                return Blueprint.fromCode(s).orElse(null);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String s) {
                return List.of();
            }
        };
    }

    private static List<Shipyard> openShipyards() {
        return SWPlayer.allWithSingleComponent(Shipyard.class)
                .map(SWPlayer.SWPlayerWithComponent::getComponent)
                .toList();
    }

    @LinkedTimer(delay = 1, period = 1)
    private void onTick() {
        openShipyards().forEach(Shipyard::tick);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        openShipyards().forEach(shipyard -> shipyard.addPlayer(event.getPlayer()));
    }

    @EventHandler
    public void onBauMemberUpdate(BauMemberUpdateEvent event) {
        event.getNewSpectator().forEach(player -> SWPlayer.of(player).removeComponent(Shipyard.class));
    }
}
