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

import org.junit.Test;

import static org.junit.Assert.*;

public class AimTest {

    @Test
    public void calculatedAimHitsTheTarget() {
        for (int side = 0; side < 2; side++) {
            Placement enemy = new Placement(1 - side, 15, 11, 13);
            for (int wind = -4; wind <= 4; wind++) {
                for (int elevation = 30; elevation <= 55; elevation += 5) {
                    for (int x = 1; x < 15; x += 3) {
                        assertHits(side, enemy.toTable(x, 4, 10), Math.toRadians(elevation), wind);
                    }
                }
            }
        }
    }

    private static void assertHits(int side, Vec target, double elevation, int wind) {
        Vec cannon = Placement.cannon(side);
        Aim aim = Aim.at(cannon, target, elevation, wind);
        Shell shell = new Shell(cannon, aim.velocity(Placement.forward(side)));
        double[] closest = {Double.MAX_VALUE};
        for (int tick = 0; tick < 200; tick++) {
            shell.move(wind, position -> {
                closest[0] = Math.min(closest[0], position.add(target.multiply(-1)).length());
                return false;
            });
        }
        assertTrue("missed by " + closest[0] + " with " + aim + " and wind " + wind, closest[0] < 0.8);
    }

    @Test
    public void fullPowerCrossesTheTable() {
        Shell shell = new Shell(Placement.cannon(0), new Aim(0, Math.toRadians(45), 1).velocity(1));
        assertTrue(shell.position().x() < 20);
        for (int tick = 0; tick < 100 && !shell.move(0, position -> position.y() < 0); tick++) {
            assertTrue(tick < 99);
        }
        assertTrue(shell.position().x() > 48);
    }

    @Test
    public void placementIsReversibleAndFacesTheEnemy() {
        for (int side = 0; side < 2; side++) {
            Placement placement = new Placement(side, 9, 5, 7);
            Vec table = placement.toTable(2.5, 1.5, 6.5);
            Vec grid = placement.toGrid(table);
            assertEquals(2.5, grid.x(), 1e-9);
            assertEquals(1.5, grid.y(), 1e-9);
            assertEquals(6.5, grid.z(), 1e-9);

            double toEnemy = placement.toTable(0, 0, 7).x() - placement.toTable(0, 0, 0).x();
            assertEquals(Placement.forward(side) * 7, toEnemy, 1e-9);
            assertTrue(Placement.isOnTable(placement.toTable(0, 0, 0)));
            assertTrue(Placement.isOnTable(placement.toTable(9, 0, 7)));
        }
    }
}
