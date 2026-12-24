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

package de.steamwar.display;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/**
 * The upright plane of a panel in the world.
 */
class PanelPlane {

    private static final double MAX_DISTANCE = 8;

    record Point(double x, double y) {
    }

    /**
     * The middle of the bottom of the panel.
     */
    private final Location bottom;
    /**
     * Points from the panel to the viewer.
     */
    private final Vector normal;
    /**
     * Points to the right as seen by the viewer.
     */
    private final Vector right;

    PanelPlane(Location bottom, Location viewer) {
        Vector toViewer = viewer.toVector().subtract(bottom.toVector()).setY(0);
        if (toViewer.lengthSquared() == 0) {
            throw new IllegalArgumentException("A panel directly above or below its viewer cannot face them");
        }
        this.bottom = bottom.clone().setDirection(toViewer);
        // Clients only know 256 directions, texts at the edge would be behind the background if it is turned differently
        this.bottom.setYaw(Math.round(this.bottom.getYaw() * 256 / 360) * 360 / 256F);
        this.normal = this.bottom.getDirection();
        this.right = new Vector(normal.getZ(), 0, -normal.getX());
    }

    /**
     * @return the point of the panel in the world, turned towards the viewer
     */
    Location at(double x, double y) {
        return bottom.clone().add(right.clone().multiply(x)).add(0, y, 0);
    }

    /**
     * @return the point of the plane that is looked at or null if it is too far away or only visible from behind
     */
    Point lookedAt(Location eye) {
        if (eye.getWorld() != bottom.getWorld()) return null;

        Vector look = eye.getDirection();
        double towardsPanel = -look.dot(normal);
        if (towardsPanel <= 0.01) return null;

        Vector toEye = eye.toVector().subtract(bottom.toVector());
        double distance = toEye.dot(normal) / towardsPanel;
        if (distance < 0 || distance > MAX_DISTANCE) return null;

        Vector hit = toEye.add(look.multiply(distance));
        return new Point(hit.dot(right), hit.getY());
    }
}
