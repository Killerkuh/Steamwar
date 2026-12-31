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

import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.bukkit.BukkitWorld;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.world.block.BaseBlock;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.region.Point;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;

import java.time.LocalDateTime;
import java.util.ArrayList;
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
        BukkitAdapter.adapt(Bukkit.createBlockData(Material.AIR));

        for (int chunkX = minPoint.getX() >> 4; chunkX <= maxPoint.getX() >> 4; chunkX++) {
            for (int chunkZ = minPoint.getZ() >> 4; chunkZ <= maxPoint.getZ() >> 4; chunkZ++) {
                Chunk chunk = world.getChunkAt(chunkX, chunkZ);
                chunks.add(chunk.getChunkSnapshot(false, false, false, false));
                for (BlockState blockEntity : chunk.getTileEntities(false)) {
                    BlockVector3 position = BlockVector3.at(blockEntity.getX(), blockEntity.getY(), blockEntity.getZ());
                    if (region.contains(position)) {
                        blockEntities.put(position, bukkitWorld.getFullBlock(position));
                    }
                }
            }
        }
    }

    /**
     * Loads the chunks without blocking the main thread and completes the future on it with a snapshot taken in a
     * single tick afterwards. Does nothing if the future is already completed.
     */
    public static void takeAsync(Point minPoint, Point maxPoint, CompletableFuture<RegionSnapshot> future) {
        Bukkit.getWorlds().get(0).getChunksAtAsync(minPoint.getX() >> 4, minPoint.getZ() >> 4, maxPoint.getX() >> 4, maxPoint.getZ() >> 4, false, () -> {
            // The snapshot was needed earlier or the server stops
            if (future.isDone() || !BauSystem.getInstance().isEnabled()) return;
            try {
                future.complete(new RegionSnapshot(minPoint, maxPoint));
            } catch (Throwable e) {
                future.completeExceptionally(e);
            }
        });
    }

    /**
     * Can be called on any thread.
     */
    public Clipboard toClipboard(Point origin) throws WorldEditException {
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        BlockVector3 min = region.getMinimumPoint();
        BlockVector3 max = region.getMaximumPoint();
        for (ChunkSnapshot chunk : chunks) {
            int chunkX = chunk.getX() << 4;
            int chunkZ = chunk.getZ() << 4;
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = Math.max(min.getZ(), chunkZ); z <= Math.min(max.getZ(), chunkZ + 15); z++) {
                    for (int x = Math.max(min.getX(), chunkX); x <= Math.min(max.getX(), chunkX + 15); x++) {
                        clipboard.setBlock(x, y, z, BukkitAdapter.adapt(chunk.getBlockData(x & 15, y, z & 15)));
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
}
