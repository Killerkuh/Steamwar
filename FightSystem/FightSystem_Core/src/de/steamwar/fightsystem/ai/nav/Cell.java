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

package de.steamwar.fightsystem.ai.nav;

import org.bukkit.Location;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Position of a single block, either in the world or relative to the minimum corner of a schematic.
 */
public record Cell(int x, int y, int z) {

    public static Cell of(Location location) {
        return new Cell(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    public static Cell parse(String text) {
        String[] parts = text.trim().split("\\s*,\\s*");
        if (parts.length != 3) throw new IllegalArgumentException("Expected 'x,y,z' but got '" + text + "'");
        try {
            return new Cell(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Expected 'x,y,z' but got '" + text + "'", e);
        }
    }

    /**
     * @return all cells between two opposite corners
     */
    public static List<Cell> box(String corner, String otherCorner) {
        Cell a = parse(corner);
        Cell b = parse(otherCorner);
        List<Cell> cells = new ArrayList<>();
        for (int x = Math.min(a.x, b.x); x <= Math.max(a.x, b.x); x++) {
            for (int y = Math.min(a.y, b.y); y <= Math.max(a.y, b.y); y++) {
                for (int z = Math.min(a.z, b.z); z <= Math.max(a.z, b.z); z++) {
                    cells.add(new Cell(x, y, z));
                }
            }
        }
        return cells;
    }

    /**
     * @param corner where the minimum corner of the schematic ended up in the world
     * @param rotated whether the schematic was pasted turned by 180 degrees
     * @return where this position relative to the schematic is in the world
     */
    public Cell pasted(Cell corner, boolean rotated) {
        int sign = rotated ? -1 : 1;
        return new Cell(corner.x + sign * x, corner.y + y, corner.z + sign * z);
    }

    /**
     * @return the six cells sharing a side with this one
     */
    public Stream<Cell> neighbours() {
        return Stream.of(
                new Cell(x + 1, y, z), new Cell(x - 1, y, z),
                new Cell(x, y + 1, z), new Cell(x, y - 1, z),
                new Cell(x, y, z + 1), new Cell(x, y, z - 1)
        );
    }

    /**
     * @return the cell of the box which is the closest to this one
     */
    public Cell nearestIn(Cell lowest, Cell highest) {
        return new Cell(Math.clamp(x, lowest.x, highest.x), Math.clamp(y, lowest.y, highest.y), Math.clamp(z, lowest.z, highest.z));
    }

    public double distanceSquared(Cell other) {
        double dx = (double) x - other.x;
        double dy = (double) y - other.y;
        double dz = (double) z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }
}
