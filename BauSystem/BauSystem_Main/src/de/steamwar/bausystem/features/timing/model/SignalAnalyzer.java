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

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Turns the readings of every tick into measurements. A measurement starts by itself with the first probe that
 * switches or the first primed TNT, and ends when nothing has happened for a while.
 */
public class SignalAnalyzer {

    /** Longer than any single delay in a cannon except for the fuse of the TNT, which is watched separately */
    static final int QUIET_TICKS = 40;

    /** Ends the measurement of clocks, which never become quiet */
    static final int MAX_TICKS = 1200;

    private final Map<Probe, Reading> rest = new HashMap<>();
    private final Map<Probe, Reading> previous = new HashMap<>();
    private int quietTicks = 0;
    private boolean waitForQuiet = false;

    /** null while nothing is measured */
    private Map<Probe, Track> tracks = null;
    private Track primed;
    private Track exploded;
    private int length;
    private int lastActivity;

    /**
     * Has to be called at the end of every tick in which the game ran.
     *
     * @param readings   of all probes, probes in unloaded chunks may be missing
     * @param dispensed  how often each probed block dispensed in this tick
     * @param tntPresent whether primed TNT is still around
     * @return the measurement if it ended in this tick
     */
    public Optional<Measurement> tick(Map<Probe, Reading> readings, Map<Probe, Integer> dispensed, int tntPrimed, int tntExploded, boolean tntPresent) {
        boolean activity = !dispensed.isEmpty() || tntPrimed > 0 || tntExploded > 0 || differsFromPrevious(readings);
        previous.putAll(readings);
        quietTicks = activity || tntPresent ? 0 : quietTicks + 1;

        if (tracks == null) {
            if (quietTicks >= QUIET_TICKS) waitForQuiet = false;
            boolean starts = !waitForQuiet && (!dispensed.isEmpty() || tntPrimed > 0 || anySwitched(readings));
            if (!starts) {
                rest.putAll(readings);
                return Optional.empty();
            }
            start(readings);
        }

        record(readings, dispensed, tntPrimed, tntExploded, activity);
        if (quietTicks < QUIET_TICKS && length < MAX_TICKS) return Optional.empty();
        return Optional.of(finish());
    }

    public void remove(Probe probe) {
        rest.remove(probe);
        previous.remove(probe);
        if (tracks != null) tracks.remove(probe);
    }

    private boolean differsFromPrevious(Map<Probe, Reading> readings) {
        return readings.entrySet().stream().anyMatch(entry -> {
            Reading before = previous.get(entry.getKey());
            return before != null && !before.equals(entry.getValue());
        });
    }

    private boolean anySwitched(Map<Probe, Reading> readings) {
        return readings.entrySet().stream().anyMatch(entry -> {
            Reading before = rest.get(entry.getKey());
            return before != null && before.block().equals(entry.getValue().block()) && !before.state().equals(entry.getValue().state());
        });
    }

    private void start(Map<Probe, Reading> readings) {
        tracks = new LinkedHashMap<>();
        readings.keySet().stream()
                .sorted(Comparator.comparingInt(Probe::number))
                .forEach(probe -> {
                    rest.putIfAbsent(probe, readings.get(probe));
                    tracks.put(probe, new Track());
                });
        primed = new Track();
        exploded = new Track();
        length = 0;
        lastActivity = 0;
    }

    private void record(Map<Probe, Reading> readings, Map<Probe, Integer> dispensed, int tntPrimed, int tntExploded, boolean activity) {
        tracks.forEach((probe, track) -> {
            Reading reading = readings.get(probe);
            boolean switched = reading == null ? track.isSwitchedAtEnd() : !reading.equals(rest.get(probe));
            track.add(switched, dispensed.getOrDefault(probe, 0));
        });
        primed.add(false, tntPrimed);
        exploded.add(false, tntExploded);
        if (activity) lastActivity = length;
        length++;
    }

    private Measurement finish() {
        Measurement measurement = new Measurement(lastActivity + 1, tracks, primed, exploded);
        tracks = null;
        waitForQuiet = quietTicks < QUIET_TICKS;
        rest.clear();
        rest.putAll(previous);
        return measurement;
    }
}
