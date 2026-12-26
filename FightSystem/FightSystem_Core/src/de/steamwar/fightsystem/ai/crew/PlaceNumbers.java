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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Numbers what a bot is going to place. Everything keeps its number while the bot follows its plan, so the lowest one is always
 * the next. They only begin with one again if the plan has changed.
 */
class PlaceNumbers {

    private Map<Cell, Integer> numbers = Map.of();

    /**
     * @param plan what is still missing, the next one first
     */
    Map<Cell, Integer> update(List<Cell> plan) {
        // Often only for a moment, the bot goes on with the same plan afterwards
        if (plan.isEmpty()) return Map.of();

        Map<Cell, Integer> next = new HashMap<>();
        int last = 0;
        for (Cell cell : plan) {
            int number = numbers.getOrDefault(cell, 0);
            if (number <= last) return begin(plan);

            next.put(cell, number);
            last = number;
        }
        numbers = next;
        return numbers;
    }

    private Map<Cell, Integer> begin(List<Cell> plan) {
        numbers = new HashMap<>();
        plan.forEach(cell -> numbers.put(cell, numbers.size() + 1));
        return numbers;
    }
}
