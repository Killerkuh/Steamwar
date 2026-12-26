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

import java.util.Collection;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Where nobody should be when a cannon fires, pistons may push into the space around the TNT and between it.
 */
class Chamber {

    /** Between more distant TNT there may be a corridor */
    private static final int MAX_GAP = 4;

    private final Set<Cell> columns;
    private final int bottom;
    private final int top;

    Chamber(Collection<Cell> tnt) {
        IntSummaryStatistics heights = tnt.stream().mapToInt(Cell::y).summaryStatistics();
        this.bottom = heights.getMin();
        this.top = heights.getMax();
        Set<Cell> found = tnt.stream().map(Chamber::column).collect(Collectors.toSet());
        // The second time also closes the gaps between what is only connected by the first one
        fillGaps(found);
        fillGaps(found);
        this.columns = found;
    }

    private static Cell column(Cell cell) {
        return new Cell(cell.x(), 0, cell.z());
    }

    private static void fillGaps(Set<Cell> columns) {
        for (Cell column : Set.copyOf(columns)) {
            fillGap(columns, column, 1, 0);
            fillGap(columns, column, 0, 1);
        }
    }

    private static void fillGap(Set<Cell> columns, Cell from, int x, int z) {
        Set<Cell> gap = new HashSet<>();
        for (int i = 1; i <= MAX_GAP + 1; i++) {
            Cell next = new Cell(from.x() + x * i, 0, from.z() + z * i);
            if (columns.contains(next)) {
                columns.addAll(gap);
                return;
            }
            gap.add(next);
        }
    }

    /**
     * @return whether the body of somebody standing there is in it, on top of the TNT counts as well
     */
    boolean contains(Cell feet) {
        return feet.y() >= bottom - 1 && feet.y() <= top + 1 && columns.contains(column(feet));
    }

    boolean contains(Stand stand) {
        return contains(stand.feetCell());
    }
}
