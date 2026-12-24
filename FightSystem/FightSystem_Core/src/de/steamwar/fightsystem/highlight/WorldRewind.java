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

package de.steamwar.fightsystem.highlight;

import de.steamwar.fightsystem.Config;
import io.papermc.paper.math.BlockPosition;
import io.papermc.paper.math.Position;
import lombok.Getter;
import net.minecraft.world.level.block.Block;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

/**
 * Shows the surroundings of an impact in the state of an earlier tick, only to the clients of the audience.
 * The block changes pass the TechHider like every other block change.
 */
public class WorldRewind {

    private static final int RADIUS = 48;
    private static final int BLOCKS_PER_TICK = 4096;
    private static final BlockData AIR = Material.AIR.createBlockData();

    @Getter
    private final List<BlockLoss> losses;
    private final Map<BlockPosition, BlockData> shown = new HashMap<>();
    private final Queue<Map.Entry<BlockPosition, BlockData>> pending = new ArrayDeque<>();
    private int nextLoss = 0;
    private boolean restoring = false;

    public WorldRewind(List<BlockLoss> allLosses, Vector center, int startTick) {
        losses = allLosses.stream()
                .filter(loss -> loss.tick() >= startTick)
                .filter(loss -> Math.abs(loss.x() - center.getX()) <= RADIUS && Math.abs(loss.y() - center.getY()) <= RADIUS && Math.abs(loss.z() - center.getZ()) <= RADIUS)
                .toList();

        Map<BlockPosition, BlockData> rewound = new LinkedHashMap<>();
        for (BlockLoss loss : losses) {
            rewound.computeIfAbsent(position(loss), position -> blockData(loss));
        }
        pending.addAll(rewound.entrySet());
    }

    public static BlockData blockData(BlockLoss loss) {
        return CraftBlockData.fromData(Block.stateById(loss.stateId()));
    }

    private static BlockPosition position(BlockLoss loss) {
        return Position.block(loss.x(), loss.y(), loss.z());
    }

    /**
     * Sends the next part of the outstanding changes.
     *
     * @return whether everything is sent
     */
    public boolean advance(Collection<Player> audience) {
        Map<BlockPosition, BlockData> changes = new HashMap<>();
        while (!pending.isEmpty() && changes.size() < BLOCKS_PER_TICK) {
            Map.Entry<BlockPosition, BlockData> change = pending.poll();
            changes.put(change.getKey(), change.getValue());
        }
        send(audience, changes);
        if (restoring) {
            shown.keySet().removeAll(changes.keySet());
        } else {
            shown.putAll(changes);
        }
        return pending.isEmpty();
    }

    /**
     * Destroys everything that was destroyed up to the tick.
     */
    public List<BlockLoss> destroyUntil(double tick, Collection<Player> audience) {
        int first = nextLoss;
        Map<BlockPosition, BlockData> changes = new HashMap<>();
        while (nextLoss < losses.size() && losses.get(nextLoss).tick() <= tick) {
            changes.put(position(losses.get(nextLoss)), AIR);
            nextLoss++;
        }
        send(audience, changes);
        shown.putAll(changes);
        return losses.subList(first, nextLoss);
    }

    /**
     * Starts to replace the shown blocks with the real ones, continued by {@link #advance(Collection)}.
     */
    public void restore() {
        restoring = true;
        pending.clear();
        pending.addAll(realBlocks().entrySet());
    }

    public void join(Player player) {
        send(List.of(player), shown);
    }

    public void leave(Player player) {
        send(List.of(player), realBlocks());
    }

    private Map<BlockPosition, BlockData> realBlocks() {
        Map<BlockPosition, BlockData> real = new HashMap<>();
        for (BlockPosition position : shown.keySet()) {
            real.put(position, Config.world.getBlockData(position.blockX(), position.blockY(), position.blockZ()));
        }
        return real;
    }

    private static void send(Collection<Player> audience, Map<BlockPosition, BlockData> changes) {
        if (changes.isEmpty()) return;
        audience.forEach(player -> player.sendMultiBlockChange(changes));
    }
}
