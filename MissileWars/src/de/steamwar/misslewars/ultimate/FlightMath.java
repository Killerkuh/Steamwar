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


package de.steamwar.misslewars.ultimate;

import lombok.experimental.UtilityClass;
import org.bukkit.util.Vector;

@UtilityClass
public class FlightMath {

    /**
     * Distance to a portal in which nothing may break. Every block update on a portal ends the round.
     */
    private static final int PORTAL_PROTECTION = 2;

    /**
     * Turns a direction towards a target direction by at most the given angle.
     *
     * @param direction normalized current direction
     * @param target    normalized target direction
     * @param maxAngle  maximum turn in radians
     * @return the new normalized direction
     */
    public static Vector steer(Vector direction, Vector target, double maxAngle) {
        double angle = Math.acos(Math.clamp(direction.dot(target), -1, 1));
        if (angle <= maxAngle) return target.clone();

        // Part of the target which is orthogonal to the current direction
        Vector side = target.clone().subtract(direction.clone().multiply(direction.dot(target)));
        if (side.lengthSquared() < 1e-9) {
            // Target is exactly behind, every way around is equally long
            side = direction.getCrossProduct(new Vector(0, 1, 0));
            if (side.lengthSquared() < 1e-9) side = new Vector(1, 0, 0);
        }
        side.normalize();
        return direction.clone().multiply(Math.cos(maxAngle)).add(side.multiply(Math.sin(maxAngle))).normalize();
    }

    public static double approach(double value, double target, double step) {
        if (value < target) return Math.min(target, value + step);
        return Math.max(target, value - step);
    }

    /**
     * Checks whether two objects moving in a straight line come closer than the radius within the next tick.
     */
    public static boolean willCollide(Vector position, Vector velocity, Vector otherPosition, Vector otherVelocity, double radius) {
        Vector offset = otherPosition.clone().subtract(position);
        Vector relativeVelocity = otherVelocity.clone().subtract(velocity);
        double speedSquared = relativeVelocity.lengthSquared();
        double time = speedSquared == 0 ? 0 : Math.clamp(-offset.dot(relativeVelocity) / speedSquared, 0, 1);
        return offset.add(relativeVelocity.multiply(time)).lengthSquared() <= radius * radius;
    }

    public static boolean isInHalf(double z, int portalZ, int otherPortalZ) {
        return Math.abs(z - portalZ) < Math.abs(z - otherPortalZ);
    }

    public static boolean isPortalProtected(int z, int portalZ) {
        return Math.abs(z - portalZ) < PORTAL_PROTECTION;
    }
}
