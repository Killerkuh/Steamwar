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

/**
 * Maps the ticks since the start of a scene to the ticks of the tape: slow flight, very slow impact, almost normal aftermath.
 */
public class TapeClock {

    private static final int IMPACT_LEAD_TICKS = 2;
    private static final int IMPACT_TAIL_TICKS = 3;
    private static final int AFTERMATH_TICKS = 30;
    private static final double FLIGHT_SPEED = 0.5;
    private static final double IMPACT_SPEED = 0.15;
    private static final double AFTERMATH_SPEED = 0.75;
    private static final int MAX_PHASE_DURATION = 80;

    private final Phase[] phases;

    public TapeClock(int startTick, int firstImpactTick, int lastImpactTick) {
        int slowFrom = Math.max(startTick, firstImpactTick - IMPACT_LEAD_TICKS);
        int slowTo = lastImpactTick + IMPACT_TAIL_TICKS;
        phases = new Phase[]{
                Phase.of(startTick, slowFrom, FLIGHT_SPEED),
                Phase.of(slowFrom, slowTo, IMPACT_SPEED),
                Phase.of(slowTo, slowTo + AFTERMATH_TICKS, AFTERMATH_SPEED)
        };
    }

    public int duration() {
        int duration = 0;
        for (Phase phase : phases) {
            duration += phase.duration;
        }
        return duration;
    }

    public double tapeTick(int sceneTick) {
        int remaining = Math.max(0, sceneTick);
        for (Phase phase : phases) {
            if (remaining < phase.duration) return phase.from + remaining * phase.speed();
            remaining -= phase.duration;
        }
        return phases[phases.length - 1].to;
    }

    public double speed(int sceneTick) {
        int remaining = Math.max(0, sceneTick);
        for (Phase phase : phases) {
            if (remaining < phase.duration) return phase.speed();
            remaining -= phase.duration;
        }
        return phases[phases.length - 1].speed();
    }

    private record Phase(int from, int to, int duration) {

        private static Phase of(int from, int to, double speed) {
            return new Phase(from, to, Math.min(MAX_PHASE_DURATION, (int) Math.ceil((to - from) / speed)));
        }

        private double speed() {
            return (double) (to - from) / duration;
        }
    }
}
