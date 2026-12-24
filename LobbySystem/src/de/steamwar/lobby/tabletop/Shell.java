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

package de.steamwar.lobby.tabletop;

import java.util.function.Predicate;

/**
 * A flying shot.
 */
class Shell {

    private static final double STEP_LENGTH = 0.4;

    private Vec position;
    private Vec velocity;

    Shell(Vec position, Vec velocity) {
        this.position = position;
        this.velocity = velocity;
    }

    Vec position() {
        return position;
    }

    /**
     * Moves the shell by one tick in steps small enough to not skip a voxel.
     *
     * @return whether the shell hit something, it stays where the hit happened
     */
    boolean move(int wind, Predicate<Vec> isHit) {
        int steps = (int) Math.ceil(velocity.length() / STEP_LENGTH);
        Vec acceleration = new Vec(0, -Aim.GRAVITY, wind * Aim.WIND_FORCE);
        Vec average = velocity.add(acceleration.multiply(0.5));
        velocity = velocity.add(acceleration);
        for (int i = 0; i < steps; i++) {
            position = position.add(average.multiply(1.0 / steps));
            if (isHit.test(position)) return true;
        }
        return false;
    }
}
