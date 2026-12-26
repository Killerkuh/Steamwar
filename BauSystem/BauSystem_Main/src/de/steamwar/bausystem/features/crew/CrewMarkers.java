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
import lombok.RequiredArgsConstructor;
import org.bukkit.Color;
import org.bukkit.Material;

import java.util.*;

/**
 * What should be shown at which position of the schematic. A block can have several purposes.
 */
@Getter
public class CrewMarkers {

    /**
     * A block with several purposes gets the color of the first one.
     */
    @Getter
    @RequiredArgsConstructor
    public enum Kind {
        TRIGGER(Material.YELLOW_STAINED_GLASS, Color.YELLOW, true),
        /** Instead of the trigger for cannons which fire on their own */
        MARKER(Material.CYAN_STAINED_GLASS, Color.TEAL, true),
        SETTING(Material.LIGHT_BLUE_STAINED_GLASS, Color.AQUA, false),
        STARTER(Material.MAGENTA_STAINED_GLASS, Color.FUCHSIA, true),
        SETUP(Material.PURPLE_STAINED_GLASS, Color.PURPLE, true),
        TNT(Material.RED_STAINED_GLASS, Color.RED, false),
        REQUIRE(Material.GREEN_STAINED_GLASS, Color.GREEN, false),
        LAST(Material.BLACK_STAINED_GLASS, Color.MAROON, false),
        HIT(Material.WHITE_STAINED_GLASS, Color.WHITE, false),
        CHEST(Material.ORANGE_STAINED_GLASS, Color.ORANGE, false),
        POST(Material.LIME_STAINED_GLASS, Color.LIME, false);

        private final Material material;
        private final Color color;
        /** Whether the marker can be clicked instead of the block, which then cannot be used normally */
        private final boolean clickable;
    }

    /**
     * Everything between two corners which has the same purposes.
     */
    public record Area(Position from, Position to, Map<Kind, Set<String>> purposes) {
    }

    /** Details for every purpose by position */
    private final Map<Position, Map<Kind, Set<String>>> positions = new LinkedHashMap<>();

    public void add(Kind kind, Position position) {
        positions.computeIfAbsent(position, p -> new EnumMap<>(Kind.class)).computeIfAbsent(kind, k -> new LinkedHashSet<>());
    }

    public void add(Kind kind, Position position, String detail) {
        add(kind, position);
        positions.get(position).get(kind).add(detail);
    }

    /**
     * @return what to show, the TNT is combined to the same boxes as in the recipe
     */
    public Set<Area> getAreas() {
        Set<Area> areas = new LinkedHashSet<>();
        Map<Position, Set<String>> tnt = new LinkedHashMap<>();
        // Every group is placed on its own
        Map<Set<String>, Set<Position>> later = new LinkedHashMap<>();
        positions.forEach((position, purposes) -> {
            Map<Kind, Set<String>> others = new EnumMap<>(purposes);
            Set<String> names = others.remove(Kind.TNT);
            if (names != null) tnt.put(position, names);
            Set<String> order = others.remove(Kind.LAST);
            if (order != null) later.computeIfAbsent(order, o -> new LinkedHashSet<>()).add(position);
            if (!others.isEmpty()) areas.add(new Area(position, position, others));
        });

        for (Position[] box : Position.boxes(tnt.keySet())) {
            Set<String> names = new LinkedHashSet<>();
            Position.box(box[0], box[1]).forEach(position -> names.addAll(tnt.get(position)));
            areas.add(new Area(box[0], box[1], Map.of(Kind.TNT, names)));
        }
        later.forEach((order, group) -> Position.boxes(group).forEach(box -> areas.add(new Area(box[0], box[1], Map.of(Kind.LAST, order)))));
        return areas;
    }

    /**
     * Marks the TNT, and in which order it has to be placed besides the first group.
     */
    public void add(List<Shot.Group> groups) {
        for (int i = 0; i < groups.size(); i++) {
            Shot.Group group = groups.get(i);
            String label = group.delay() == 0 ? String.valueOf(i) : i + " +" + group.delay();
            for (Position position : group.tnt()) {
                if (i == 0) {
                    add(Kind.TNT, position);
                } else {
                    add(Kind.LAST, position, label);
                }
            }
        }
    }
}
