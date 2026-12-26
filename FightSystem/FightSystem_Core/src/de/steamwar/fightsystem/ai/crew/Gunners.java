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

import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.states.FightState;
import lombok.RequiredArgsConstructor;

import java.util.*;
import java.util.function.ToIntFunction;

/**
 * Spreads the bots over the stations, so that as many cannons as possible are loaded and fired at the same time.
 * A bot stays with its station until the job is done, only when there are more bots than stations they share one.
 *
 * @param <B> the bots
 */
@RequiredArgsConstructor
class Gunners<B> {

    private final List<StationRun> stations;
    private final Random random;

    private final Map<B, StationRun> assigned = new HashMap<>();
    /** Those who are at their station in the order they arrived, the others are still on the way */
    private final Set<B> present = new LinkedHashSet<>();
    /** Where the bots wait for the beginning of the fight */
    private final Map<B, StationRun> openings = new HashMap<>();

    /**
     * @return the station where the bot will probably begin, a random one of the most urgent. Null if there is none
     */
    public StationRun opening(B bot) {
        if (!openings.containsKey(bot)) {
            List<StationRun> shuffled = new ArrayList<>(stations);
            Collections.shuffle(shuffled, random);
            shuffled.stream()
                    .filter(station -> station.opening().isPresent())
                    .min(Comparator.<StationRun, Boolean>comparing(station -> Collections.frequency(openings.values(), station) >= station.capacity(station.opening().orElseThrow()))
                            .thenComparing(station -> station.opening().orElseThrow(), Job.OPENING)
                            .thenComparing(station -> Collections.frequency(openings.values(), station)))
                    .ifPresent(station -> openings.put(bot, station));
        }
        return openings.get(bot);
    }

    /**
     * @return the station the bot has worked at last and will probably go on with, or where it will begin. Null if there is none
     */
    public StationRun cannon(B bot) {
        StationRun last = assigned.get(bot);
        return last != null && last.getPhase() == FightState.RUNNING && last.isStarted() ? last : opening(bot);
    }

    /**
     * The first bot at a station finishes its job before it does something more urgent, those who came later leave instead.
     * Afterwards it changes to the nearest other station.
     *
     * @param way how long the bot has to walk to something
     * @return all stations the bot may work at, the one to work on first
     */
    public List<StationRun> order(B bot, long now, ToIntFunction<Cell> way) {
        Map<StationRun, Job> jobs = new HashMap<>();
        for (StationRun station : stations) {
            station.next(now).ifPresent(job -> jobs.put(station, job));
        }

        List<StationRun> order = new ArrayList<>(stations);
        order.retainAll(jobs.keySet());
        Collections.shuffle(order, random);
        StationRun own = own(bot);
        order.sort(Comparator.<StationRun, Boolean>comparing(station -> station != own || !isFirst(bot))
                .thenComparing(station -> -jobs.get(station).priority())
                .thenComparing(station -> station != own)
                .thenComparing(station -> others(bot, station))
                .thenComparing(station -> !station.inProgress())
                .thenComparing(station -> station != openings.get(bot))
                .thenComparing(station -> station == assigned.get(bot))
                // Only matters for those who change, finding ways takes time
                .thenComparing(station -> own != null ? 0 : way.applyAsInt(place(jobs.get(station)))));
        return order;
    }

    /**
     * @return where a bot is while doing the job, which is at the trigger most of the time
     */
    static Cell place(Job job) {
        return job.trigger().orElseGet(() -> job.actions().findFirst().orElseThrow().cell());
    }

    /**
     * The only cannon a bot sets before the fight is the one where it will begin, so that it is there in time.
     *
     * @return all stations the bot may work at before the fight, the one to work on first
     */
    public List<StationRun> preparing(B bot, long now, ToIntFunction<Cell> way, boolean setupCompleted) {
        StationRun opening = setupCompleted ? opening(bot) : null;
        Set<StationRun> order = new LinkedHashSet<>(order(bot, now, way));
        order.addAll(stations);
        order.removeIf(station -> station.getPhase() == FightState.RUNNING);
        if (opening != null) {
            order.add(opening);
        }
        return List.copyOf(order);
    }

    /**
     * @return the station the bot is currently working at or null
     */
    public StationRun own(B bot) {
        StationRun station = assigned.get(bot);
        return station != null && station.inProgress() ? station : null;
    }

    /**
     * @return whether the station of the bot is in the middle of a job and nobody else is there to take care of it
     */
    public boolean isNeeded(B bot) {
        StationRun own = own(bot);
        return own != null && assigned.entrySet().stream().noneMatch(entry -> entry.getValue() == own && !entry.getKey().equals(bot) && present.contains(entry.getKey()));
    }

    /**
     * @return whether nobody else has been at the station of the bot for longer
     */
    private boolean isFirst(B bot) {
        StationRun own = own(bot);
        return isNeeded(bot) || present.stream().filter(other -> assigned.get(other) == own).findFirst().filter(bot::equals).isPresent();
    }

    /**
     * Bots which finished their job do not count anymore.
     */
    private long others(B bot, StationRun station) {
        if (!station.inProgress()) return 0;
        return assigned.entrySet().stream().filter(entry -> entry.getValue() == station && !entry.getKey().equals(bot)).count();
    }

    public void assign(B bot, StationRun station) {
        if (assigned.put(bot, station) != station) present.remove(bot);
        if (station.getPhase() == FightState.RUNNING && station.isStarted()) openings.remove(bot);
    }

    /**
     * The bot can reach something at its station now.
     */
    public void arrived(B bot) {
        present.add(bot);
    }

    public boolean isPresent(B bot) {
        return present.contains(bot);
    }

    /**
     * The bot does not work at its station anymore.
     *
     * @return whether nobody else does
     */
    public boolean leave(B bot) {
        present.remove(bot);
        StationRun left = assigned.remove(bot);
        return !assigned.containsValue(left);
    }

    /**
     * The bot cannot work at its station at the moment, and only leaves it if nothing is left loaded there.
     *
     * @return whether the bot may go to another station
     */
    boolean leaveUnloaded(B bot) {
        if (!isNeeded(bot)) return true;

        StationRun own = own(bot);
        if (!own.getLoaded().isEmpty() || own.isTriggeredAgain()) return false;
        if (leave(bot)) own.abandon();
        return true;
    }

    /**
     * The bot goes somewhere else for a moment.
     */
    public void left(B bot) {
        present.remove(bot);
    }

    public void remove(B bot) {
        present.remove(bot);
        assigned.remove(bot);
        openings.remove(bot);
    }
}
