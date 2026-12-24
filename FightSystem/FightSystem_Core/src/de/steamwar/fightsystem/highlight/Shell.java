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

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import lombok.Getter;
import org.bukkit.util.Vector;

/**
 * The recorded flight of one primed TNT.
 */
public class Shell {

    private static final int COORDINATES = 3;

    private final FloatArrayList points = new FloatArrayList();
    @Getter
    private int firstTick;
    @Getter
    private Side origin = Side.NONE;

    void record(int tick, double x, double y, double z, Side side) {
        if (points.isEmpty()) {
            firstTick = tick;
            origin = side;
        } else if (tick <= getLastTick()) {
            points.size(Math.max(0, tick - firstTick) * COORDINATES);
        } else {
            Vector last = point(getLastTick() - firstTick);
            while (getLastTick() < tick - 1) {
                add(last.getX(), last.getY(), last.getZ());
            }
        }
        add(x, y, z);
    }

    private void add(double x, double y, double z) {
        points.add((float) x);
        points.add((float) y);
        points.add((float) z);
    }

    public boolean isEmpty() {
        return points.isEmpty();
    }

    public int getLastTick() {
        return firstTick + points.size() / COORDINATES - 1;
    }

    public Vector getStart() {
        return point(0);
    }

    public Vector getEnd() {
        return point(getLastTick() - firstTick);
    }

    /**
     * @return the interpolated position, clamped to the start and end of the flight
     */
    public Vector at(double tick) {
        double clamped = Math.clamp(tick, firstTick, getLastTick());
        int index = (int) Math.floor(clamped) - firstTick;
        Vector from = point(index);
        double fraction = clamped - Math.floor(clamped);
        if (fraction == 0) return from;
        return from.add(point(index + 1).subtract(from).multiply(fraction));
    }

    private Vector point(int index) {
        int offset = index * COORDINATES;
        return new Vector(points.getFloat(offset), points.getFloat(offset + 1), points.getFloat(offset + 2));
    }
}
