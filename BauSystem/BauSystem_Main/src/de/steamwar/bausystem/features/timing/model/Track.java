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

import java.util.BitSet;
import java.util.OptionalInt;
import java.util.TreeMap;

/**
 * One line of the timing diagram
 */
public class Track {

    private final BitSet switched = new BitSet();
    private final TreeMap<Integer, Integer> fired = new TreeMap<>();
    private int length = 0;

    void add(boolean isSwitched, int timesFired) {
        switched.set(length, isSwitched);
        if (timesFired > 0) fired.put(length, timesFired);
        length++;
    }

    boolean isSwitchedAtEnd() {
        return length > 0 && switched.get(length - 1);
    }

    /**
     * After the end of the measurement the track stays in its last state, so measurements of different length can be compared.
     */
    public Cell cell(int tick) {
        if (fired.containsKey(tick)) return Cell.FIRED;
        return switched.get(Math.min(tick, length - 1)) ? Cell.SWITCHED : Cell.REST;
    }

    /**
     * @return how often the block dispensed or how much TNT was primed or exploded in the tick
     */
    public int timesFired(int tick) {
        return fired.getOrDefault(tick, 0);
    }

    public int timesFired() {
        return fired.values().stream().mapToInt(Integer::intValue).sum();
    }

    /**
     * @return the tick of the first firing, for blocks that did not fire the tick they first switched
     */
    public OptionalInt firstTick() {
        if (!fired.isEmpty()) return OptionalInt.of(fired.firstKey());
        int first = switched.nextSetBit(0);
        return first < 0 ? OptionalInt.empty() : OptionalInt.of(first);
    }

    public OptionalInt lastFiredTick() {
        return fired.isEmpty() ? OptionalInt.empty() : OptionalInt.of(fired.lastKey());
    }

    public boolean differsFrom(Track other) {
        if (!fired.equals(other.fired)) return true;
        for (int tick = 0; tick < Math.max(length, other.length); tick++) {
            if (cell(tick) != other.cell(tick)) return true;
        }
        return false;
    }
}
