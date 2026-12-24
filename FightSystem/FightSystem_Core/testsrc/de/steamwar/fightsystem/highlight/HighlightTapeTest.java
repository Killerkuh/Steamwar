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

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class HighlightTapeTest {

    // Blue: z < 0, red: z > 100
    private final HighlightTape tape = new HighlightTape((x, y, z) -> {
        if (z < 0) return Side.BLUE;
        return z > 100 ? Side.RED : Side.NONE;
    });
    private int nextId = 0;

    private void idle(int ticks) {
        for (int i = 0; i < ticks; i++) tape.tick();
    }

    /**
     * Flies with 5 blocks per tick and explodes in the last tick.
     */
    private void shoot(int x, int fromZ, int toZ, int blocks) {
        int id = nextId++;
        int step = Integer.signum(toZ - fromZ) * 5;
        tape.tick();
        tape.launch(id);
        tape.move(id, x, 50, fromZ);
        for (int z = fromZ + step; Math.abs(toZ - z) >= 5; z += step) {
            tape.tick();
            tape.move(id, x, 50, z);
        }
        tape.explode(id, x, 50, toZ);
        for (int i = 0; i < blocks; i++) {
            tape.removeBlock(x + i % 5, 48 + i / 25, toZ + i / 5 % 5, 1);
        }
    }

    @Test
    public void ranksImpactsByDestruction() {
        shoot(0, -10, 110, 30);
        idle(30);
        shoot(0, -10, 110, 90);
        idle(30);
        shoot(0, 110, -10, 60);
        idle(30);
        tape.finish(Side.NONE);

        assertEquals(List.of(90, 60, 30), tape.getBest(5).stream().map(Impact::blocks).toList());
        assertEquals(List.of(90, 60), tape.getBest(2).stream().map(Impact::blocks).toList());
        assertEquals(120, tape.getLostBlocks(Side.RED));
        assertEquals(60, tape.getLostBlocks(Side.BLUE));
        assertNull(tape.getDecisive());
    }

    @Test
    public void groupsSalvoButNotDistantImpacts() {
        shoot(0, 80, 110, 30);
        idle(5);
        shoot(3, 80, 110, 30);
        shoot(60, 80, 110, 40);
        tape.finish(Side.NONE);

        assertEquals(List.of(60, 40), tape.getBest(5).stream().map(Impact::blocks).toList());
        assertEquals(2, tape.getBest(1).getFirst().shells().size());
    }

    @Test
    public void ignoresSmallHitsAndUnrelatedBlocks() {
        shoot(0, -10, 110, HighlightTape.MIN_BLOCKS - 1);
        for (int i = 0; i < 100; i++) {
            tape.removeBlock(80 + i, 50, 110, 1);
        }
        idle(1);
        for (int i = 0; i < 100; i++) {
            tape.removeBlock(i, 50, 110, 1);
        }
        tape.finish(Side.RED);

        assertTrue(tape.getBest(5).isEmpty());
        assertEquals(HighlightTape.MIN_BLOCKS - 1, tape.getLosses().size());
    }

    @Test
    public void lastHitOnLoserIsDecisive() {
        shoot(0, -10, 110, 50);
        idle(200);
        shoot(0, -10, 110, 40);
        tape.finish(Side.RED);

        assertNotNull(tape.getDecisive());
        assertSame(tape.getDecisive(), tape.getBest(1).getFirst());
        assertEquals(40, tape.getDecisive().blocks());
    }

    @Test
    public void oldHitIsNotDecisive() {
        shoot(0, -10, 110, 50);
        idle(200);
        tape.finish(Side.RED);

        assertNull(tape.getDecisive());
        assertEquals(1, tape.getBest(5).size());
    }

    @Test
    public void detectsOwnGoalsAndCasualties() {
        shoot(0, -30, -10, 50);
        tape.casualty("Gunner", Side.BLUE);
        tape.casualty("Enemy", Side.RED);
        idle(30);
        shoot(0, -10, 110, 50);
        tape.finish(Side.NONE);

        List<Impact> best = tape.getBest(5);
        assertFalse(best.get(0).ownGoal());
        assertTrue(best.get(1).ownGoal());
        assertEquals(List.of("Gunner"), best.get(1).casualties());
        assertTrue(best.get(0).casualties().isEmpty());
    }

    @Test
    public void explosionAndLossesShareTheTick() {
        shoot(0, -10, 110, 50);
        tape.finish(Side.NONE);

        Impact impact = tape.getBest(1).getFirst();
        Shell shell = impact.shells().getFirst();
        assertEquals(impact.firstTick(), shell.getLastTick());
        assertEquals(impact.firstTick(), tape.getLosses().getFirst().tick());
        assertEquals(110, shell.getEnd().getZ(), 0.001);
        assertEquals(Side.BLUE, shell.getOrigin());
    }

    @Test
    public void explodesAtLastPositionInReplays() {
        tape.tick();
        tape.launch(1);
        tape.move(1, 0, 50, 110);
        tape.explode(1);
        for (int i = 0; i < 30; i++) tape.removeBlock(i % 5, 50, 110 + i / 5, 1);
        tape.explode(2);
        tape.finish(Side.NONE);

        assertEquals(30, tape.getBest(1).getFirst().blocks());
    }

    @Test
    public void ignoresEverythingAfterTheEnd() {
        tape.finish(Side.NONE);
        shoot(0, -10, 110, 50);
        idle(30);

        assertTrue(tape.getBest(5).isEmpty());
        assertTrue(tape.getLosses().isEmpty());
    }

    @Test
    public void keepsOnlyTheBestCandidates() {
        for (int i = 0; i < HighlightTape.MAX_CANDIDATES + 4; i++) {
            shoot(0, 80, 110, 30 + i);
            idle(30);
        }
        tape.finish(Side.NONE);

        assertEquals(HighlightTape.MAX_CANDIDATES, tape.getBest(100).size());
        assertEquals(30 + HighlightTape.MAX_CANDIDATES + 3, tape.getBest(1).getFirst().blocks());
    }
}
