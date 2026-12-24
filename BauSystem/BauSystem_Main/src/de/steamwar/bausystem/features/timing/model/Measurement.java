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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * @param length number of ticks from the first to the last switching
 * @param probes ordered by the number of the probe
 */
public record Measurement(int length, Map<Probe, Track> probes, Track primed, Track exploded) {

    public Measurement without(Probe probe) {
        Map<Probe, Track> remaining = new LinkedHashMap<>(probes);
        remaining.remove(probe);
        return new Measurement(length, remaining, primed, exploded);
    }

    /**
     * Finds the track by position, the number and the block may have changed since.
     */
    public Optional<Track> trackAt(Probe probe) {
        return probes.entrySet().stream()
                .filter(entry -> entry.getKey().isAtSamePositionAs(probe))
                .map(Map.Entry::getValue)
                .findFirst();
    }
}
