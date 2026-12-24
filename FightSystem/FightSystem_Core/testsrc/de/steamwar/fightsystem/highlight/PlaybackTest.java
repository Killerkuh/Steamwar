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
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlaybackTest {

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
        Shell shell = new Shell();
        for (int tick = 0; tick <= 40; tick++) {
            shell.record(tick, 0, 50, tick * 3, Side.BLUE);
        }
        Impact impact = new Impact(Side.RED, false, new Vector(0, 50, 120), List.of(shell), 40, 42, 100, List.of());
        CameraPath path = new CameraPath(impact, shell, 5, new Vector(0, 50, 60), false);
        TapeClock clock = new TapeClock(5, 40, 42);

        Vector previous = path.position(5, 0);
        int orbit = 0;
        for (int tick = 0; tick < clock.duration(); tick++) {
            double tapeTick = clock.tapeTick(tick);
            if (tapeTick >= 40) orbit++;
            Vector position = path.position(tapeTick, orbit);

            assertTrue("Camera jumped to " + position + " from " + previous, position.distance(previous) < 3);
            assertTrue("Camera inside of the target: " + position, position.getZ() < 120);
            assertTrue(position.distance(path.target(tapeTick)) > 5);
            previous = position;
        }
    }

    @Test
    public void cameraHandlesImpactsWithoutFlight() {
        Shell shell = new Shell();
        shell.record(40, 0, 50, 120, Side.RED);
        Impact impact = new Impact(Side.RED, true, new Vector(0, 50, 120), List.of(shell), 40, 40, 100, List.of());

        Vector position = new CameraPath(impact, shell, 32, new Vector(0, 50, 60), true).position(32, 0);
        assertEquals(94, position.getZ(), 0.001);

        position = new CameraPath(impact, shell, 32, new Vector(0, 50, 120), true).position(32, 0);
        assertEquals(26, position.getX(), 0.001);
    }
}
