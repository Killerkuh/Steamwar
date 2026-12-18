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

package de.steamwar.fightsystem.commands;

import de.steamwar.command.SWCommandUtils;
import de.steamwar.command.TypeMapper;
import de.steamwar.core.CraftbukkitWrapper;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.utils.FightHullHider;
import de.steamwar.fightsystem.utils.Region;
import de.steamwar.hullhider.Hull;
import de.steamwar.hullhider.HullHider;
import de.steamwar.hullhider.Viewers;
import de.steamwar.linkage.Linked;
import de.steamwar.techhider.AccessPrivilegeProvider;
import de.steamwar.techhider.ObfuscationConfig;
import de.steamwar.techhider.TechHider;
import de.steamwar.visibility.SolverType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shows the player the arena as a spectator of a fight sees it: the techhider and the hull hider of both teams are applied.
 * The visibility solver of the hulls can be chosen, to compare them. Entities stay visible.
 */
@Linked
public class CheckTechHiderCommand extends FightSWCommand {

    /**
     * The hulls a player looks through, and the solver they were created with.
     */
    private record View(SolverType solverType, HullHider<FightTeam> hullHider) {
    }

    // Read on netty threads
    private final Map<Player, View> hidden = new ConcurrentHashMap<>();
    // One set of hulls per solver, while somebody uses it. Players added to a hull visible by default see the hull blocks.
    private final Map<SolverType, View> views = new EnumMap<>(SolverType.class);
    private ObfuscationConfig obfuscation;
    private Region[] hiddenRegions;

    public CheckTechHiderCommand() {
        super(ArenaMode.Check, FightState.Schem, "techhider", "hider");
    }

    @Register
    public void toggle(Player player) {
        View view = hidden.remove(player);
        if (view == null) {
            show(player, SolverType.of(Config.GameModeConfig.Techhider.Solver));
            return;
        }

        leave(player, view);
        resendChunks(player);
        FightSystem.getMessage().send("CHECK_TECHHIDER_OFF", player);
    }

    /**
     * Shows the arena with the hulls of the solver, switching from another solver if the hider is already active.
     */
    @Register
    public void show(Player player, SolverType solverType) {
        if (!Config.GameModeConfig.Techhider.Active) {
            FightSystem.getMessage().send("CHECK_TECHHIDER_INACTIVE", player);
            return;
        }

        install();
        View view = views.computeIfAbsent(solverType, this::createView);
        Fight.teams().forEach(team -> view.hullHider().addViewer(player, team));
        View previous = hidden.put(player, view);
        if (previous != null && previous != view) {
            leave(player, previous);
        }

        // Schematic pastes and resets do not update the hulls, so they are rebuilt every time somebody shows them.
        // This also resends the hull chunks to every player looking through them.
        Fight.teams().forEach(team -> view.hullHider().initialize(team));
        resendChunks(player);

        StringBuilder solvers = new StringBuilder();
        view.hullHider().forEach((team, hull) -> {
            if (solvers.indexOf(hull.getSolverName()) < 0) solvers.append(solvers.isEmpty() ? "" : ", ").append(hull.getSolverName());
        });
        FightSystem.getMessage().send("CHECK_TECHHIDER_ON", player, solverType.getConfigName(), solvers.toString());
    }

    @ClassMapper(value = SolverType.class, local = true)
    public TypeMapper<SolverType> solverMapper() {
        return SWCommandUtils.createMapper(
                name -> Arrays.stream(SolverType.values()).filter(type -> type.getConfigName().equalsIgnoreCase(name)).findFirst().orElse(null),
                (sender, name) -> Arrays.stream(SolverType.values()).map(type -> type.getConfigName().toLowerCase()).toList());
    }

    /**
     * The techhider is only set up once somebody uses the hider, before that the check arena runs without it.
     */
    private void install() {
        if (obfuscation != null) return;

        obfuscation = FightSystem.getHullHider().getObfuscation();
        hiddenRegions = Fight.teams().stream().map(FightTeam::getExtendRegion).toArray(Region[]::new);
        new TechHider(new CheckAccessProvider());
    }

    private View createView(SolverType solverType) {
        HullHider<FightTeam> hullHider = new HullHider<>(false);
        Fight.teams().forEach(team -> {
            Region region = team.getSchemRegion();
            hullHider.addHull(team, new Hull(FightSystem.getPlugin(), Config.world, region.toHullRegion(), FightHullHider.isGroundVisible(region), obfuscation, solverType, new Viewers.VisibleByDefault()));
        });
        // Block changes by players and the async hull updates
        Bukkit.getPluginManager().registerEvents(hullHider, FightSystem.getPlugin());
        return new View(solverType, hullHider);
    }

    /**
     * Stops the player looking through the hulls, which are removed if nobody looks through them anymore.
     */
    private void leave(Player player, View view) {
        Fight.teams().forEach(team -> view.hullHider().removeViewer(player, team));
        if (hidden.containsValue(view)) return;

        views.remove(view.solverType());
        HandlerList.unregisterAll(view.hullHider());
        // Also frees the native solvers
        Fight.teams().forEach(view.hullHider()::removeHull);
    }

    private void resendChunks(Player player) {
        for (Region region : hiddenRegions) {
            region.forEachChunk((chunkX, chunkZ) -> {
                if (player.isChunkSent(Chunk.getChunkKey(chunkX, chunkZ))) {
                    CraftbukkitWrapper.sendChunk(player, chunkX, chunkZ);
                }
            });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        View view = hidden.remove(e.getPlayer());
        if (view != null) {
            leave(e.getPlayer(), view);
        }
    }

    private class CheckAccessProvider implements AccessPrivilegeProvider {
        @Override
        public ForPlayer forPlayer(Player p) {
            View view = hidden.get(p);
            return view != null ? new HiddenAccess(p, view.hullHider()) : new FullAccess(p);
        }

        @Override
        public boolean isPlayerPrivilegedToPerformAction(Player p) {
            return true;
        }
    }

    private class FullAccess implements AccessPrivilegeProvider.ForPlayer {
        private final Player player;

        private FullAccess(Player player) {
            this.player = player;
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public boolean canAccessAllDataWithinChunk(int chunkX, int chunkZ) {
            return true;
        }

        @Override
        public boolean canAccessPosition(int blockX, int blockY, int blockZ) {
            return true;
        }

        @Override
        public boolean canAccessBlock(int blockX, int blockY, int blockZ, Block block) {
            return true;
        }

        @Override
        public boolean canAccessBlockState(int blockX, int blockY, int blockZ, BlockState blockState) {
            return true;
        }

        @Override
        public boolean canAccessEntity(int entityId) {
            return true;
        }

        @Override
        public boolean canAccessEntitySpawn(int entityId, int blockX, int blockY, int blockZ) {
            return true;
        }

        @Override
        public boolean canAccessBlockEntity(int blockX, int blockY, int blockZ, BlockEntityType<?> type) {
            return true;
        }

        @Override
        public BlockState getObfuscation(int blockX, int blockY, int blockZ) {
            // Never asked, as nothing is hidden
            return obfuscation.getObfuscationState();
        }
    }

    /**
     * As {@code TechHiderWrapper} hides the arena from spectators, without hiding entities.
     */
    private class HiddenAccess implements AccessPrivilegeProvider.ForPlayer {
        private final Player player;
        private final HullHider<FightTeam> hullHider;

        private HiddenAccess(Player player, HullHider<FightTeam> hullHider) {
            this.player = player;
            this.hullHider = hullHider;
        }

        private boolean isHidden(int blockX, int blockY, int blockZ) {
            for (Region region : hiddenRegions) {
                if (region.inRegion(blockX, blockY, blockZ)) return true;
            }
            return false;
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public boolean canAccessAllDataWithinChunk(int chunkX, int chunkZ) {
            for (Region region : hiddenRegions) {
                if (!region.chunkOutside(chunkX, chunkZ)) return false;
            }
            return true;
        }

        @Override
        public boolean canAccessPosition(int blockX, int blockY, int blockZ) {
            return !hullHider.isBlockHidden(player, blockX, blockY, blockZ);
        }

        @Override
        public boolean canAccessBlock(int blockX, int blockY, int blockZ, Block block) {
            return !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlock(block);
        }

        @Override
        public boolean canAccessBlockState(int blockX, int blockY, int blockZ, BlockState blockState) {
            return !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlockState(blockState);
        }

        @Override
        public boolean canAccessEntity(int entityId) {
            return true;
        }

        @Override
        public boolean canAccessEntitySpawn(int entityId, int blockX, int blockY, int blockZ) {
            return true;
        }

        @Override
        public boolean canAccessBlockEntity(int blockX, int blockY, int blockZ, BlockEntityType<?> type) {
            return !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlockEntity(type);
        }

        @Override
        public BlockState getObfuscation(int blockX, int blockY, int blockZ) {
            return obfuscation.getObfuscationState();
        }
    }
}
