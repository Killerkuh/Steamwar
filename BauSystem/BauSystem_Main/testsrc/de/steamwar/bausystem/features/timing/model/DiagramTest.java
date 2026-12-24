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

package de.steamwar.bausystem.features.timing.model;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class DiagramTest {

    /**
     * @param cells '.' for rest, '#' for switched and 'x' for fired
     */
    private static Track track(String cells) {
        Track track = new Track();
        for (char cell : cells.toCharArray()) {
            track.add(cell == '#', cell == 'x' ? 1 : 0);
        }
        return track;
    }

    private static int ticks(Diagram diagram) {
        return diagram.getColumns().stream().mapToInt(Diagram.Column::ticks).sum();
    }

    @Test
    public void testDrawsCells() {
        Track track = track("#x.");
        Diagram diagram = new Diagram(3, List.of(track));
        assertEquals("§e▌§c▌§8▌", DiagramBars.MEASUREMENT.draw(diagram, track));
        assertEquals("§f▌§8▌▌", DiagramBars.drawRuler(diagram));
    }

    @Test
    public void testShortensFuse() {
        Track primed = track("x" + ".".repeat(80));
        Track exploded = track(".".repeat(80) + "x");
        Diagram diagram = new Diagram(81, List.of(primed, exploded));

        assertEquals(81, ticks(diagram));
        assertEquals(1 + Diagram.CONTEXT + 1 + Diagram.CONTEXT + 1, diagram.getColumns().size());
        assertEquals(new Diagram.Column(4, 73), diagram.getColumns().get(4));
        assertEquals("§8▌▌▌▌§0▌§8▌▌▌§c▌", DiagramBars.MEASUREMENT.draw(diagram, exploded));
    }

    @Test
    public void testChangesInOneTrackKeepTicksOfAllTracks() {
        char[] clock = new char[40];
        for (int i = 0; i < clock.length; i++) {
            clock[i] = i % 8 < 4 ? '#' : '.';
        }
        Diagram diagram = new Diagram(40, Arrays.asList(track(new String(clock)), track(".".repeat(40))));
        assertEquals(40, diagram.getColumns().size());
        assertFalse(diagram.isCutOff());
    }

    @Test
    public void testCutsOffLongDiagrams() {
        Diagram diagram = new Diagram(1000, List.of(track("#.".repeat(500))));
        assertEquals(Diagram.MAX_COLUMNS, diagram.getColumns().size());
        assertTrue(diagram.isCutOff());
    }

    @Test
    public void testComparesByPosition() {
        Probe before = new Probe(1, 5, 6, 7, "Repeater");
        Probe after = new Probe(4, 5, 6, 7, "Comparator");
        Track slow = track("..#");
        Measurement reference = new Measurement(3, Map.of(before, slow), track("..."), track("..."));
        Measurement measurement = new Measurement(2, Map.of(after, track(".#")), track(".."), track(".."));

        assertSame(slow, reference.trackAt(after).orElseThrow());
        assertTrue(measurement.probes().get(after).differsFrom(slow));
        assertEquals("The longer one decides", 3, ticks(Diagram.of(measurement, reference)));
        assertTrue(measurement.without(after).probes().isEmpty());
    }
}
