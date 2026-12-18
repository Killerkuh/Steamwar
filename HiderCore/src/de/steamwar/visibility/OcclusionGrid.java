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

package de.steamwar.visibility;

import de.steamwar.hullhider.HullRegion;
import lombok.Getter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

/**
 * Per-block {@link Faces} masks for a region, indexed by {@link HullRegion#toIndex(int, int, int)}.
 */
public final class OcclusionGrid {

    @Getter
    private final HullRegion region;
    private final byte[] faces;

    public OcclusionGrid(HullRegion region) {
        this.region = region;
        this.faces = new byte[region.volume()];
    }

    /** Reads all blocks from the world (main thread only). */
    public static OcclusionGrid read(World world, HullRegion region, OcclusionModel model) {
        OcclusionGrid grid = new OcclusionGrid(region);
        grid.read(world, model);
        return grid;
    }

    /** Rereads all blocks from the world (main thread only). */
    public void read(World world, OcclusionModel model) {
        ServerLevel level = ((CraftWorld) world).getHandle();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int[] index = {0};
        region.forEach((x, y, z) -> faces[index[0]++] = (byte) model.faces(level.getBlockState(pos.set(x, y, z))));
    }

    public int get(int index) {
        return faces[index];
    }

    public void set(int index, int faces) {
        this.faces[index] = (byte) faces;
    }

    /** Clears faces not set in {@code newFaces} (faces never re-close). Returns whether any opened. */
    public boolean open(int index, int newFaces) {
        int faces = this.faces[index] & newFaces;
        if (faces == this.faces[index]) return false;

        this.faces[index] = (byte) faces;
        return true;
    }

    /** Backing face array in index order (read-only for solvers). */
    public byte[] raw() {
        return faces;
    }
}
