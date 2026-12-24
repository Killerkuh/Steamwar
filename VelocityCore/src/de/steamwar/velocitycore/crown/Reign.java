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

import java.time.Duration;
import java.time.Instant;

/**
 * The time one player holds a crown without interruption.
 *
 * @param predecessor the user id of the dethroned holder, 0 if the crown was vacant
 * @param fight       the id of the fight that won the crown
 * @param end         null while the player still holds the crown
 */
public record Reign(int holder, int predecessor, int fight, Instant start, Instant lastFight, int defences, Instant end) {

    /**
     * A holder who does not fight for this long loses the crown.
     */
    public static final Duration MAX_INACTIVITY = Duration.ofDays(30);

    static Reign begin(CrownFight fight, int predecessor) {
        return new Reign(fight.winner(), predecessor, fight.id(), fight.start(), fight.start(), 0, null);
    }

    Reign fought(Instant time, boolean defended) {
        // Fights are ordered by their end, so a later fight may have started earlier
        Instant latest = time.isAfter(lastFight) ? time : lastFight;
        return new Reign(holder, predecessor, fight, start, latest, defended ? defences + 1 : defences, null);
    }

    Reign finish(Instant time) {
        return new Reign(holder, predecessor, fight, start, lastFight, defences, time.isBefore(start) ? start : time);
    }

    public Instant deadline() {
        return lastFight.plus(MAX_INACTIVITY);
    }

    public Duration duration(Instant now) {
        Duration duration = Duration.between(start, end != null ? end : now);
        return duration.isNegative() ? Duration.ZERO : duration;
    }
}
