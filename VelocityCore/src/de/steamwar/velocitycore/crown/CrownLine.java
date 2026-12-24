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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The succession of all holders of the crown of one game mode. Whoever beats the holder becomes the next holder.
 */
public class CrownLine {

    /**
     * Repeated wins against the same challenger count as one defence within this time.
     */
    private static final Duration DEFENCE_COOLDOWN = Duration.ofDays(1);

    private final List<Reign> reigns = new ArrayList<>();
    private final Map<Integer, Instant> defendedAgainst = new HashMap<>();

    /**
     * @return what the fight changed, null if it neither moved the crown nor counts as defence
     */
    public synchronized Change apply(CrownFight fight) {
        expire(fight.start());

        Reign reign = current();
        if (reign == null) {
            if (fight.winner() == 0) return null;
            return crown(ChangeType.CLAIMED, null, fight);
        }

        int holder = reign.holder();
        if (!fight.involves(holder)) return null;

        if (fight.winner() != 0 && fight.winner() != holder) {
            Reign finished = reign.finish(fight.start());
            reigns.set(reigns.size() - 1, finished);
            return crown(ChangeType.TAKEN, finished, fight);
        }

        int challenger = fight.opponent(holder);
        boolean defended = fight.winner() == holder && !hasDefendedAgainst(challenger, fight.start());
        Reign next = reign.fought(fight.start(), defended);
        reigns.set(reigns.size() - 1, next);
        if (!defended) return null;

        defendedAgainst.put(challenger, fight.start());
        return new Change(ChangeType.DEFENDED, reign, next);
    }

    private Change crown(ChangeType type, Reign previous, CrownFight fight) {
        Reign reign = Reign.begin(fight, previous == null ? 0 : previous.holder());
        reigns.add(reign);
        defendedAgainst.clear();
        return new Change(type, previous, reign);
    }

    /**
     * Makes the crown vacant if the holder was inactive for too long.
     *
     * @return the reign that ended, null if nothing expired
     */
    public synchronized Reign expire(Instant now) {
        Reign reign = current();
        if (reign == null || !now.isAfter(reign.deadline())) return null;

        Reign finished = reign.finish(reign.deadline());
        reigns.set(reigns.size() - 1, finished);
        defendedAgainst.clear();
        return finished;
    }

    /**
     * @return the running reign, null if the crown is vacant
     */
    public synchronized Reign current() {
        if (reigns.isEmpty()) return null;

        Reign last = reigns.get(reigns.size() - 1);
        return last.end() == null ? last : null;
    }

    /**
     * @return true if another win against the challenger does not count as defence yet
     */
    public synchronized boolean hasDefendedAgainst(int challenger, Instant now) {
        Instant last = defendedAgainst.get(challenger);
        return last != null && now.isBefore(last.plus(DEFENCE_COOLDOWN));
    }

    /**
     * @return all reigns, oldest first
     */
    public synchronized List<Reign> reigns() {
        return List.copyOf(reigns);
    }

    public enum ChangeType {
        /** The crown was vacant */
        CLAIMED,
        /** The holder was dethroned */
        TAKEN,
        DEFENDED
    }

    /**
     * @param previous the reign before the fight, null if the crown was vacant
     */
    public record Change(ChangeType type, Reign previous, Reign reign) {
    }
}
