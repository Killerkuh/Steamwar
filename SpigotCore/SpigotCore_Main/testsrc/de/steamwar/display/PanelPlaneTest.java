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
import org.junit.Test;

import static org.junit.Assert.*;

public class PanelPlaneTest {

    private static final double EPSILON = 1e-5;

    private static Location lookingAt(Location eye, Location target) {
        return eye.clone().setDirection(target.toVector().subtract(eye.toVector()));
    }

    @Test
    public void lookingAtPointsOfThePanelFindsThem() {
        Location bottom = new Location(null, 100.3, 64.2, -50.7);
        for (int degrees = 0; degrees < 360; degrees += 7) {
            Vector toViewer = new Vector(2.8, 0, 0).rotateAroundY(Math.toRadians(degrees));
            Location viewer = bottom.clone().add(toViewer);
            PanelPlane plane = new PanelPlane(bottom, viewer);
            assertEquals("Clients only know 256 directions", 0, plane.at(0, 0).getYaw() * 256 / 360 % 1, 0);
            Location eye = viewer.clone().add(0.4, 1.62, -0.3);

            for (double x = -1; x <= 1; x += 0.25) {
                for (double y = 0; y <= 2; y += 0.25) {
                    PanelPlane.Point point = plane.lookedAt(lookingAt(eye, plane.at(x, y)));
                    assertNotNull(point);
                    assertEquals(x, point.x(), EPSILON);
                    assertEquals(y, point.y(), EPSILON);
                }
            }
        }
    }

    @Test
    public void rightIsRightOfTheViewer() {
        // Looking south, west is to the right
        Location viewer = new Location(null, 0, 0, 0, 0, 0);
        PanelPlane plane = new PanelPlane(new Location(null, 0, 0, 3), viewer);

        assertEquals(-1, plane.at(1, 0).getX(), EPSILON);
        assertEquals(3, plane.at(1, 0).getZ(), EPSILON);
        assertEquals(180, Math.abs(plane.at(0, 0).getYaw()), EPSILON);
    }

    @Test
    public void onlyTheFrontInReachCanBeLookedAt() {
        Location bottom = new Location(null, 0, 0, 0);
        PanelPlane plane = new PanelPlane(bottom, new Location(null, 0, 0, 3));

        assertNotNull(plane.lookedAt(lookingAt(new Location(null, 0, 0, 7.9), bottom)));
        assertNull(plane.lookedAt(lookingAt(new Location(null, 0, 0, 8.1), bottom)));
        assertNull(plane.lookedAt(lookingAt(new Location(null, 0, 0, -3), bottom)));
        assertNull(plane.lookedAt(new Location(null, 0, 0, 3, 0, 0)));
        assertNull(plane.lookedAt(new Location(null, 0, 0, 3, 90, 0)));
    }

    @Test(expected = IllegalArgumentException.class)
    public void panelNeedsDirectionToTheViewer() {
        new PanelPlane(new Location(null, 0, 2, 0), new Location(null, 0, 0, 0));
    }
}
