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

package de.steamwar.lobby.tabletop;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * Covers all visible voxels of a grid with as few boxes as possible, so that few entities are needed to show them.
 */
class VoxelMesh<T> {

    record Change<T>(Collection<VoxelBox<T>> removed, List<VoxelBox<T>> added) {
    }

    private final VoxelGrid<T> grid;
    private final Set<VoxelBox<T>> boxes = new HashSet<>();

    VoxelMesh(VoxelGrid<T> grid) {
        this.grid = grid;
    }

    /**
     * Adapts the boxes to the grid. Boxes that still fit are kept.
     */
    Change<T> update() {
        BitSet pending = new BitSet();
        grid.exposedVoxels().forEach(voxel -> pending.set(grid.index(voxel.x(), voxel.y(), voxel.z())));

        List<VoxelBox<T>> removed = new ArrayList<>();
        for (VoxelBox<T> box : boxes) {
            if (fits(box)) {
                forEachIndex(box, pending::clear);
            } else {
                removed.add(box);
            }
        }
        removed.forEach(boxes::remove);

        List<VoxelBox<T>> added = new ArrayList<>();
        for (int y = 0; y < grid.sizeY; y++) {
            for (int z = 0; z < grid.sizeZ; z++) {
                for (int x = 0; x < grid.sizeX; x++) {
                    if (!pending.get(grid.index(x, y, z))) continue;

                    VoxelBox<T> box = largestBox(x, y, z, pending);
                    forEachIndex(box, pending::clear);
                    added.add(box);
                }
            }
        }
        boxes.addAll(added);
        return new Change<>(removed, added);
    }

    private VoxelBox<T> largestBox(int x, int y, int z, BitSet pending) {
        VoxelBox<T> box = new VoxelBox<>(x, y, z, 1, 1, 1, grid.get(x, y, z));
        while (true) {
            VoxelBox<T> wider = new VoxelBox<>(x, y, z, box.sizeX() + 1, box.sizeY(), box.sizeZ(), box.material());
            if (!isPending(wider, pending)) break;
            box = wider;
        }
        while (true) {
            VoxelBox<T> deeper = new VoxelBox<>(x, y, z, box.sizeX(), box.sizeY(), box.sizeZ() + 1, box.material());
            if (!isPending(deeper, pending)) break;
            box = deeper;
        }
        while (true) {
            VoxelBox<T> higher = new VoxelBox<>(x, y, z, box.sizeX(), box.sizeY() + 1, box.sizeZ(), box.material());
            if (!isPending(higher, pending)) break;
            box = higher;
        }
        return box;
    }

    private boolean isPending(VoxelBox<T> box, BitSet pending) {
        if (!fits(box)) return false;

        boolean[] allPending = {true};
        forEachIndex(box, index -> allPending[0] &= pending.get(index));
        return allPending[0];
    }

    private boolean fits(VoxelBox<T> box) {
        for (int x = box.x(); x < box.x() + box.sizeX(); x++) {
            for (int y = box.y(); y < box.y() + box.sizeY(); y++) {
                for (int z = box.z(); z < box.z() + box.sizeZ(); z++) {
                    if (!box.material().equals(grid.get(x, y, z))) return false;
                }
            }
        }
        return true;
    }

    private void forEachIndex(VoxelBox<T> box, IntConsumer consumer) {
        for (int x = box.x(); x < box.x() + box.sizeX(); x++) {
            for (int y = box.y(); y < box.y() + box.sizeY(); y++) {
                for (int z = box.z(); z < box.z() + box.sizeZ(); z++) {
                    consumer.accept(grid.index(x, y, z));
                }
            }
        }
    }
}
