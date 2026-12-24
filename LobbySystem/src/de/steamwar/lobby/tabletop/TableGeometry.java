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

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.RDisplay;
import de.steamwar.lobby.LobbySystem;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Converts between voxels on the table and the world. Tables can stand in the four cardinal directions.
 */
class TableGeometry {

    static final double VOXEL = 0.125;
    static final int TABLE_HEIGHT = 4;

    private static final float VIEW_RANGE = 0.75f;
    private static final Display.Brightness BRIGHTNESS = new Display.Brightness(15, 15);

    private final Location center;
    private final int quarterTurns;

    /**
     * @param location center of the table on the floor, the table is aligned to its yaw
     */
    TableGeometry(Location location) {
        center = new Location(location.getWorld(), location.getX(), location.getY() + TABLE_HEIGHT * VOXEL, location.getZ());
        quarterTurns = Math.floorMod(Math.round(location.getYaw() / 90) + 1, 4);
    }

    Location toWorld(Vec point) {
        return center.clone().add(directionToWorld(new Vec(point.x() - Placement.TABLE_LENGTH / 2.0, point.y(), point.z() - Placement.TABLE_WIDTH / 2.0)).multiply(VOXEL));
    }

    Vector directionToWorld(Vec direction) {
        return rotate(direction.x(), direction.y(), direction.z(), quarterTurns);
    }

    Vector directionToTable(Vector direction) {
        return rotate(direction.getX(), direction.getY(), direction.getZ(), 4 - quarterTurns);
    }

    private static Vector rotate(double x, double y, double z, int quarterTurns) {
        return switch (quarterTurns % 4) {
            case 1 -> new Vector(-z, y, x);
            case 2 -> new Vector(-x, y, -z);
            case 3 -> new Vector(z, y, -x);
            default -> new Vector(x, y, z);
        };
    }

    /**
     * Shows a box between two opposite corners.
     */
    RBlockDisplay showBox(Vec corner1, Vec corner2, Material material) {
        Location location1 = toWorld(corner1);
        Location location2 = toWorld(corner2);
        Vector min = Vector.getMinimum(location1.toVector(), location2.toVector());
        Vector size = Vector.getMaximum(location1.toVector(), location2.toVector()).subtract(min);
        return showBlock(min.toLocation(center.getWorld()), material, new Transformation(new Vector3f(), new Quaternionf(), size.toVector3f(), new Quaternionf()), 0);
    }

    /**
     * Shows a small block with the given edge length in voxels, which moves smoothly.
     */
    RBlockDisplay showMovingBlock(Vec position, double size, Material material) {
        float scale = (float) (size * VOXEL);
        return showBlock(toWorld(position), material, new Transformation(new Vector3f(-scale / 2), new Quaternionf(), new Vector3f(scale), new Quaternionf()), 1);
    }

    RBlockDisplay showBlock(Location location, Material material, Transformation transformation, int interpolationDuration) {
        RBlockDisplay display = new RBlockDisplay(LobbySystem.getEntityServer(false), location);
        // Hidden entities do not send a packet for every single change
        display.hide(true);
        display.setBlock(material.createBlockData());
        display.setTransform(transformation);
        display.setInterpolationDuration(interpolationDuration);
        setup(display);
        display.hide(false);
        return display;
    }

    static void setup(RDisplay display) {
        display.setBrightness(BRIGHTNESS);
        display.setViewRange(VIEW_RANGE);
    }
}
