/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.bausystem.features.tracer.rendering;

import de.steamwar.bausystem.features.tracer.TNTPoint;
import lombok.experimental.UtilityClass;
import org.bukkit.Location;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * Reconstructs the way a tnt moved between two ticks
 */
@UtilityClass
public class TracePath {

    /**
     * Movements shorter than this are not visible and therefore not rendered
     */
    private static final double MIN_SEGMENT_LENGTH = 1.0 / 1024.0;

    /**
     * Entities do not move diagonally, they are moved along one axis after the other: First y, then the
     * horizontal axis with the higher velocity and the other horizontal axis last.
     *
     * @param from the record the movement starts at
     * @param to   the record of the same tnt following {@code from}
     * @return the start, both corners and the end of the movement, neighbours only differ on one axis
     */
    public List<Location> getCorners(TNTPoint from, TNTPoint to) {
        Location start = from.getLocation().clone();
        Location end = to.getLocation().clone();
        Vector delta = end.toVector().subtract(start.toVector());

        // Before the first explosion the actual movement is used instead of the recorded velocity
        Vector velocity = from.isAfterFirstExplosion() ? from.getVelocity() : delta;
        boolean xFirst = Math.abs(velocity.getX()) >= Math.abs(velocity.getZ());

        // Coordinates are copied instead of adding the delta, as neighbours need to be exactly equal on the other axes
        Location first = start.clone();
        first.setY(end.getY());
        Location second = first.clone();
        if (xFirst) {
            second.setX(end.getX());
        } else {
            second.setZ(end.getZ());
        }
        return List.of(start, first, second, end);
    }

    public boolean isVisible(Location from, Location to) {
        return from.distanceSquared(to) >= MIN_SEGMENT_LENGTH * MIN_SEGMENT_LENGTH;
    }

    /**
     * Transformation of a block display at {@code from}, filling the space a tnt newly enters while moving to
     * {@code to}. The space already occupied at {@code from} is left out, so that consecutive segments touch
     * instead of overlapping, which would result in z-fighting.
     *
     * @param from start of the segment
     * @param to   end of the segment, only differs from {@code from} on one axis
     */
    public Transformation getSegmentTransform(Location from, Location to) {
        float size = TraceEntity.TNT_VISUAL_SCALE;
        float x = (float) (to.getX() - from.getX());
        float y = (float) (to.getY() - from.getY());
        float z = (float) (to.getZ() - from.getZ());

        Vector3f translation = new Vector3f(TraceEntity.TNT_VISUAL_OFFSET, 0.0F, TraceEntity.TNT_VISUAL_OFFSET)
                .add(sweepOffset(x, size), sweepOffset(y, size), sweepOffset(z, size));
        Vector3f scale = new Vector3f(sweepLength(x, size), sweepLength(y, size), sweepLength(z, size));
        return new Transformation(translation, new Quaternionf(0, 0, 0, 1), scale, new Quaternionf(0, 0, 0, 1));
    }

    private float sweepOffset(float delta, float size) {
        return delta > 0 ? size : delta;
    }

    private float sweepLength(float delta, float size) {
        return delta == 0 ? size : Math.abs(delta);
    }
}
