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

import lombok.Getter;
import lombok.Setter;
import org.bukkit.block.BlockState;

import java.util.*;
import java.util.function.Predicate;

/**
 * TNT to load a cannon with while it is recorded.
 */
@Getter
public class Shot {

    /** Only every fourth tick of the flight is kept, bots connect the positions with lines */
    private static final int FLIGHT_STEP = 4;

    /** Can be placed in any order */
    private final Set<Position> tnt = new LinkedHashSet<>();
    /** Placed at the same time as the one before */
    private static final int WITH_PREVIOUS = -1;

    /** The recorded mode to replace or copy, null for a new one */
    private final Mode edited;
    /** Whether the recorded mode stays and only is the base of a new one */
    private final boolean copy;

    /** Placed one after another when everything else is loaded, with the ticks to wait before */
    private final Map<Position, Integer> last = new LinkedHashMap<>();

    /** Ticks to wait between the settings and the TNT, null if both can be done at once */
    @Setter
    private Integer beforeTnt;
    /** The same between the TNT and the trigger, null if nobody has chosen it */
    @Setter
    private Integer beforeTrigger;
    /** What was there before the TNT */
    private final Map<Position, BlockState> replaced = new HashMap<>();
    /** States of all settings used in the meantime before they were changed */
    private final Map<Position, String> before = new LinkedHashMap<>();
    /** Blocks which are clicked until another one is as wanted, if they were added or changed for this shot */
    private final Map<Position, Cannon.Repeated> repeated = new LinkedHashMap<>();
    /** Existing ones which are not needed anymore */
    private final Set<Position> removed = new LinkedHashSet<>();
    /** What has to be there to use the mode */
    private final Map<Position, String> conditions = new LinkedHashMap<>();

    /** Placed last by a player, null if nobody did yet */
    private Position newest;
    private int placedAt;

    /** Whether the cannon may explode if its mode is changed while it is loaded */
    @Setter
    private boolean isVolatile = false;

    public Shot() {
        edited = null;
        copy = false;
    }

    /**
     * Begins with everything the mode does, it needs to have TNT.
     */
    Shot(Mode edited, boolean copy) {
        this.edited = edited;
        this.copy = copy;
        List<Group> groups = edited.getGroups();
        tnt.addAll(groups.getFirst().tnt());
        for (Group group : groups.subList(1, groups.size())) {
            int delay = group.delay();
            for (Position position : group.tnt()) {
                last.put(position, delay);
                delay = WITH_PREVIOUS;
            }
        }
        beforeTnt = edited.getFile().getWaitBeforeTnt();
        if (edited.getTrigger() != null) beforeTrigger = edited.getFile().getWaitBeforeTrigger();
        edited.getFile().conditions().forEach(words -> conditions.put(Position.parse(words[1]), words[2]));
        isVolatile = edited.isVolatile();
    }

    /**
     * @param state of a block which can be a setting before it is changed
     */
    void touch(Position position, String state) {
        if (state != null) before.putIfAbsent(position, state);
    }

    void removeRepeated(Position position) {
        repeated.remove(position);
        removed.add(position);
    }

    /**
     * Adds a condition, or removes the one at the position.
     *
     * @return whether there is one now
     */
    boolean toggleCondition(Position position, String state) {
        if (conditions.remove(position) != null) return false;
        conditions.put(position, state);
        return true;
    }

    /**
     * @param tick when it was placed
     */
    void place(Position position, int tick) {
        newest = position;
        placedAt = tick;
        place(position);
    }

    public void place(Position position) {
        if (!last.containsKey(position)) tnt.add(position);
    }

    public void remove(Position position) {
        tnt.remove(position);
        replaced.remove(position);
        Integer delay = last.get(position);
        if (delay == null) return;

        // The others placed at the same time still have to wait
        List<Position> order = new ArrayList<>(last.keySet());
        int next = order.indexOf(position) + 1;
        if (delay != WITH_PREVIOUS && next < order.size()) last.replace(order.get(next), WITH_PREVIOUS, delay);
        last.remove(position);
    }

    /**
     * Adds a wait at the current point of the shot. The one before the TNT is removed if it is already there.
     *
     * @return whether there is one now
     */
    public boolean toggleWait(int ticks) {
        if (isEmpty()) return toggleBeforeTnt(ticks);
        beforeTrigger = ticks;
        return true;
    }

    boolean toggleBeforeTnt(int ticks) {
        beforeTnt = Objects.equals(beforeTnt, ticks) ? null : ticks;
        return beforeTnt != null;
    }

    Set<Position> getPositions() {
        Set<Position> positions = new LinkedHashSet<>(tnt);
        positions.addAll(last.keySet());
        return positions;
    }

    /**
     * Finds out whose TNT was ignited if several cannons are fired at the same time. The machine can also ignite TNT which nobody
     * placed, most likely it belongs to the cannon next to it.
     */
    static Shot owner(Collection<Shot> shots, Position ignited) {
        return shots.stream()
                .min(Comparator.comparingDouble(shot -> shot.getPositions().stream()
                        .mapToDouble(position -> position.distanceSquared(ignited.x(), ignited.y(), ignited.z()))
                        .min()
                        .orElse(Double.MAX_VALUE)))
                .orElse(null);
    }

    public boolean isEmpty() {
        return tnt.isEmpty() && last.isEmpty();
    }

    /**
     * Has the block placed after all the others.
     *
     * @return false if it already is one of the last or not part of the shot
     */
    public boolean moveToEnd(Position position) {
        if (!tnt.remove(position)) return false;
        last.put(position, 0);
        return true;
    }

    /**
     * Cannons firing on their own are triggered by the last block, by default the one placed last.
     *
     * @param igniting TNT which ignites as soon as it is placed, so everything else has to be there already
     */
    public void ensureLast(Collection<Position> igniting) {
        int delay = 0;
        for (Position position : igniting) {
            if (!tnt.remove(position)) continue;
            last.put(position, delay);
            delay = WITH_PREVIOUS;
        }
        if (last.isEmpty()) moveToEnd(new ArrayList<>(tnt).getLast());
    }

    /**
     * @return the TNT which can be placed at once
     */
    public List<Group> getGroups() {
        List<Group> groups = new ArrayList<>();
        if (!tnt.isEmpty()) groups.add(new Group(0, tnt));
        last.forEach((position, wait) -> {
            boolean together = wait == WITH_PREVIOUS && !groups.isEmpty();
            Set<Position> positions = new LinkedHashSet<>(together ? groups.getLast().tnt() : Set.of());
            positions.add(position);
            int delay = together ? groups.removeLast().delay() : groups.isEmpty() ? 0 : wait;
            groups.add(new Group(delay, positions));
        });
        return groups;
    }

    /**
     * Finds the flight closest to the center of all hits.
     *
     * @param flights positions of every TNT in every tick, up to its explosion
     * @param inside whether a position is inside the machine, TNT exploding there only accelerates the shot
     * @return empty if nothing left the machine
     */
    public static List<Position> flight(List<List<Position>> flights, Predicate<Position> inside) {
        List<List<Position>> projectiles = flights.stream().filter(path -> !path.isEmpty() && !inside.test(path.getLast())).toList();
        if (projectiles.isEmpty()) return List.of();

        double x = projectiles.stream().mapToInt(path -> path.getLast().x()).average().orElseThrow();
        double y = projectiles.stream().mapToInt(path -> path.getLast().y()).average().orElseThrow();
        double z = projectiles.stream().mapToInt(path -> path.getLast().z()).average().orElseThrow();
        List<Position> path = projectiles.stream().min(Comparator.comparingDouble(p -> p.getLast().distanceSquared(x, y, z))).orElseThrow();

        int begin = 0;
        while (inside.test(path.get(begin))) {
            begin++;
        }
        // The last position inside, otherwise fast shots begin far away from the machine
        begin = Math.max(0, begin - 1);

        List<Position> shortened = new ArrayList<>();
        for (int i = begin; i < path.size() - 1; i += FLIGHT_STEP) {
            shortened.add(path.get(i));
        }
        shortened.add(path.getLast());
        return shortened.stream().distinct().toList();
    }

    /**
     * @param delay ticks to wait after the previous group
     */
    public record Group(int delay, Set<Position> tnt) {
    }
}
