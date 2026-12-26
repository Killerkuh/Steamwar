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
import de.steamwar.fightsystem.ai.nav.Stand;

import java.util.*;
import java.util.function.Predicate;

/**
 * The TNT of a cannon, blocks touching each other are in the same box.
 */
class TntBoxes {

    /** How much TNT has to be left in a box to split it for another bot */
    static final int MIN_SPLIT = 8;
    /** A bot places what is above and below it and the same next to it before it goes on */
    private static final int STRIP_WIDTH = 2;

    private final Map<Cell, Box> boxes = new HashMap<>();
    private final Stand start;
    /** Up to where the TNT of a box is the floor for the rest */
    private final Map<Box, Integer> floors = new HashMap<>();

    /**
     * @param start where the cannon is triggered
     * @param roofed those nobody fits on top of
     */
    TntBoxes(Collection<Cell> cells, Stand start, Set<Cell> roofed) {
        this.start = start;
        Set<Cell> left = new HashSet<>(cells);
        for (Cell first : cells) {
            if (!left.remove(first)) continue;

            Set<Cell> inside = new HashSet<>();
            Deque<Cell> touching = new ArrayDeque<>(List.of(first));
            while (!touching.isEmpty()) {
                Cell cell = touching.poll();
                inside.add(cell);
                cell.neighbours().filter(left::remove).forEach(touching::add);
            }
            long x = inside.stream().mapToInt(Cell::x).distinct().count();
            long z = inside.stream().mapToInt(Cell::z).distinct().count();
            boolean alongX = x == z ? Math.abs(first.x() - start.cell().x()) > Math.abs(first.z() - start.cell().z()) : x > z;
            Box box = new Box(boxes.size(), inside, alongX);
            inside.forEach(cell -> boxes.put(cell, box));
            floors.put(box, floor(inside, roofed));
        }
    }

    /**
     * The cannon may be triggered from further up than anybody can stand inside.
     */
    private int floor(Set<Cell> inside, Set<Cell> roofed) {
        int floor = (int) Math.round(start.feet());
        while (true) {
            int top = floor - 1;
            List<Cell> highest = inside.stream().filter(cell -> cell.y() == top).toList();
            if (highest.stream().filter(roofed::contains).count() * 2 <= highest.size()) return floor;
            floor--;
        }
    }

    /**
     * @return whether the bots walk on it while loading the rest
     */
    boolean isBelow(Cell cell) {
        return cell.y() < floors.get(get(cell));
    }

    /**
     * @return whether everything is above the heads of the bots
     */
    boolean isHanging(Box box) {
        return box.cells().stream().allMatch(cell -> cell.y() >= floors.get(box) + Stand.BODY_HEIGHT);
    }

    Set<Box> all() {
        return new LinkedHashSet<>(boxes.values());
    }

    Box get(Cell cell) {
        return boxes.get(cell);
    }

    /**
     * @return how many bots can load without getting in the way of each other
     */
    int capacity() {
        return boxes.values().stream().distinct().mapToInt(Box::capacity).sum();
    }

    /**
     * @return whether a single bot needs more than one strip somewhere
     */
    boolean isWide() {
        return boxes.values().stream().anyMatch(box -> box.cells().stream().mapToInt(box::slice).distinct().count() > STRIP_WIDTH);
    }

    /**
     * @return how far it is away from the trigger along its box
     */
    int depth(Cell cell) {
        return Math.abs(get(cell).along(cell) - get(cell).along(start.cell()));
    }

    /**
     * One chamber after another, each in strips along its longer side: outwards while placing what is below the feet, to walk on
     * it, and back while closing the space above it. If everything is above or below, there and back takes turns instead.
     *
     * @param shared whether several bots work next to each other in every chamber, then each of them only has its own part
     */
    Comparator<Cell> order(boolean shared) {
        Map<Box, Double> distances = new HashMap<>();
        boxes.forEach((cell, box) -> distances.merge(box, cell.distanceSquared(new Cell(start.cell().x(), cell.y(), start.cell().z())), Math::min));
        Map<Cell, int[]> places = new HashMap<>();
        new HashSet<>(boxes.values()).forEach(box -> places.putAll(places(box, shared ? Integer.MAX_VALUE : STRIP_WIDTH)));
        return Comparator.<Cell>comparingDouble(cell -> distances.get(get(cell)))
                .thenComparing(cell -> get(cell).id())
                .thenComparing(places::get, Arrays::compare);
    }

    /**
     * @return what to compare one after another to get the order within the chamber
     */
    private Map<Cell, int[]> places(Box box, int width) {
        int feet = floors.get(box);
        IntSummaryStatistics heights = box.cells().stream().mapToInt(Cell::y).summaryStatistics();
        IntSummaryStatistics length = box.cells().stream().mapToInt(box::along).summaryStatistics();
        int entrance = box.along(start.cell());
        boolean lowerEnd = Math.abs(entrance - length.getMin()) <= Math.abs(entrance - length.getMax());
        // The space above can be narrower than the floor
        Map<Integer, Integer> floor = strips(box, width, cell -> cell.y() < feet);
        Map<Integer, Integer> space = strips(box, width, cell -> cell.y() >= feet);
        boolean allBelow = heights.getMax() < feet;
        // Nobody needs the space of the TNT to stand in
        boolean allAbove = isHanging(box);

        int strips = Collections.max((allBelow ? floor : space).values()) + 1;
        // The bots walk on everything below a strip while they load it
        Map<Integer, Integer> under = new HashMap<>();
        space.forEach((slice, strip) -> under.merge(strip, floor.getOrDefault(slice, strip), Math::max));

        Map<Cell, int[]> places = new HashMap<>();
        for (Cell cell : box.cells()) {
            boolean above = cell.y() >= feet;
            int strip = (above ? space : floor).get(box.slice(cell));
            int height = above ? -cell.y() : cell.y();
            if (allBelow || (allAbove && strips > 1)) {
                int distance = lowerEnd ? box.along(cell) - length.getMin() : length.getMax() - box.along(cell);
                // The last strip above ends at the trigger
                boolean outwards = allBelow ? strip % 2 == 0 : (strips - strip) % 2 == 0;
                places.put(cell, new int[]{strip, outwards ? distance : -distance, height});
            } else {
                // The trigger can be next to the chamber, then one side comes after the other
                int half = box.along(cell) < entrance ? 0 : 1;
                int depth = depth(cell);
                places.put(cell, above ? new int[]{under.get(strip), 1, strip, -half, -depth, height} : new int[]{strip, 0, strip, half, depth, height});
            }
        }
        return places;
    }

    /**
     * @return in which strip each slice of the part is, the one next to the trigger is the first
     */
    private Map<Integer, Integer> strips(Box box, int width, Predicate<Cell> part) {
        IntSummaryStatistics slices = box.cells().stream().filter(part).mapToInt(box::slice).summaryStatistics();
        int side = box.slice(start.cell());
        boolean lowerSide = Math.abs(side - slices.getMin()) <= Math.abs(side - slices.getMax());
        Map<Integer, Integer> strips = new HashMap<>();
        for (int slice = slices.getMin(); slice <= slices.getMax(); slice++) {
            strips.put(slice, (lowerSide ? slice - slices.getMin() : slices.getMax() - slice) / width);
        }
        return strips;
    }

    /**
     * @param alongX whether that is its longer side, bots work next to each other along it
     */
    record Box(int id, Set<Cell> cells, boolean alongX) {

        /**
         * @return which slice it is in if the box is cut along its longer side, which gives the biggest ones
         */
        int slice(Cell cell) {
            return alongX ? cell.z() : cell.x();
        }

        /**
         * @return where it is along the longer side
         */
        private int along(Cell cell) {
            return alongX ? cell.x() : cell.z();
        }

        private int capacity() {
            int slices = (int) cells.stream().map(this::slice).distinct().count();
            return Math.min(slices, Math.max(1, cells.size() / (MIN_SPLIT / 2)));
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return id;
        }
    }
}
