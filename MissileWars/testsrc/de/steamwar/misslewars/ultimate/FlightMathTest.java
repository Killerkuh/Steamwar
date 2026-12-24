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

import org.bukkit.util.Vector;
import org.junit.Test;

import static org.junit.Assert.*;

public class FlightMathTest {

    private static final double EPSILON = 1e-6;

    private static void assertVector(Vector expected, Vector actual) {
        assertEquals("Expected " + expected + " but was " + actual, 0, expected.distance(actual), EPSILON);
    }

    @Test
    public void steerReachesTargetWithinTurnRate() {
        Vector target = new Vector(0.05, 0, 1).normalize();
        assertVector(target, FlightMath.steer(new Vector(0, 0, 1), target, Math.toRadians(5)));
    }

    @Test
    public void steerTurnsByTurnRateTowardsTarget() {
        Vector result = FlightMath.steer(new Vector(0, 1, 0), new Vector(0, 0, 1), Math.toRadians(30));
        assertVector(new Vector(0, Math.cos(Math.toRadians(30)), Math.sin(Math.toRadians(30))), result);
    }

    @Test
    public void steerTurnsAroundForOppositeTargets() {
        for (Vector start : new Vector[]{new Vector(0, 0, 1), new Vector(0, 1, 0), new Vector(1, 0, 0)}) {
            Vector target = start.clone().multiply(-1);
            Vector direction = start.clone();
            for (int i = 0; i < 40; i++) {
                direction = FlightMath.steer(direction, target, Math.toRadians(4.5));
                assertEquals(1, direction.length(), EPSILON);
            }
            assertVector(target, direction);
        }
    }

    @Test
    public void approachStopsAtTarget() {
        assertEquals(0.5, FlightMath.approach(0.4, 1, 0.1), EPSILON);
        assertEquals(1, FlightMath.approach(0.95, 1, 0.1), EPSILON);
        assertEquals(1, FlightMath.approach(1.05, 1, 0.1), EPSILON);
    }

    @Test
    public void fastProjectileCrossingTheRocketHits() {
        // Before and after the tick the arrow is further away than the radius
        assertTrue(FlightMath.willCollide(new Vector(0, 0, 0), new Vector(0, 0, 1), new Vector(-2.5, 0, 0.5), new Vector(5, 0, 0), 1));
    }

    @Test
    public void projectileOutOfReachMisses() {
        assertFalse(FlightMath.willCollide(new Vector(0, 0, 0), new Vector(0, 0, 1), new Vector(-10, 0, 0), new Vector(3, 0, 0), 1));
        assertFalse(FlightMath.willCollide(new Vector(0, 0, 0), new Vector(0, 0, 1), new Vector(3, 0, 0), new Vector(3, 0, 0), 1));
        assertFalse(FlightMath.willCollide(new Vector(0, 0, 0), new Vector(0, 0, 1), new Vector(3, 0, 0), new Vector(0, 0, 1), 1));
    }

    @Test
    public void halvesWorkForBothOrientations() {
        assertTrue(FlightMath.isInHalf(-20, -60, 60));
        assertFalse(FlightMath.isInHalf(20, -60, 60));
        assertTrue(FlightMath.isInHalf(20, 60, -60));
        assertFalse(FlightMath.isInHalf(0, 60, -60));
    }

    @Test
    public void blocksNextToThePortalAreProtected() {
        assertTrue(FlightMath.isPortalProtected(60, 60));
        assertTrue(FlightMath.isPortalProtected(59, 60));
        assertTrue(FlightMath.isPortalProtected(-61, -60));
        assertFalse(FlightMath.isPortalProtected(58, 60));
    }
}
