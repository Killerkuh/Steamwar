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

package de.steamwar.visibility;

import java.util.BitSet;

/**
 * One-off visibility queries.
 */
public final class Visibility {

    private Visibility() {
    }

    /**
     * Solves {@code grid} once and returns the subset of {@code targets} visible from outside.
     */
    public static BitSet visibleTargets(SolverType type, OcclusionGrid grid, boolean groundVisible, BitSet targets) {
        BitSet visible = new BitSet(grid.getRegion().volume());
        if (targets.isEmpty()) return visible;

        try (VisibilitySolver solver = type.create(grid.getRegion(), groundVisible)) {
            solver.solve(grid, targets);
            for (int index = targets.nextSetBit(0); index >= 0; index = targets.nextSetBit(index + 1)) {
                if (solver.isVisible(index)) visible.set(index);
            }
        }
        return visible;
    }
}
