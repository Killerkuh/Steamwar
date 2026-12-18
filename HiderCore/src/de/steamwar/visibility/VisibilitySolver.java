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
import java.util.function.IntConsumer;

/**
 * Conservative exterior visibility solver for a region (never misses a visible block, air included).
 * {@link #solve} and {@link #update} are single-threaded per instance; {@link #isVisible(int)} is thread-safe.
 */
public interface VisibilitySolver extends AutoCloseable {

    /**
     * Full solve from scratch. {@code targets} restricts the searched cells if non-null.
     */
    void solve(OcclusionGrid grid, BitSet targets);

    /**
     * Incremental update after faces opened (monotonic); invokes {@code newlyVisible} once per newly visible index.
     */
    void update(OcclusionGrid grid, int[] opened, IntConsumer newlyVisible);

    /**
     * @return whether the block was visible after the last solve or update
     */
    boolean isVisible(int index);

    /**
     * @return visible block count
     */
    int visibleCount();

    /**
     * Releases solver resources; must not be used afterwards.
     */
    @Override
    default void close() {
    }
}
