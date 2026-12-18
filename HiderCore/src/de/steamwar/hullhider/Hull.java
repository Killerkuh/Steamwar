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

package de.steamwar.hullhider;

import com.comphenix.tinyprotocol.TinyProtocol;
import com.mojang.authlib.GameProfile;
import de.steamwar.core.CraftbukkitWrapper;
import de.steamwar.core.ProtocolWrapper;
import de.steamwar.entity.REntity;
import de.steamwar.techhider.ObfuscationConfig;
import de.steamwar.visibility.Faces;
import de.steamwar.visibility.OcclusionGrid;
import de.steamwar.visibility.OcclusionModel;
import de.steamwar.visibility.RaySolver;
import de.steamwar.visibility.SolverType;
import de.steamwar.visibility.VisibilitySolver;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectArrayMap;
import lombok.Getter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * Hides the inside of a region from the players who may not view it: only the blocks a {@link VisibilitySolver} finds visible
 * from outside are sent as they are, entities inside the hidden part are not sent at all.
 */
public class Hull {

    // Solver updates run here, so a slow solver never delays the server tick. Idle threads end after a minute.
    private static final ExecutorService SOLVER_THREADS = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "HullHider-Solver");
        thread.setDaemon(true);
        return thread;
    });

    private enum State {
        /** Everything hidden, until the hull is initialised */
        HIDDEN,
        /** Everything visible */
        VISIBLE,
        /** The solver decides */
        SOLVED
    }

    private final Plugin plugin;
    private final World world;
    @Getter
    private final HullRegion region;
    private final boolean groundVisible;
    private final OcclusionModel occlusion;
    // Owned by the update running on a solver thread, only touched on the main thread while no update runs
    private final OcclusionGrid grid;
    // Read on netty threads, replaced if the solver fails
    private volatile VisibilitySolver solver;
    // Read on netty threads
    private volatile State state = State.HIDDEN;

    // Main thread only: the faces of the blocks changed since the last update started, ANDed per block
    private final Int2IntOpenHashMap pending = new Int2IntOpenHashMap();
    private CompletableFuture<IntArrayList> update; // The running or finished update, null if none
    private int generation; // Increased by fill and initialize, the results of updates started before are dropped
    private int updateGeneration;
    private final IntOpenHashSet uncoveredSurface = new IntOpenHashSet();

    private final Viewers viewers;
    // Concurrent as it is read on netty threads, keyed by entity id
    private final Map<Integer, Entity> entities = new ConcurrentHashMap<>();
    private final Set<REntity> rentities = ConcurrentHashMap.newKeySet();

    /**
     * @param groundVisible whether the bottom layer of the region is uncovered (if the region does not reach the ground)
     * @param obfuscation   the techhider applied to the hull, the blocks it hides occlude as they are replaced by an occluding block
     * @param solverType    which {@link VisibilitySolver} decides which blocks are visible
     * @param viewers       which players may see the hull contents, a new instance for every hull
     */
    public Hull(Plugin plugin, World world, HullRegion region, boolean groundVisible, ObfuscationConfig obfuscation, SolverType solverType, Viewers viewers) {
        this.plugin = plugin;
        this.world = world;
        this.region = region;
        this.groundVisible = groundVisible;
        this.occlusion = new OcclusionModel(obfuscation);
        this.grid = new OcclusionGrid(region);
        this.solver = solverType.create(region, groundVisible);
        this.viewers = viewers;
    }

    public String getSolverName() {
        return solver.getClass().getSimpleName();
    }

    private boolean isVisible(int index) {
        return switch (state) {
            case HIDDEN -> false;
            case VISIBLE -> true;
            case SOLVED -> solver.isVisible(index);
        };
    }

    private boolean isVisible(Location location) {
        return isVisible(region.toIndex(location.getBlockX(), location.getBlockY(), location.getBlockZ()));
    }

    public boolean isBlockHidden(Player player, int x, int y, int z) {
        return region.contains(x, y, z) && !isViewer(player) && !isVisible(region.toIndex(x, y, z));
    }

    public boolean isEntityHidden(Player player, int entityId) {
        return player.getEntityId() != entityId && entities.containsKey(entityId) && !isViewer(player);
    }

    public boolean isViewer(Player player) {
        return player != null && viewers.isViewer(player);
    }

    /**
     * Adds the player to the {@link Viewers}, which decide whether the player may see the hull contents afterwards.
     */
    public void addViewer(Player player) {
        boolean wasViewer = isViewer(player);
        viewers.addViewer(player);
        updateEntities(player, wasViewer);
    }

    /**
     * Removes the player from the {@link Viewers}, which decide whether the player may see the hull contents afterwards.
     */
    public void removeViewer(Player player) {
        boolean wasViewer = isViewer(player);
        viewers.removeViewer(player);
        updateEntities(player, wasViewer);
    }

    private void updateEntities(Player player, boolean wasViewer) {
        if (isViewer(player)) {
            if (!wasViewer) {
                for (Entity entity : entities.values()) {
                    trackEntity(player, entity);
                }
            }
        } else {
            // Also hides the entities from players that joined after they were hidden
            for (Entity entity : entities.values()) {
                if (!player.equals(entity)) untrackEntity(player, entity);
            }
        }
        // techhider triggers block change sending
    }

    /**
     * Resets the player to the default viewer state, e.g. when leaving.
     */
    public void forgetViewer(Player player) {
        viewers.removeViewer(player);
    }

    public void checkEntity(Entity entity) {
        Location location = entity.getLocation();
        if (region.contains(location) && !isVisible(location)) {
            if (entities.put(entity.getEntityId(), entity) == null) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    if (!isViewer(player) && !player.equals(entity)) untrackEntity(player, entity);
                }
            }
        } else {
            if (entities.remove(entity.getEntityId()) != null) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    if (!isViewer(player) && !player.equals(entity)) trackEntity(player, entity);
                }
            }
        }
    }

    public void trackEntity(Player player, Entity entity) {
        if (entity instanceof Player) {
            TinyProtocol.instance.sendPacket(player, ProtocolWrapper.playerInfoPacketConstructor(ProtocolWrapper.PlayerInfoAction.REMOVE, new GameProfile(entity.getUniqueId(), entity.getName()), GameMode.CREATIVE));
        }

        player.showEntity(plugin, entity);
    }

    public void untrackEntity(Player player, Entity entity) {
        player.hideEntity(plugin, entity);

        if (entity instanceof Player) {
            TinyProtocol.instance.sendPacket(player, ProtocolWrapper.playerInfoPacketConstructor(ProtocolWrapper.PlayerInfoAction.ADD, new GameProfile(entity.getUniqueId(), entity.getName()), GameMode.CREATIVE));
        }
    }

    public void removeEntity(Entity entity) {
        entities.remove(entity.getEntityId());
    }

    public void checkREntity(REntity entity) {
        Location location = new Location(world, entity.getX(), entity.getY(), entity.getZ());
        if (region.contains(location) && !isVisible(location)) {
            if (rentities.add(entity)) entity.hide(true);
        } else {
            if (rentities.remove(entity)) entity.hide(false);
        }
    }

    public void removeREntity(REntity entity) {
        rentities.remove(entity);
    }

    /**
     * Shows all entities hidden by this hull again, used when the hull is removed.
     */
    public void reveal() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isViewer(player)) continue;

            for (Entity entity : entities.values()) {
                if (!player.equals(entity)) trackEntity(player, entity);
            }
        }
        entities.clear();

        for (REntity entity : rentities) {
            entity.hide(false);
        }
        rentities.clear();
    }

    /**
     * Resends the chunks of this hull the player has loaded, so they are encoded with the current visibility.
     */
    public void resendChunks(Player player) {
        if (player.getWorld() != world) return;

        region.forEachChunk((chunkX, chunkZ) -> {
            if (player.isChunkSent(Chunk.getChunkKey(chunkX, chunkZ))) {
                CraftbukkitWrapper.sendChunk(player, chunkX, chunkZ);
            }
        });
    }

    /** Frees the solver; the hull must not be used afterwards. */
    public void close() {
        awaitUpdate();
        solver.close();
    }

    /** Waits for any in-flight update so grid/solver are idle on the main thread; drops its result. */
    private void awaitUpdate() {
        if (update == null) return;

        try {
            update.join();
        } catch (RuntimeException e) {
            // Already logged by the update
        }
        update = null;
    }

    /**
     * Shows or hides everything until the next {@link #initialize()}, block changes are ignored meanwhile.
     */
    public void fill(boolean visible) {
        state = visible ? State.VISIBLE : State.HIDDEN;
        // A running update finishes on its own, initialize waits for it before touching the grid
        generation++;
        pending.clear();
        uncoveredSurface.clear();
    }

    /**
     * Reads the region from the world and solves which blocks are visible.
     */
    public void initialize() {
        awaitUpdate();
        generation++;
        pending.clear();
        uncoveredSurface.clear();

        long start = System.currentTimeMillis();
        grid.read(world, occlusion);
        try {
            solver.solve(grid, null);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, e, () -> "[HullHider] " + getSolverName() + " failed for " + region + ", using the RaySolver instead");
            // Solved before it is published, netty threads keep reading the old solver until then
            VisibilitySolver failed = solver;
            VisibilitySolver fallback = new RaySolver(region, groundVisible);
            fallback.solve(grid, null);
            solver = fallback;
            try {
                failed.close();
            } catch (RuntimeException | LinkageError closeError) {
                plugin.getLogger().log(Level.WARNING, closeError, () -> "[HullHider] could not free the failed solver");
            }
        }
        state = State.SOLVED;
        plugin.getLogger().log(Level.INFO, () -> "[HullHider] initialisation finished (" + getSolverName() + "): " + (System.currentTimeMillis() - start) + " ms, visible blocks: " + solver.visibleCount());
    }

    /** Queues face openings for the next {@link #onTickEnd()} update. */
    public void updateBlockVisibility(Block b, BlockData changedData) {
        if (state != State.SOLVED || !region.contains(b.getX(), b.getY(), b.getZ())) return;

        int faces = occlusion.faces(((CraftBlockData) changedData).getState());
        // Faces only open up, the hull never hides anything again
        if (faces == Faces.ALL) return;

        int id = region.toIndex(b.getX(), b.getY(), b.getZ());
        pending.put(id, pending.getOrDefault(id, Faces.ALL) & faces);
    }

    /**
     * Main-thread tick-end hook: sends blocks uncovered by the finished async update,
     * then launches the next update for any pending face openings.
     */
    public void onTickEnd() {
        if (update != null) {
            if (!update.isDone()) return;

            CompletableFuture<IntArrayList> finished = update;
            update = null;
            if (finished.isCompletedExceptionally()) {
                recover();
                return;
            }
            if (updateGeneration == generation) uncoveredSurface.addAll(finished.join());
        }
        sendUncoveredBlocks();

        if (state != State.SOLVED || pending.isEmpty()) return;

        int[] ids = pending.keySet().toIntArray();
        int[] faces = new int[ids.length];
        for (int i = 0; i < ids.length; i++) {
            faces[i] = pending.get(ids[i]);
        }
        pending.clear();

        VisibilitySolver updated = solver;
        updateGeneration = generation;
        update = CompletableFuture.supplyAsync(() -> {
            IntArrayList opened = new IntArrayList();
            for (int i = 0; i < ids.length; i++) {
                if (grid.open(ids[i], faces[i])) opened.add(ids[i]);
            }

            // The changed blocks themselves are uncovered as well if they become visible: their block change was already
            // sent obfuscated, as the solver lags behind the world
            IntArrayList uncovered = new IntArrayList();
            if (!opened.isEmpty()) updated.update(grid, opened.toIntArray(), uncovered::add);
            return uncovered;
        }, SOLVER_THREADS).whenComplete((uncovered, e) -> {
            if (e != null) plugin.getLogger().log(Level.SEVERE, e, () -> "[HullHider] " + updated.getClass().getSimpleName() + " update failed for " + region);
        });
    }

    /** Re-solves from scratch with {@link RaySolver} after an update failure. */
    private void recover() {
        if (state != State.SOLVED) return;

        if (solver instanceof RaySolver) {
            initialize();
        } else {
            awaitUpdate();
            generation++;
            pending.clear();
            uncoveredSurface.clear();

            long start = System.currentTimeMillis();
            grid.read(world, occlusion);
            // Solved before it is published, netty threads keep reading the old solver until then
            VisibilitySolver fallback = new RaySolver(region, groundVisible);
            fallback.solve(grid, null);
            VisibilitySolver failed = solver;
            solver = fallback;
            try {
                failed.close();
            } catch (RuntimeException | LinkageError closeError) {
                plugin.getLogger().log(Level.WARNING, closeError, () -> "[HullHider] could not free the failed solver");
            }
            state = State.SOLVED;
            plugin.getLogger().log(Level.INFO, () -> "[HullHider] recovery finished (" + getSolverName() + "): " + (System.currentTimeMillis() - start) + " ms, visible blocks: " + solver.visibleCount());
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!isViewer(player)) resendChunks(player);
        }
    }

    /**
     * Sends the blocks that became visible.
     */
    private void sendUncoveredBlocks() {
        if (uncoveredSurface.isEmpty()) return;

        Long2ObjectOpenHashMap<IntArrayList> sectionWise = new Long2ObjectOpenHashMap<>();
        uncoveredSurface.forEach(index -> sectionWise.computeIfAbsent(
                SectionPos.asLong(region.indexX(index) >> 4, region.indexY(index) >> 4, region.indexZ(index) >> 4),
                section -> new IntArrayList()
        ).add(index));
        uncoveredSurface.clear();

        for (IntArrayList changes : sectionWise.values()) {
            Object result;
            BlockState[] blockdata = new BlockState[changes.size()];
            for (int i = 0; i < blockdata.length; i++) {
                int change = changes.getInt(i);
                blockdata[i] = ((CraftBlockData) world.getBlockData(region.indexX(change), region.indexY(change), region.indexZ(change))).getState();
            }

            if (changes.size() > 1) {
                int first = changes.getInt(0);
                SectionPos section = SectionPos.of(region.indexX(first) >> 4, region.indexY(first) >> 4, region.indexZ(first) >> 4);

                short[] pos = new short[changes.size()];
                for (int i = 0; i < changes.size(); i++) {
                    int change = changes.getInt(i);
                    pos[i] = SectionPos.sectionRelativePos(new BlockPos(region.indexX(change), region.indexY(change), region.indexZ(change)));
                }

                result = new ClientboundSectionBlocksUpdatePacket(section, new Short2ObjectArrayMap<>(pos, blockdata, blockdata.length));
            } else {
                int change = changes.getInt(0);
                result = new ClientboundBlockUpdatePacket(new BlockPos(region.indexX(change), region.indexY(change), region.indexZ(change)), blockdata[0]);
            }
            Object packet = result;
            Bukkit.getOnlinePlayers().stream().filter(player -> !isViewer(player)).forEach(player -> TinyProtocol.instance.sendPacket(player, packet));
        }
    }
}
