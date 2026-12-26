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

package de.steamwar.bausystem.features.crew;

import de.steamwar.bausystem.BauSystem;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Follows the TNT of a shot until it exploded. The explosions leave the blocks intact.
 */
class FlightRecorder implements Listener {

    /** Clocks of cannons without a trigger can be slow */
    private static final int MAX_WAIT_TICKS = 400;
    /** Some cannons ignite the rest of their TNT later */
    private static final int QUIET_TICKS = 60;
    /** If all of it exploded, only the machine itself could ignite more */
    private static final int DONE_TICKS = 5;
    /** Nobody has to wait longer than that for a cannon which does nothing anymore, or did not begin to */
    private static final int MIN_QUIET_TICKS = 20;
    private static final int MIN_WAIT_TICKS = 100;
    private static final int MAX_TICKS = 1200;

    private final Function<Location, Position> positions;
    private final Predicate<Position> inside;
    private final Predicate<Position> own;
    private final Callback callback;
    @Getter
    private final Shot shot;
    /** TNT of the shot which was not ignited yet */
    private final Set<Position> waiting;
    private final BukkitTask task;

    private final Map<TNTPrimed, List<Position>> flying = new LinkedHashMap<>();
    private final List<List<Position>> finished = new ArrayList<>();
    private int ticks = 0;
    private int quietTicks = 0;
    private int leftAt = 0;

    /**
     * @param own whether TNT ignited at a position within the machine belongs to the shot
     * @param callback called once everything exploded
     */
    FlightRecorder(Shot shot, Function<Location, Position> positions, Predicate<Position> inside, Predicate<Position> own, Callback callback) {
        this.shot = shot;
        this.waiting = new HashSet<>(shot.getPositions());
        this.own = own;
        this.positions = positions;
        this.inside = inside;
        this.callback = callback;
        Bukkit.getPluginManager().registerEvents(this, BauSystem.getInstance());
        this.task = Bukkit.getScheduler().runTaskTimer(BauSystem.getInstance(), this::tick, 1, 1);
    }

    void stop() {
        task.cancel();
        HandlerList.unregisterAll(this);
    }

    /**
     * Ends the recording early if nothing seems to happen anymore.
     *
     * @return false if it has to go on
     */
    boolean end() {
        if (!flying.isEmpty() || quietTicks < (finished.isEmpty() ? MIN_WAIT_TICKS : waiting.isEmpty() ? 0 : MIN_QUIET_TICKS)) return false;
        land();
        return true;
    }

    private void land() {
        stop();
        callback.onLanded(finished, leftAt);
    }

    private void tick() {
        flying.entrySet().removeIf(entry -> {
            if (entry.getKey().isValid()) {
                entry.getValue().add(positions.apply(entry.getKey().getLocation()));
                return false;
            }
            finished.add(entry.getValue());
            return true;
        });

        if (flying.values().stream().anyMatch(flight -> inside.test(flight.getLast()))) leftAt = ticks + 1;
        quietTicks = flying.isEmpty() ? quietTicks + 1 : 0;
        int needed = finished.isEmpty() ? MAX_WAIT_TICKS : waiting.isEmpty() ? DONE_TICKS : QUIET_TICKS;
        if (quietTicks >= needed || ++ticks >= MAX_TICKS) land();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) return;

        Position position = positions.apply(tnt.getLocation());
        if (!inside.test(position) || !own.test(position)) return;
        waiting.remove(position);
        flying.put(tnt, new ArrayList<>(List.of(position)));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onExplode(EntityExplodeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) return;

        List<Position> flight = flying.remove(tnt);
        if (flight == null) return;

        flight.add(positions.apply(event.getLocation()));
        finished.add(flight);
        event.blockList().clear();
    }

    interface Callback {

        /**
         * @param flights positions of every TNT in every tick, nothing if the cannon did not fire
         * @param leftAt ticks until no ignited TNT was inside the machine anymore
         */
        void onLanded(List<List<Position>> flights, int leftAt);
    }
}
