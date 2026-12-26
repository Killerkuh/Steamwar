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

import java.util.*;

/**
 * Block position relative to the minimum corner of the schematic.
 */
public record Position(int x, int y, int z) implements Comparable<Position> {

    private static final Comparator<Position> ORDER = Comparator.comparingInt(Position::x).thenComparingInt(Position::y).thenComparingInt(Position::z);

    public static Position parse(String text) {
        String[] parts = text.split(",");
        if (parts.length != 3) throw new IllegalArgumentException("Expected 'x,y,z' but got '" + text + "'");
        return new Position(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
    }

    /**
     * Combines blocks to as few boxes as possible without adding any others.
     *
     * @return the minimum and maximum corner of every box in order, twice the same for single blocks
     */
    public static List<Position[]> boxes(Collection<Position> positions) {
        List<Position[]> best = null;
        // How many are needed depends on the corner where it begins
        for (int corner = 0; corner < 8 && (best == null || best.size() > 1); corner++) {
            int dx = (corner & 1) == 0 ? 1 : -1;
            int dy = (corner & 2) == 0 ? 1 : -1;
            int dz = (corner & 4) == 0 ? 1 : -1;
            List<Position[]> boxes = boxesFromMinimum(positions.stream().map(position -> position.mirror(dx, dy, dz)).toList());
            if (best != null && boxes.size() >= best.size()) continue;

            best = boxes.stream()
                    .map(box -> new Position[]{box[0].mirror(dx, dy, dz), box[1].mirror(dx, dy, dz)})
                    .map(box -> new Position[]{min(box[0], box[1]), max(box[0], box[1])})
                    .sorted(Comparator.comparing(box -> box[0]))
                    .toList();
        }
        return best;
    }

    private Position mirror(int dx, int dy, int dz) {
        return new Position(x * dx, y * dy, z * dz);
    }

    private static Position min(Position a, Position b) {
        return new Position(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z));
    }

    private static Position max(Position a, Position b) {
        return new Position(Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(a.z, b.z));
    }

    private static List<Position[]> boxesFromMinimum(Collection<Position> positions) {
        List<Position[]> boxes = new ArrayList<>();
        TreeSet<Position> remaining = new TreeSet<>(positions);
        while (!remaining.isEmpty()) {
            Position first = remaining.first();
            Position last = first.largestBox(remaining);
            box(first, last).forEach(remaining::remove);
            boxes.add(new Position[]{first, last});
        }
        return boxes;
    }

    /**
     * @return the other corner of the largest box which begins here
     */
    private Position largestBox(Set<Position> positions) {
        Position largest = this;
        int volume = 0;
        int maxY = Integer.MAX_VALUE;
        for (int toX = x; positions.contains(new Position(toX, y, z)); toX++) {
            int maxZ = Integer.MAX_VALUE;
            int toY = y;
            for (; toY <= maxY && positions.contains(new Position(toX, toY, z)); toY++) {
                maxZ = Math.min(maxZ, depth(positions, toX, toY));
                int size = (toX - x + 1) * (toY - y + 1) * (maxZ - z + 1);
                if (size > volume) {
                    volume = size;
                    largest = new Position(toX, toY, maxZ);
                }
            }
            maxY = toY - 1;
        }
        return largest;
    }

    /**
     * @return how far the blocks reach, for all columns up to the given one
     */
    private int depth(Set<Position> positions, int toX, int toY) {
        int toZ = z;
        while (true) {
            for (int column = x; column <= toX; column++) {
                if (!positions.contains(new Position(column, toY, toZ + 1))) return toZ;
            }
            toZ++;
        }
    }

    /**
     * @return all positions between two opposite corners
     */
    public static List<Position> box(Position corner, Position otherCorner) {
        Position from = min(corner, otherCorner);
        Position to = max(corner, otherCorner);
        List<Position> positions = new ArrayList<>();
        for (int x = from.x; x <= to.x; x++) {
            for (int y = from.y; y <= to.y; y++) {
                for (int z = from.z; z <= to.z; z++) {
                    positions.add(new Position(x, y, z));
                }
            }
        }
        return positions;
    }

    public double distanceSquared(double x, double y, double z) {
        return (this.x - x) * (this.x - x) + (this.y - y) * (this.y - y) + (this.z - z) * (this.z - z);
    }

    @Override
    public int compareTo(Position other) {
        return ORDER.compare(this, other);
    }

    @Override
    public String toString() {
        return x + "," + y + "," + z;
    }
}
