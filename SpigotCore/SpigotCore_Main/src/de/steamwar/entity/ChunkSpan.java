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

package de.steamwar.entity;

import org.bukkit.Location;

/**
 * The chunks an entity stretches over, for displays that are far larger than the chunk their origin is in.
 */
record ChunkSpan(int minX, int maxX, int minZ, int maxZ) {

    static ChunkSpan of(Location from, Location to) {
        return new ChunkSpan(
                toChunk(Math.min(from.getX(), to.getX())),
                toChunk(Math.max(from.getX(), to.getX())),
                toChunk(Math.min(from.getZ(), to.getZ())),
                toChunk(Math.max(from.getZ(), to.getZ()))
        );
    }

    private static int toChunk(double coordinate) {
        return Math.floorDiv((int) Math.floor(coordinate), 16);
    }

    /**
     * @return the larger of the distances on the x and z axis to the nearest chunk of this span
     */
    int distance(int chunkX, int chunkZ) {
        int distanceX = Math.max(0, Math.max(minX - chunkX, chunkX - maxX));
        int distanceZ = Math.max(0, Math.max(minZ - chunkZ, chunkZ - maxZ));
        return Math.max(distanceX, distanceZ);
    }
}
