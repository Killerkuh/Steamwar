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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.*;
import java.util.function.Predicate;

/**
 * In which order blocks have to be placed, so that none of them is in the way of the others, locks up the bot or would
 * float. See {@link LoadPlanner}.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
class LoadOrder {

    /** Nothing is known, everything can be tried */
    static final LoadOrder ANY = new LoadOrder(cell -> true, null, Set.of());

    private final Predicate<Cell> anchored;
    /** Where the bot stands to trigger the cannon, null if that is unknown */
    @Getter
    private final Stand start;
    /** Blocks nobody fits on top of, because the machine is in the way */
    @Getter
    private final Set<Cell> roofed;
    /** The highest layer has to be placed first */
    private final Map<Cell, Integer> layers = new HashMap<>();
    /** The same for chambers in which several bots work next to each other */
    @Getter
    private LoadOrder shared = this;
    /** From where a block can be placed without getting locked up */
    private final Map<Cell, Set<Cell>> stands = new HashMap<>();

    /** Which blocks of other chambers nobody could reach anymore after the block was placed */
    private final Map<Cell, Set<Cell>> hidden = new HashMap<>();

    LoadOrder withShared(LoadOrder shared) {
        this.shared = shared;
        return this;
    }

    void forget(Set<Cell> cells) {
        layers.keySet().removeAll(cells);
        stands.keySet().removeAll(cells);
    }

    void put(Cell cell, int layer) {
        layers.put(cell, layer);
    }

    void put(Cell cell, int layer, Set<Cell> from) {
        put(cell, layer);
        stands.put(cell, from);
    }

    void allowEverywhere(int lowest, int highest) {
        stands.keySet().removeIf(cell -> cell.y() >= lowest && cell.y() <= highest);
    }

    void hide(Cell cell, Set<Cell> behind) {
        hidden.computeIfAbsent(cell, key -> new HashSet<>()).addAll(behind);
    }

    /**
     * @return blocks of other chambers which have to be placed before the block, also if somebody else does that
     */
    Set<Cell> getHidden(Cell cell) {
        return hidden.getOrDefault(cell, Set.of());
    }

    int layer(Cell cell) {
        return layers.getOrDefault(cell, 0);
    }

    /**
     * @param isPlaced whether another block is already there
     */
    boolean isHeld(Cell cell, Predicate<Cell> isPlaced) {
        return anchored.test(cell) || cell.neighbours().anyMatch(isPlaced);
    }

    boolean allows(Cell cell, Cell stand) {
        Set<Cell> allowed = stands.get(cell);
        return allowed == null || allowed.contains(stand);
    }
}
