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

import org.bukkit.util.Vector;

import java.util.List;

/**
 * A group of explosions close to each other in space and time, usually one shot of a cannon.
 *
 * @param victim    the side that was hit
 * @param ownGoal   whether the TNT came from the victim itself
 * @param shells    the TNT that exploded, each flight ends with its explosion
 * @param firstTick the tick of the first explosion
 * @param lastTick  the tick of the last explosion
 * @param casualties the names of the players that died
 */
public record Impact(Side victim, boolean ownGoal, Vector center, List<Shell> shells, int firstTick, int lastTick, int blocks, List<String> casualties) {

    private static final double CASUALTY_SCORE = 40;
    private static final double OWN_GOAL_FACTOR = 0.5;

    public double score() {
        return (blocks + casualties.size() * CASUALTY_SCORE) * (ownGoal ? OWN_GOAL_FACTOR : 1);
    }
}
