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

package de.steamwar.fightsystem.ai.crew;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts the successful shots of the bots for all stations, because linked modes share how often they are used.
 */
class ShotLimits {

    /** By {@link Job#counter()} */
    private final Map<Object, Integer> shots = new HashMap<>();
    /** Those since the last shot of something else at one of the same stations */
    private final Map<Object, Integer> rows = new HashMap<>();
    private List<StationRun> stations = List.of();

    /**
     * @param stations all whose modes can be linked with each other
     */
    void watch(List<StationRun> stations) {
        this.stations = stations;
    }

    /**
     * @param modes all of the cannon
     */
    void count(Job shot, List<Job> modes) {
        modes.stream().map(Job::counter).filter(counter -> !counter.equals(shot.counter())).forEach(rows::remove);
        rows.merge(shot.counter(), 1, Integer::sum);
        shots.merge(shot.counter(), 1, Integer::sum);
    }

    /**
     * @return whether the job was done as often as possible
     */
    boolean isReached(Job job) {
        return shots.getOrDefault(job.counter(), 0) >= job.hardLimit();
    }

    /**
     * @return whether another station is already about to use up the last shots, which may still fail
     */
    boolean isReserved(Job job, StationRun asking) {
        return shots.getOrDefault(job.counter(), 0) + underway(job, asking) >= job.hardLimit();
    }

    /**
     * @return whether something else should be done for a change
     */
    boolean isRepeated(Job job, StationRun asking) {
        return rows.getOrDefault(job.counter(), 0) + underway(job, asking) >= job.softLimit();
    }

    private long underway(Job job, StationRun asking) {
        return stations.stream().filter(station -> station != asking && station.isUnderway(job.counter())).count();
    }
}
