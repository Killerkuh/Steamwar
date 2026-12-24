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

package de.steamwar.velocitycore.crown;

import org.junit.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.Assert.*;

public class CrownLineTest {

    private static final int ANNA = 1;
    private static final int BEN = 2;
    private static final int CARL = 3;
    private static final Instant START = Instant.parse("2026-01-01T12:00:00Z");

    private final CrownLine line = new CrownLine();
    private int fights = 0;

    private CrownLine.Change fight(double day, int blue, int red, int winner) {
        return line.apply(new CrownFight(++fights, at(day), blue, red, winner));
    }

    private static Instant at(double day) {
        return START.plus(Duration.ofMinutes((long) (day * 24 * 60)));
    }

    @Test
    public void firstWinnerClaimsVacantCrown() {
        assertNull(fight(0, ANNA, BEN, 0));
        assertNull(line.current());

        CrownLine.Change change = fight(1, ANNA, BEN, BEN);
        assertEquals(CrownLine.ChangeType.CLAIMED, change.type());
        assertNull(change.previous());
        assertEquals(BEN, line.current().holder());
        assertEquals(0, line.current().predecessor());
        assertEquals(2, line.current().fight());
    }

    @Test
    public void beatingTheHolderTakesTheCrown() {
        fight(0, ANNA, BEN, ANNA);
        CrownLine.Change change = fight(3, CARL, ANNA, CARL);

        assertEquals(CrownLine.ChangeType.TAKEN, change.type());
        assertEquals(ANNA, change.previous().holder());
        assertEquals(Duration.ofDays(3), change.previous().duration(at(100)));
        assertEquals(CARL, line.current().holder());
        assertEquals(ANNA, line.current().predecessor());
        assertEquals(2, line.reigns().size());
    }

    @Test
    public void fightsWithoutTheHolderChangeNothing() {
        fight(0, ANNA, BEN, ANNA);
        Reign before = line.current();

        assertNull(fight(1, BEN, CARL, CARL));
        assertEquals(before, line.current());
    }

    @Test
    public void defencesCountOncePerChallengerAndDay() {
        fight(0, ANNA, BEN, ANNA);

        assertEquals(CrownLine.ChangeType.DEFENDED, fight(1, ANNA, BEN, ANNA).type());
        assertTrue(line.hasDefendedAgainst(BEN, at(1.5)));
        assertNull(fight(1.5, BEN, ANNA, ANNA));
        assertEquals(CrownLine.ChangeType.DEFENDED, fight(1.6, CARL, ANNA, ANNA).type());
        assertEquals(CrownLine.ChangeType.DEFENDED, fight(2, ANNA, BEN, ANNA).type());
        assertEquals(3, line.current().defences());
    }

    @Test
    public void uncountedDefenceCanStillLoseTheCrown() {
        fight(0, ANNA, BEN, ANNA);
        fight(1, ANNA, BEN, ANNA);

        assertEquals(CrownLine.ChangeType.TAKEN, fight(1.1, ANNA, BEN, BEN).type());
        assertFalse(line.hasDefendedAgainst(BEN, at(1.2)));
        assertEquals(0, line.current().defences());
    }

    @Test
    public void drawKeepsTheCrownWithoutDefence() {
        fight(0, ANNA, BEN, ANNA);

        assertNull(fight(20, ANNA, BEN, 0));
        assertEquals(0, line.current().defences());
        assertEquals(at(50), line.current().deadline());
    }

    @Test
    public void inactiveHolderLosesTheCrown() {
        fight(0, ANNA, BEN, ANNA);

        assertNull(line.expire(at(30)));
        assertEquals(at(30), line.expire(at(31)).end());
        assertNull(line.current());
        assertNull(line.expire(at(32)));
    }

    @Test
    public void expiryIsAppliedWhileReplayingOldFights() {
        fight(0, ANNA, BEN, ANNA);

        CrownLine.Change change = fight(90, BEN, CARL, CARL);
        assertEquals(CrownLine.ChangeType.CLAIMED, change.type());
        assertEquals(CARL, line.current().holder());
        assertEquals(at(30), line.reigns().get(0).end());
    }

    @Test
    public void overlappingFightsNeverGiveNegativeReigns() {
        fight(1, ANNA, BEN, ANNA);
        fight(0.9, ANNA, CARL, CARL);

        assertEquals(Duration.ZERO, line.reigns().get(0).duration(at(5)));
    }
}
