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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Follows the leading shell on its way to the impact and circles the impact afterwards.
 * The whole path is planned in advance: it never leaves the {@link Terrain#isClear(Vector) clear} space and prefers the side from which the explosions are visible.
 */
public class CameraPath {

    private static final double FOLLOW_DISTANCE = 12;
    private static final double FOLLOW_HEIGHT = 4;
    private static final double ORBIT_DEGREES_PER_TICK = 0.35;
    // The camera slows down from following the shell to circling the impact while the shell covers this distance
    private static final double BLEND_DISTANCE = 30;
    private static final double MIN_FLIGHT_DISTANCE = 15;
    private static final double SHELL_FOCUS = 0.7;
    // A shell passing the camera from behind only gets into focus once it is this far ahead
    private static final double FOCUS_DISTANCE = 15;

    private static final int DIRECTIONS = 12;
    private static final double[] ELEVATIONS = {15, 30, 50, 70, 85};
    private static final double MIN_DISTANCE = 18;
    private static final double MAX_DISTANCE = 120;
    private static final double DISTANCE_STEP = 4;

    private static final int MAX_SAMPLES = 6;
    private static final double RAY_STEP = 0.5;
    private static final double EXPLOSION_WEIGHT = 3;
    private static final double CRATER_WEIGHT = 1;
    // Only decides between views that show about the same
    private static final double ATTACKER_WEIGHT = 0.4;
    private static final double ELEVATION_WEIGHT = 0.4;
    private static final double DISTANCE_WEIGHT = 0.5;

    private final Impact impact;
    private final Vector center;
    private final Shell leader;
    private final TapeClock clock;
    private final Terrain terrain;
    private final int impactTick;
    private final List<Vector> explosions;
    private final List<Vector> crater;
    private final Vector[] positions;

    /**
     * @param crater   the blocks destroyed by the impact
     * @param overview where the camera is placed if there is no clear space around the impact
     */
    public CameraPath(Impact impact, Shell leader, TapeClock clock, List<Vector> crater, Terrain terrain, Vector overview) {
        this.impact = impact;
        this.center = impact.center();
        this.leader = leader;
        this.clock = clock;
        this.terrain = terrain;
        this.explosions = samples(impact.shells().stream().map(shell -> shell.getEnd().add(new Vector(0, 0.5, 0))).toList());
        this.crater = samples(crater);
        this.positions = new Vector[clock.duration()];

        int tick = 0;
        while (tick < positions.length - 1 && clock.tapeTick(tick) < impact.firstTick()) {
            tick++;
        }
        impactTick = tick;

        Vector outward = leader.at(clock.tapeTick(0)).subtract(center).setY(0);
        if (outward.lengthSquared() < MIN_FLIGHT_DISTANCE * MIN_FLIGHT_DISTANCE) {
            outward = overview.clone().subtract(center).setY(0);
        }
        outward = outward.lengthSquared() < 1 ? new Vector(1, 0, 0) : outward.normalize();

        View view = findView(outward);
        if (view == null) {
            Arrays.fill(positions, overview);
        } else {
            planOrbit(view);
            planFlight(view);
        }
    }

    private static List<Vector> samples(List<Vector> all) {
        int interval = Math.max(1, Math.ceilDiv(all.size(), MAX_SAMPLES));
        return Stream.iterate(0, index -> index < all.size(), index -> index + interval).map(all::get).toList();
    }

    /**
     * @param sceneTick the ticks since the start of the {@link TapeClock}
     */
    public Vector position(int sceneTick) {
        return positions[Math.clamp(sceneTick, 0, positions.length - 1)].clone();
    }

    public Vector target(int sceneTick) {
        Vector position = position(sceneTick);
        Vector shell = leader.at(clock.tapeTick(sceneTick));
        Vector forward = center.clone().subtract(position).normalize();
        double ahead = shell.clone().subtract(position).dot(forward);
        return center.clone().add(shell.subtract(center).multiply(SHELL_FOCUS * smooth(ahead / FOCUS_DISTANCE)));
    }

    private View findView(Vector outward) {
        View best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (double elevation : ELEVATIONS) {
            double radians = Math.toRadians(elevation);
            for (int i = 0; i < DIRECTIONS; i++) {
                Vector horizontal = outward.clone().rotateAroundY(2 * Math.PI * i / DIRECTIONS);
                Vector direction = horizontal.clone().multiply(Math.cos(radians)).setY(Math.sin(radians));
                View view = findDistance(direction);
                if (view == null) continue;

                double score = visibility(view)
                        + ATTACKER_WEIGHT * horizontal.dot(outward)
                        - ELEVATION_WEIGHT * Math.sin(radians)
                        - DISTANCE_WEIGHT * view.distance / MAX_DISTANCE;
                if (score > bestScore) {
                    best = view;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    /**
     * @return the closest view from this direction, preferably one that has enough space to circle the impact
     */
    private View findDistance(Vector direction) {
        View still = null;
        for (double distance = MIN_DISTANCE; distance <= MAX_DISTANCE; distance += DISTANCE_STEP) {
            View view = new View(direction, distance, 0);
            if (!terrain.isClear(orbit(view, impactTick))) continue;

            if (still == null) still = view;
            for (int turn : new int[]{1, -1}) {
                View circling = new View(direction, distance, turn);
                if (isOrbitClear(circling)) return circling;
            }
        }
        return still;
    }

    private Vector orbit(View view, int sceneTick) {
        double angle = Math.toRadians((sceneTick - impactTick) * ORBIT_DEGREES_PER_TICK) * view.turn;
        return view.direction.clone().rotateAroundY(angle).multiply(view.distance).add(center);
    }

    private boolean isOrbitClear(View view) {
        for (int tick = impactTick; tick < positions.length; tick++) {
            if (!terrain.isClear(orbit(view, tick))) return false;
        }
        return true;
    }

    private double visibility(View view) {
        Vector first = orbit(view, impactTick);
        Vector last = orbit(view, positions.length - 1);
        return EXPLOSION_WEIGHT * visibleShare(explosions, first, impact.firstTick() - 1)
                + CRATER_WEIGHT * visibleShare(crater, last, impact.lastTick());
    }

    private double visibleShare(List<Vector> points, Vector camera, int tapeTick) {
        if (points.isEmpty()) return 0;
        return (double) points.stream().filter(point -> isVisible(point, camera, tapeTick)).count() / points.size();
    }

    private boolean isVisible(Vector point, Vector camera, int tapeTick) {
        Vector ray = camera.clone().subtract(point);
        int steps = (int) (ray.length() / RAY_STEP);
        Vector step = ray.normalize().multiply(RAY_STEP);
        Vector position = point.clone();
        for (int i = 0; i < steps; i++) {
            position.add(step);
            // The block the point is in does not cover it
            boolean sameBlock = position.getBlockX() == point.getBlockX() && position.getBlockY() == point.getBlockY() && position.getBlockZ() == point.getBlockZ();
            if (!sameBlock && terrain.isOpaque(position.getBlockX(), position.getBlockY(), position.getBlockZ(), tapeTick)) return false;
        }
        return true;
    }

    private void planOrbit(View view) {
        for (int tick = impactTick; tick < positions.length; tick++) {
            positions[tick] = orbit(view, tick);
        }
    }

    /**
     * Planned backwards from the impact. As soon as the way is blocked, usually by the cannon itself, the camera waits there for the shell.
     */
    private void planFlight(View view) {
        Vector orbit = positions[impactTick];
        Vector offset = view.direction.clone().multiply(FOLLOW_DISTANCE).add(new Vector(0, FOLLOW_HEIGHT, 0));
        boolean blocked = false;
        for (int tick = impactTick - 1; tick >= 0; tick--) {
            Vector next = positions[tick + 1];
            if (!blocked) {
                Vector shell = leader.at(clock.tapeTick(tick));
                double share = smooth((shell.distance(center) - view.distance + FOLLOW_DISTANCE) / BLEND_DISTANCE);
                Vector position = blend(orbit, shell.add(offset), share);
                blocked = !isWayClear(terrain, position, next);
                if (!blocked) next = position;
            }
            positions[tick] = next;
        }
    }

    static boolean isWayClear(Terrain terrain, Vector from, Vector to) {
        int steps = Math.max(1, (int) Math.ceil(from.distance(to)));
        for (int i = 0; i <= steps; i++) {
            if (!terrain.isClear(blend(from, to, (double) i / steps))) return false;
        }
        return true;
    }

    static Vector blend(Vector from, Vector to, double share) {
        return from.clone().add(to.clone().subtract(from).multiply(share));
    }

    static double smooth(double value) {
        double clamped = Math.clamp(value, 0.0, 1.0);
        return clamped * clamped * (3 - 2 * clamped);
    }

    /**
     * @param turn 1 or -1 for the direction in which the camera circles the impact, 0 if it stands still
     */
    private record View(Vector direction, double distance, int turn) {
    }

    /**
     * What the camera has to avoid and what blocks its sight.
     */
    public interface Terrain {

        /**
         * @return whether the camera may be there
         */
        boolean isClear(Vector position);

        /**
         * @param tapeTick the time at which the block is looked at
         */
        boolean isOpaque(int x, int y, int z, int tapeTick);
    }
}
