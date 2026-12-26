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
package de.steamwar.fightsystem.ai.crew;

import de.steamwar.fightsystem.ai.nav.Stand;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * Straight part of the way of a bot.
 */
record PathLine(Vector from, Vector to) {

    /** Just above the floor */
    private static final double HEIGHT = 0.15;
    private static final double TOLERANCE = 1e-6;

    /**
     * @return as few lines as possible through all the places
     */
    static List<PathLine> of(List<Stand> way) {
        List<PathLine> lines = new ArrayList<>();
        for (int i = 1; i < way.size(); i++) {
            PathLine next = new PathLine(point(way.get(i - 1)), point(way.get(i)));
            if (next.length() < TOLERANCE) continue;

            PathLine last = lines.isEmpty() ? null : lines.getLast();
            if (last != null && last.direction().distanceSquared(next.direction()) < TOLERANCE) {
                lines.set(lines.size() - 1, new PathLine(last.from, next.to));
            } else {
                lines.add(next);
            }
        }
        return lines;
    }

    private static Vector point(Stand stand) {
        return new Vector(stand.centerX(), stand.feet() + HEIGHT, stand.centerZ());
    }

    double length() {
        return from.distance(to);
    }

    Vector direction() {
        return to.clone().subtract(from).normalize();
    }
}
