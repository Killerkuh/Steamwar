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

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.Assert.*;

public class SignalAnalyzerTest {

    private static final Probe REPEATER = new Probe(1, 0, 0, 0, "Repeater");
    private static final Probe DISPENSER = new Probe(2, 1, 0, 0, "Dispenser");

    private final SignalAnalyzer analyzer = new SignalAnalyzer();
    private final Map<Probe, Reading> readings = new HashMap<>();

    public SignalAnalyzerTest() {
        set(REPEATER, false);
        set(DISPENSER, false);
        assertTrue(tick().isEmpty());
    }

    private void set(Probe probe, boolean powered) {
        readings.put(probe, new Reading(probe.name(), powered));
    }

    private Optional<Measurement> tick() {
        return analyzer.tick(readings, Map.of(), 0, 0, false);
    }

    private Measurement tickUntilMeasured() {
        for (int i = 0; i < SignalAnalyzer.QUIET_TICKS; i++) {
            Optional<Measurement> measurement = tick();
            if (measurement.isPresent()) return measurement.get();
        }
        throw new AssertionError("The measurement did not end");
    }

    @Test
    public void testMeasuresShot() {
        set(REPEATER, true);
        tick();
        tick();
        set(DISPENSER, true);
        tick();
        tick();
        set(REPEATER, false);
        analyzer.tick(readings, Map.of(DISPENSER, 1), 3, 0, true);
        for (int i = 0; i < 79; i++) {
            assertTrue(analyzer.tick(readings, Map.of(), 0, 0, true).isEmpty());
        }
        set(DISPENSER, false);
        analyzer.tick(readings, Map.of(), 0, 3, false);

        Measurement measurement = tickUntilMeasured();
        assertEquals(85, measurement.length());
        Track repeater = measurement.probes().get(REPEATER);
        assertEquals(Cell.SWITCHED, repeater.cell(0));
        assertEquals(Cell.SWITCHED, repeater.cell(3));
        assertEquals(Cell.REST, repeater.cell(4));
        Track dispenser = measurement.probes().get(DISPENSER);
        assertEquals(Cell.SWITCHED, dispenser.cell(2));
        assertEquals(Cell.FIRED, dispenser.cell(4));
        assertEquals("The firing counts, not the power", OptionalInt.of(4), dispenser.firstTick());
        assertEquals(OptionalInt.of(4), measurement.primed().firstTick());
        assertEquals(3, measurement.primed().timesFired());
        assertEquals(OptionalInt.of(84), measurement.exploded().firstTick());
    }

    @Test
    public void testLeverStaysSwitchedAndMeasuresAgainWhenSwitchedBack() {
        set(REPEATER, true);
        tick();
        Measurement on = tickUntilMeasured();
        assertEquals(1, on.length());
        assertEquals(Cell.SWITCHED, on.probes().get(REPEATER).cell(500));

        assertTrue(tick().isEmpty());
        set(REPEATER, false);
        tick();
        Measurement off = tickUntilMeasured();
        assertFalse(off.probes().get(REPEATER).differsFrom(on.probes().get(REPEATER)));
    }

    @Test
    public void testLoadingTheCannonDoesNotStartMeasurement() {
        readings.put(REPEATER, new Reading("TNT", "TNT"));
        for (int i = 0; i < 2 * SignalAnalyzer.QUIET_TICKS; i++) {
            assertTrue(tick().isEmpty());
        }
        set(DISPENSER, true);
        tick();
        assertEquals("The loaded TNT is the new rest", OptionalInt.empty(), tickUntilMeasured().probes().get(REPEATER).firstTick());
    }

    @Test
    public void testClockEndsAndDoesNotRestartUntilQuiet() {
        int measurements = 0;
        for (int i = 0; i < 3 * SignalAnalyzer.MAX_TICKS; i++) {
            set(REPEATER, i % 4 < 2);
            if (tick().isPresent()) measurements++;
        }
        assertEquals(1, measurements);

        for (int i = 0; i < SignalAnalyzer.QUIET_TICKS + 5; i++) {
            assertTrue(tick().isEmpty());
        }
        set(REPEATER, true);
        tick();
        assertEquals(1, tickUntilMeasured().length());
    }

    @Test
    public void testRemovedAndUnloadedProbesWhileMeasuring() {
        set(REPEATER, true);
        set(DISPENSER, true);
        tick();
        analyzer.remove(REPEATER);
        readings.clear();

        Measurement measurement = tickUntilMeasured();
        assertFalse(measurement.probes().containsKey(REPEATER));
        assertEquals(Cell.SWITCHED, measurement.probes().get(DISPENSER).cell(0));
        assertEquals(1, measurement.length());
    }

    @Test
    public void testProbeAttachedWhileMeasuringIsNotSwitched() {
        set(REPEATER, true);
        tick();
        Probe late = new Probe(3, 2, 0, 0, "Lever");
        set(late, true);
        tickUntilMeasured();

        assertTrue(tick().isEmpty());
        set(REPEATER, false);
        tick();
        assertEquals(OptionalInt.empty(), tickUntilMeasured().probes().get(late).firstTick());
    }
}
