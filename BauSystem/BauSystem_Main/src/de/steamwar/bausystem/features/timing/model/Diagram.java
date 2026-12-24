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

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Lays out a measurement in columns. Long stretches in which nothing changes, like the fuse of the TNT, are shortened
 * to a single column.
 */
public class Diagram {

    /** Longer diagrams are cut off, they would not fit on the screen */
    static final int MAX_COLUMNS = 200;

    /** Unchanged ticks that stay visible before and after a shortened stretch */
    static final int CONTEXT = 3;

    private static final int MIN_SHORTENED = 6;

    /**
     * @param ticks more than one if the column stands for a shortened stretch
     */
    public record Column(int tick, int ticks) {

        public boolean isShortened() {
            return ticks > 1;
        }
    }

    private final List<Column> columns = new ArrayList<>();
    private boolean cutOff = false;

    /**
     * @param tracks all lines that are shown below each other
     */
    public Diagram(int length, List<Track> tracks) {
        int tick = 0;
        while (tick < length) {
            int end = tick + 1;
            while (end < length && isUnchanged(tracks, end)) {
                end++;
            }
            addStretch(tick, end);
            tick = end;
        }

        if (columns.size() > MAX_COLUMNS) {
            columns.subList(MAX_COLUMNS, columns.size()).clear();
            cutOff = true;
        }
    }

    public static Diagram of(Measurement measurement, Measurement reference) {
        int length = measurement.length();
        Stream<Track> tracks = tracks(measurement);
        if (reference != null) {
            length = Math.max(length, reference.length());
            tracks = Stream.concat(tracks, tracks(reference));
        }
        return new Diagram(length, tracks.toList());
    }

    private static Stream<Track> tracks(Measurement measurement) {
        return Stream.concat(measurement.probes().values().stream(), Stream.of(measurement.primed(), measurement.exploded()));
    }

    private static boolean isUnchanged(List<Track> tracks, int tick) {
        return tracks.stream().allMatch(track -> track.cell(tick) == track.cell(tick - 1));
    }

    private void addStretch(int from, int to) {
        int shortened = to - from - 2 * CONTEXT;
        if (shortened < MIN_SHORTENED) {
            addTicks(from, to);
            return;
        }
        addTicks(from, from + CONTEXT);
        columns.add(new Column(from + CONTEXT, shortened));
        addTicks(to - CONTEXT, to);
    }

    private void addTicks(int from, int to) {
        for (int tick = from; tick < to; tick++) {
            columns.add(new Column(tick, 1));
        }
    }

    public List<Column> getColumns() {
        return columns;
    }

    public boolean isCutOff() {
        return cutOff;
    }
}
