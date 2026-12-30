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

package de.steamwar.bausystem.utils;

import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.bukkit.BukkitWorld;
import com.sk89q.worldedit.extension.input.InputParseException;
import com.sk89q.worldedit.extension.input.ParserContext;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockState;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.region.Point;
import de.steamwar.core.Core;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.scheduler.BukkitRunnable;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The blocks and block entities of a cuboid at one point in time.
 * <p>
 * It deliberately does not read the world through an EditSession: all EditSessions share FAWE's chunk cache, and an
 * async edit locks a chunk of it while waiting for the main thread to load that chunk. The main thread deadlocks when
 * it reads the same chunk in the meantime.
 */
public class RegionSnapshot {

    private static final int CHUNKS_PER_TICK = 4;

    @Getter
    private final LocalDateTime time = LocalDateTime.now();
    private final CuboidRegion region;
    private final List<ChunkSnapshot> chunks = new ArrayList<>();
    private final Map<BlockVector3, BaseBlock> blockEntities = new HashMap<>();

    /**
     * Has to be called on the main thread, chunks which are not loaded are loaded synchronously.
     */
    public RegionSnapshot(Point minPoint, Point maxPoint) {
        World world = Bukkit.getWorlds().get(0);
        BukkitWorld bukkitWorld = new BukkitWorld(world);
        // With the world the region gets limited to the height of it
        region = new CuboidRegion(bukkitWorld, minPoint.toBlockVector3(), maxPoint.toBlockVector3());

        // FAWE initializes its adapter on the first use, which is not thread safe
        adapt(Bukkit.createBlockData(Material.AIR));

        for (int chunkX = minPoint.getX() >> 4; chunkX <= maxPoint.getX() >> 4; chunkX++) {
            for (int chunkZ = minPoint.getZ() >> 4; chunkZ <= maxPoint.getZ() >> 4; chunkZ++) {
                Chunk chunk = world.getChunkAt(chunkX, chunkZ);
                chunks.add(chunk.getChunkSnapshot(false, false, false));
                for (org.bukkit.block.BlockState blockEntity : chunk.getTileEntities()) {
                    BlockVector3 position = BlockVector3.at(blockEntity.getX(), blockEntity.getY(), blockEntity.getZ());
                    if (region.contains(position)) {
                        blockEntities.put(position, bukkitWorld.getFullBlock(position));
                    }
                }
            }
        }
    }

    /**
     * Loads a few chunks per tick and completes the future on the main thread with a snapshot taken in a single tick
     * afterwards. Does nothing if the future is already completed.
     */
    public static void takeAsync(Point minPoint, Point maxPoint, CompletableFuture<RegionSnapshot> future) {
        World world = Bukkit.getWorlds().get(0);
        Deque<Chunk> loaded = new ArrayDeque<>();
        Deque<BlockVector2> unloaded = new ArrayDeque<>();
        for (int chunkX = minPoint.getX() >> 4; chunkX <= maxPoint.getX() >> 4; chunkX++) {
            for (int chunkZ = minPoint.getZ() >> 4; chunkZ <= maxPoint.getZ() >> 4; chunkZ++) {
                unloaded.add(BlockVector2.at(chunkX, chunkZ));
            }
        }

        new BukkitRunnable() {
            @Override
            public void run() {
                try {
                    // The snapshot was needed earlier
                    if (future.isDone()) unloaded.clear();
                    for (int i = 0; i < CHUNKS_PER_TICK && !unloaded.isEmpty(); i++) {
                        BlockVector2 position = unloaded.remove();
                        Chunk chunk = world.getChunkAt(position.getX(), position.getZ());
                        // Keeps the chunk loaded until the snapshot is taken
                        chunk.addPluginChunkTicket(BauSystem.getInstance());
                        loaded.add(chunk);
                    }
                    if (!unloaded.isEmpty()) return;
                    if (!future.isDone()) future.complete(new RegionSnapshot(minPoint, maxPoint));
                } catch (Throwable e) {
                    future.completeExceptionally(e);
                }
                cancel();
                loaded.forEach(chunk -> chunk.removePluginChunkTicket(BauSystem.getInstance()));
            }
        }.runTaskTimer(BauSystem.getInstance(), 0, 1);
    }

    /**
     * Can be called on any thread.
     */
    public Clipboard toClipboard(Point origin) throws WorldEditException {
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        Map<BlockData, BlockState> blockStates = new HashMap<>();
        BlockVector3 min = region.getMinimumPoint();
        BlockVector3 max = region.getMaximumPoint();
        for (ChunkSnapshot chunk : chunks) {
            int chunkX = chunk.getX() << 4;
            int chunkZ = chunk.getZ() << 4;
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = Math.max(min.getZ(), chunkZ); z <= Math.min(max.getZ(), chunkZ + 15); z++) {
                    for (int x = Math.max(min.getX(), chunkX); x <= Math.min(max.getX(), chunkX + 15); x++) {
                        clipboard.setBlock(BlockVector3.at(x, y, z), blockStates.computeIfAbsent(chunk.getBlockData(x & 15, y, z & 15), RegionSnapshot::adapt));
                    }
                }
            }
        }
        for (Map.Entry<BlockVector3, BaseBlock> blockEntity : blockEntities.entrySet()) {
            clipboard.setBlock(blockEntity.getKey(), blockEntity.getValue());
        }
        clipboard.setOrigin(origin.toBlockVector3());
        return clipboard;
    }

    private static BlockState adapt(BlockData blockData) {
        if (Core.getVersion() >= 18) return BukkitAdapter.adapt(blockData);

        // The cache of the BukkitAdapter is not thread safe without FAWE
        ParserContext context = new ParserContext();
        context.setRestricted(false);
        try {
            return WorldEdit.getInstance().getBlockFactory().parseFromInput(blockData.getAsString(), context).toImmutableState();
        } catch (InputParseException e) {
            throw new IllegalStateException("Unknown block " + blockData.getAsString(), e);
        }
    }
}
