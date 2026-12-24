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

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PlaybackTest {

    private static final Vector OVERVIEW = new Vector(0, 50, 60);

    @Test
    public void clockCoversTheTapeWithoutJumps() {
        TapeClock clock = new TapeClock(100, 140, 145);

        assertEquals(100, clock.tapeTick(0), 0.001);
        assertEquals(178, clock.tapeTick(clock.duration()), 0.001);
        for (int tick = 1; tick <= clock.duration(); tick++) {
            double step = clock.tapeTick(tick) - clock.tapeTick(tick - 1);
            assertTrue("Step " + step + " at " + tick, step > 0 && step <= 1);
        }
    }

    @Test
    public void clockStaysShort() {
        TapeClock clock = new TapeClock(0, 60, 121);

        assertTrue("Duration " + clock.duration(), clock.duration() <= 220);
    }

    @Test
    public void clockWorksWithoutFlight() {
        TapeClock clock = new TapeClock(99, 100, 100);

        assertEquals(99, clock.tapeTick(0), 0.001);
        assertTrue(clock.speed(0) < 0.2);
    }

    @Test
    public void cameraMovesSmoothlyAndStaysOnTheAttackersSide() {
        TapeClock clock = new TapeClock(5, 40, 42);
        CameraPath path = path(clock, new TestTerrain());

        assertSmooth(path, clock);
        for (int tick = 0; tick < clock.duration(); tick++) {
            assertTrue("Camera behind the target: " + path.position(tick), path.position(tick).getZ() < 120);
        }
    }

    @Test
    public void cameraNeverEntersTheRegionsOfTheTeams() {
        TapeClock clock = new TapeClock(5, 40, 42);
        TestTerrain terrain = new TestTerrain();
        terrain.forbidden.add(new BoundingBox(-40, 20, -40, 40, 80, 35));
        terrain.forbidden.add(new BoundingBox(-40, 20, 90, 40, 80, 160));
        CameraPath path = path(clock, terrain);

        assertSmooth(path, clock);
        assertTrue("Camera does not move: " + path.position(0), path.position(0).distance(path.position(clock.duration())) > 5);
        for (int tick = 1; tick < clock.duration(); tick++) {
            assertTrue("Camera in a region at " + path.position(tick), CameraPath.isWayClear(terrain, path.position(tick - 1), path.position(tick)));
        }
    }

    @Test
    public void cameraLooksAroundAShield() {
        TapeClock clock = new TapeClock(5, 40, 42);
        TestTerrain terrain = new TestTerrain();
        // Between the attacker and the explosion, open to the top and to the sides
        terrain.opaque.add(new BoundingBox(-8, 40, 115, 8, 60, 116));
        CameraPath path = path(clock, terrain);

        int impactTick = 0;
        while (clock.tapeTick(impactTick) < 40) {
            impactTick++;
        }
        Vector position = path.position(impactTick);
        Vector explosion = new Vector(0, 50.5, 120);
        Vector direction = position.clone().subtract(explosion);
        assertNull("Shield in front of " + position, terrain.opaque.getFirst().rayTrace(explosion, direction, direction.length()));
    }

    @Test
    public void cameraFallsBackToTheOverview() {
        TapeClock clock = new TapeClock(5, 40, 42);
        TestTerrain terrain = new TestTerrain();
        terrain.forbidden.add(new BoundingBox(-500, -500, -500, 500, 500, 500));

        assertEquals(OVERVIEW, path(clock, terrain).position(0));
        assertEquals(OVERVIEW, path(clock, terrain).position(clock.duration()));
    }

    @Test
    public void cameraHandlesImpactsWithoutFlight() {
        Shell shell = new Shell();
        shell.record(40, 0, 50, 120, Side.RED);
        Impact impact = new Impact(Side.RED, true, new Vector(0, 50, 120), List.of(shell), 40, 40, 100, List.of());
        TapeClock clock = new TapeClock(32, 40, 40);

        CameraPath path = new CameraPath(impact, shell, clock, List.of(), new TestTerrain(), OVERVIEW);
        assertSmooth(path, clock);
        assertTrue(path.position(0).getZ() < 120);
    }

    private static CameraPath path(TapeClock clock, CameraPath.Terrain terrain) {
        Shell shell = new Shell();
        for (int tick = 0; tick <= 40; tick++) {
            shell.record(tick, 0, 50, tick * 3, Side.BLUE);
        }
        Impact impact = new Impact(Side.RED, false, new Vector(0, 50, 120), List.of(shell), 40, 42, 100, List.of());
        return new CameraPath(impact, shell, clock, List.of(new Vector(0.5, 50.5, 121.5)), terrain, OVERVIEW);
    }

    private static void assertSmooth(CameraPath path, TapeClock clock) {
        for (int tick = 0; tick < clock.duration(); tick++) {
            Vector position = path.position(tick);
            Vector previous = path.position(tick - 1);
            assertTrue("Camera jumped to " + position + " from " + previous, position.distance(previous) < 3);

            Vector view = path.target(tick).subtract(position);
            Vector previousView = path.target(tick - 1).subtract(previous);
            assertTrue("Camera too close at " + position, view.length() > 5);
            assertTrue("Camera whips around at " + tick, Math.toDegrees(view.angle(previousView)) < 12);
        }
    }

    private static class TestTerrain implements CameraPath.Terrain {

        private final List<BoundingBox> forbidden = new ArrayList<>();
        private final List<BoundingBox> opaque = new ArrayList<>();

        @Override
        public boolean isClear(Vector position) {
            return forbidden.stream().noneMatch(box -> box.contains(position));
        }

        @Override
        public boolean isOpaque(int x, int y, int z, int tapeTick) {
            return opaque.stream().anyMatch(box -> box.contains(x + 0.5, y + 0.5, z + 0.5));
        }
    }
}
