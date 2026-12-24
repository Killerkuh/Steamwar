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
import de.steamwar.fightsystem.utils.Region;
import io.papermc.paper.math.BlockPosition;
import io.papermc.paper.math.Position;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The arena as it is shown during a scene. The regions of both teams are taboo for the camera, no matter how much of them is filled.
 */
public class ArenaTerrain implements CameraPath.Terrain {

    // The clients interpolate between the positions of the camera and therefore cut corners
    private static final int MARGIN = 3;

    private final Map<BlockPosition, BlockLoss> losses = new HashMap<>();

    /**
     * @param shownLosses the blocks that are shown again and destroyed during the scene, in chronological order
     */
    public ArenaTerrain(List<BlockLoss> shownLosses) {
        shownLosses.forEach(loss -> losses.putIfAbsent(Position.block(loss.x(), loss.y(), loss.z()), loss));
    }

    @Override
    public boolean isClear(Vector position) {
        if (!isInside(Config.PlayerRegion, position, -MARGIN)) return false;
        if (isInside(Config.BlueExtendRegion, position, MARGIN) || isInside(Config.RedExtendRegion, position, MARGIN)) return false;

        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (!stateAt(position.getBlockX() + x, position.getBlockY() + y, position.getBlockZ() + z, Integer.MIN_VALUE).isAir()) return false;
                }
            }
        }
        return true;
    }

    private static boolean isInside(Region region, Vector position, int margin) {
        return position.getX() >= region.getMinX() - margin && position.getX() <= region.getMaxX() + margin
                && position.getY() >= region.getMinY() - margin && position.getY() <= region.getMaxY() + margin
                && position.getZ() >= region.getMinZ() - margin && position.getZ() <= region.getMaxZ() + margin;
    }

    @Override
    public boolean isOpaque(int x, int y, int z, int tapeTick) {
        return stateAt(x, y, z, tapeTick).canOcclude();
    }

    private BlockState stateAt(int x, int y, int z, int tapeTick) {
        BlockLoss loss = losses.get(Position.block(x, y, z));
        if (loss != null && tapeTick < loss.tick()) return Block.stateById(loss.stateId());
        return ((CraftWorld) Config.world).getHandle().getBlockState(new BlockPos(x, y, z));
    }
}
