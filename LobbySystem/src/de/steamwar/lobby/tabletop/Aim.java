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

import java.util.random.RandomGenerator;

/**
 * Direction and strength of a shot.
 *
 * @param azimuth   angle to the side in radians, positive values are towards positive z
 * @param elevation angle above the ground in radians
 * @param power     strength from 0 to 1
 */
record Aim(double azimuth, double elevation, double power) {

    static final double GRAVITY = 0.08;
    static final double WIND_FORCE = 0.002;

    private static final double MIN_SPEED = 0.9;
    private static final double MAX_SPEED = 2.0;
    private static final double MAX_AZIMUTH = Math.toRadians(35);
    private static final double MIN_ELEVATION = Math.toRadians(5);
    private static final double MAX_ELEVATION = Math.toRadians(75);
    private static final double ELEVATION_STEP = Math.toRadians(2);

    Aim {
        azimuth = Math.clamp(azimuth, -MAX_AZIMUTH, MAX_AZIMUTH);
        elevation = Math.clamp(elevation, MIN_ELEVATION, MAX_ELEVATION);
        power = Math.clamp(power, 0.0, 1.0);
    }

    /**
     * @param forward 1 if the shot goes towards positive x, -1 otherwise
     */
    Vec direction(int forward) {
        double horizontal = Math.cos(elevation);
        return new Vec(Math.cos(azimuth) * horizontal * forward, Math.sin(elevation), Math.sin(azimuth) * horizontal);
    }

    Vec velocity(int forward) {
        return direction(forward).multiply(MIN_SPEED + (MAX_SPEED - MIN_SPEED) * power);
    }

    Aim withError(RandomGenerator random, double angleError, double powerError) {
        return new Aim(azimuth + random.nextGaussian() * angleError, elevation + random.nextGaussian() * angleError, power + random.nextGaussian() * powerError);
    }

    /**
     * Calculates how to hit the target with the given elevation or, if that is not possible, the next possible one.
     */
    static Aim at(Vec from, Vec target, double elevation, int wind) {
        double distance = Math.abs(target.x() - from.x());
        double height = target.y() - from.y();
        for (double angle = elevation; angle <= MAX_ELEVATION; angle += ELEVATION_STEP) {
            // The wind only pushes to the side, so the shot has to be aimed against the drift
            double lateral = target.z() - from.z();
            double speed = 0;
            for (int i = 0; i < 4; i++) {
                double path = Math.hypot(distance, lateral);
                double drop = path * Math.tan(angle) - height;
                if (drop <= 0) {
                    speed = Double.NaN;
                    break;
                }
                speed = path / Math.cos(angle) * Math.sqrt(GRAVITY / (2 * drop));
                double time = path / (speed * Math.cos(angle));
                lateral = target.z() - from.z() - 0.5 * wind * WIND_FORCE * time * time;
            }
            if (speed >= MIN_SPEED && speed <= MAX_SPEED) {
                return new Aim(Math.atan2(lateral, distance), angle, (speed - MIN_SPEED) / (MAX_SPEED - MIN_SPEED));
            }
        }
        return new Aim(0, elevation, 0.5);
    }
}
