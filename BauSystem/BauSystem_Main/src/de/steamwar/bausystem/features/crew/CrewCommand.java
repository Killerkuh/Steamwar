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

package de.steamwar.bausystem.features.crew;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.region.Region;
import de.steamwar.command.PreviousArguments;
import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeMapper;
import de.steamwar.core.SWPlayer;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Creates the crew recipes the bots of the FightSystem need to operate a schematic.
 */
@Linked
public class CrewCommand extends SWCommand {

    private static final int LOOK_DISTANCE = 6;

    private final CrewMenu menu = new CrewMenu(this);

    public CrewCommand() {
        super("crew");
        if (!BauSystem.DEV_SERVER) unregister();
    }

    @Register(description = "CREW_HELP_MENU")
    public void menu(@Validator Player player) {
        menu.open(player);
    }

    @Register(value = "open", description = "CREW_HELP_OPEN")
    public void open(@Validator Player player, @Mapper("crewSchematic") SchematicNode schematic) {
        Optional<CrewSession> existing = CrewSession.of(schematic).filter(session -> session.isSharedWith(player));
        if (existing.isPresent()) {
            SWPlayer.of(player).removeComponent(CrewRecorder.class);
            CrewSession session = existing.get();
            session.message("CREW_JOINED", player.getName());
            BauSystem.MESSAGE.send("CREW_JOIN", player, schematic.getName(), session.getPlayers());
            record(player, session);
            return;
        }

        Region region = Region.getRegion(player.getLocation());
        if (region.getTestblockArea().isEmpty()) {
            BauSystem.MESSAGE.send("REGION_TB_NO_REGION", player);
            return;
        }
        if (schematic.isDir()) {
            BauSystem.MESSAGE.send("ONLY_SCHEMS", player);
            return;
        }

        if (CrewSession.isUsedByOthers(region, player)) {
            BauSystem.MESSAGE.send("CREW_REGION_USED", player);
            return;
        }

        SWPlayer.of(player).removeComponent(CrewRecorder.class);
        try {
            CrewSession session = new CrewSession(player.getWorld(), region, schematic);
            record(player, session);
            BauSystem.MESSAGE.send("CREW_OPENED", player, schematic.getName());
            if (session.isOutdated()) BauSystem.MESSAGE.send("CREW_OUTDATED", player);
            if (session.isCreated()) session.addChests();
        } catch (IOException | SecurityException e) {
            BauSystem.getInstance().getLogger().log(Level.WARNING, e, () -> "Could not open crew recipe of " + schematic.getId());
            BauSystem.MESSAGE.send("CREW_ERROR", player);
        }
    }

    private void record(Player player, CrewSession session) {
        CrewRecorder recorder = new CrewRecorder(player, session, menu);
        SWPlayer.of(player).setComponent(recorder);
        recorder.setStage(Stage.SETUP);
    }

    @Register(value = "close", description = "CREW_HELP_CLOSE")
    public void close(@Validator Player player) {
        with(player, recorder -> {
            SWPlayer.of(player).removeComponent(CrewRecorder.class);
            BauSystem.MESSAGE.send("CREW_CLOSED", player, recorder.getSession().getPath());
        });
    }

    @Register(value = "reset", description = "CREW_HELP_RESET")
    public void reset(@Validator Player player) {
        with(player, recorder -> recorder.getSession().reset());
    }

    @Register(value = "auto", description = "CREW_HELP_AUTO")
    public void auto(@Validator Player player) {
        with(player, CrewRecorder::toggleAutomatic);
    }

    @Register(value = "wait", description = "CREW_HELP_WAIT")
    public void wait(@Validator Player player, @OptionalValue("0") @Min(intValue = 0) int ticks) {
        with(player, recorder -> recorder.toggleWait(ticks));
    }

    @Register(value = "chest", description = "CREW_HELP_CHEST")
    public void chest(@Validator Player player) {
        with(player, recorder -> {
            Block block = player.getTargetBlockExact(LOOK_DISTANCE);
            if (block == null || !(block.getState() instanceof Container)) {
                BauSystem.MESSAGE.send("CREW_NO_CHEST", player);
                return;
            }
            toggle(player, recorder, "CHEST", recorder.getSession().position(block.getLocation()));
        });
    }

    @Register(value = "post", description = "CREW_HELP_POST")
    public void post(@Validator Player player) {
        with(player, recorder -> toggle(player, recorder, "POST", recorder.getSession().position(player.getLocation())));
    }

    private void toggle(Player player, CrewRecorder recorder, String command, Position position) {
        if (position == null) {
            BauSystem.MESSAGE.send("CREW_OUTSIDE", player);
            return;
        }
        BauSystem.MESSAGE.send(recorder.getRecipe().toggle(command, position) ? "CREW_ADDED" : "CREW_REMOVED", player, position);
        recorder.save();
    }

    @Register(value = "maxbots", description = "CREW_HELP_MAXBOTS")
    public void maxBots(@Validator Player player, @Min(intValue = 1) @Max(intValue = 16) int maxBots) {
        with(player, recorder -> {
            recorder.getRecipe().setMaxBots(maxBots);
            recorder.save();
        });
    }

    @Register(value = "show", description = "CREW_HELP_SHOW")
    public void show(@Validator Player player) {
        with(player, recorder -> recorder.setVisible(true));
    }

    @Register(value = "hide", description = "CREW_HELP_HIDE")
    public void hide(@Validator Player player) {
        with(player, recorder -> recorder.setVisible(false));
    }

    private void with(Player player, Consumer<CrewRecorder> consumer) {
        SWPlayer.of(player).getComponent(CrewRecorder.class).ifPresentOrElse(consumer, () -> BauSystem.MESSAGE.send("CREW_NOT_OPEN", player));
    }

    @Mapper(value = "crewSchematic", local = true)
    public TypeMapper<SchematicNode> schematicMapper() {
        return new TypeMapper<>() {
            @Override
            public SchematicNode map(CommandSender sender, PreviousArguments previousArguments, String s) {
                SchematicNode node = SchematicNode.getNodeFromPath(SteamwarUser.byId(0), s);
                return node != null ? node : SchematicNode.getNodeFromPath(SteamwarUser.get(((Player) sender).getUniqueId()), s);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String s) {
                // Own schematics can still be opened, but recipes are usually for publics
                return SchematicNode.getNodeTabcomplete(SteamwarUser.byId(0), s);
            }
        };
    }
}
