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

/**
 * Follows the leading shell on its way to the impact and circles the impact afterwards.
 */
public class CameraPath {

    private static final double FOLLOW_DISTANCE = 12;
    private static final double FOLLOW_HEIGHT = 4;
    private static final double ORBIT_DISTANCE = 26;
    private static final double ORBIT_HEIGHT = 8;
    private static final double ORBIT_DEGREES_PER_TICK = 0.35;
    // The camera slows down from following the shell to circling the impact while the shell covers this distance
    private static final double BLEND_DISTANCE = 30;
    private static final double MIN_FLIGHT_DISTANCE = 15;
    private static final double SHELL_FOCUS = 0.7;

    private final Vector center;
    private final Shell leader;
    private final int startTick;
    private final Vector outward;
    private final boolean clockwise;

    /**
     * @param arenaCenter where the camera is placed if there is no shell to follow
     */
    public CameraPath(Impact impact, Shell leader, int startTick, Vector arenaCenter, boolean clockwise) {
        this.center = impact.center();
        this.leader = leader;
        this.startTick = startTick;
        this.clockwise = clockwise;

        Vector direction = leader.at(startTick).subtract(center).setY(0);
        if (direction.lengthSquared() < MIN_FLIGHT_DISTANCE * MIN_FLIGHT_DISTANCE) {
            direction = arenaCenter.clone().subtract(center).setY(0);
        }
        this.outward = direction.lengthSquared() < 1 ? new Vector(1, 0, 0) : direction.normalize();
    }

    /**
     * @param orbitTicks how long the camera is already circling the impact
     */
    public Vector position(double tapeTick, int orbitTicks) {
        double angle = Math.toRadians(orbitTicks * ORBIT_DEGREES_PER_TICK) * (clockwise ? -1 : 1);
        Vector orbit = outward.clone().rotateAroundY(angle).multiply(ORBIT_DISTANCE).setY(ORBIT_HEIGHT).add(center);

        Vector shell = shell(tapeTick);
        double share = smooth((shell.distance(center) - ORBIT_DISTANCE + FOLLOW_DISTANCE) / BLEND_DISTANCE);
        Vector follow = outward.clone().multiply(FOLLOW_DISTANCE).setY(FOLLOW_HEIGHT).add(shell);
        return orbit.add(follow.subtract(orbit).multiply(share));
    }

    public Vector target(double tapeTick) {
        return center.clone().add(shell(tapeTick).subtract(center).multiply(SHELL_FOCUS));
    }

    private Vector shell(double tapeTick) {
        return leader.at(Math.max(startTick, tapeTick));
    }

    static double smooth(double value) {
        double clamped = Math.clamp(value, 0.0, 1.0);
        return clamped * clamped * (3 - 2 * clamped);
    }
}
