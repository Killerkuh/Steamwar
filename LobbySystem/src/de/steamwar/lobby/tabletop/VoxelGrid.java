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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * The blocks of a miniature. Seen from behind the miniature, x goes to the left, y up and z to the front.
 *
 * @param <T> material of a voxel
 */
class VoxelGrid<T> {

    record Voxel<T>(int x, int y, int z, T material) {
    }

    private static final int[][] NEIGHBOURS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    final int sizeX;
    final int sizeY;
    final int sizeZ;
    private final Object[] cells;
    private final BitSet magazine;
    private int count;
    private int initialCount;

    VoxelGrid(int sizeX, int sizeY, int sizeZ) {
        this(sizeX, sizeY, sizeZ, new Object[sizeX * sizeY * sizeZ], new BitSet());
    }

    private VoxelGrid(int sizeX, int sizeY, int sizeZ, Object[] cells, BitSet magazine) {
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.cells = cells;
        this.magazine = magazine;
    }

    /**
     * @return an independent copy, whose current state counts as undamaged
     */
    VoxelGrid<T> copy() {
        VoxelGrid<T> copy = new VoxelGrid<>(sizeX, sizeY, sizeZ, cells.clone(), (BitSet) magazine.clone());
        copy.count = count;
        copy.initialCount = count;
        return copy;
    }

    int index(int x, int y, int z) {
        return x + sizeX * (z + sizeZ * y);
    }

    private Voxel<T> voxel(int index) {
        int x = index % sizeX;
        int z = index / sizeX % sizeZ;
        int y = index / sizeX / sizeZ;
        return new Voxel<>(x, y, z, get(x, y, z));
    }

    /**
     * @return the material or {@code null} if there is no voxel
     */
    @SuppressWarnings("unchecked")
    T get(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) return null;
        return (T) cells[index(x, y, z)];
    }

    void set(int x, int y, int z, T material) {
        int index = index(x, y, z);
        if (cells[index] != null) count--;
        if (material != null) count++;
        cells[index] = material;
        initialCount = Math.max(initialCount, count);
    }

    int count() {
        return count;
    }

    /**
     * @return share of the voxels that are still there, from 0 to 1
     */
    double intact() {
        return initialCount == 0 ? 0 : (double) count / initialCount;
    }

    /**
     * @return whether the voxel exists and at least one side of it is not covered by another voxel
     */
    boolean isExposed(int x, int y, int z) {
        if (get(x, y, z) == null) return false;
        for (int[] side : NEIGHBOURS) {
            if (get(x + side[0], y + side[1], z + side[2]) == null) return true;
        }
        return false;
    }

    List<Voxel<T>> voxels() {
        List<Voxel<T>> voxels = new ArrayList<>(count);
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] != null) voxels.add(voxel(i));
        }
        return voxels;
    }

    List<Voxel<T>> exposedVoxels() {
        List<Voxel<T>> voxels = voxels();
        voxels.removeIf(voxel -> !isExposed(voxel.x(), voxel.y(), voxel.z()));
        return voxels;
    }

    /**
     * Hides a magazine in the middle of the miniature, which explodes when it is hit.
     */
    void placeMagazine(T material) {
        magazine.clear();
        List<Voxel<T>> voxels = voxels();
        double centerX = voxels.stream().mapToInt(Voxel::x).average().orElse(0);
        double centerZ = voxels.stream().mapToInt(Voxel::z).average().orElse(0);
        double centerY = voxels.stream().mapToInt(Voxel::y).average().orElse(0);

        Voxel<T> center = null;
        double best = Double.MAX_VALUE;
        for (Voxel<T> voxel : voxels) {
            double distance = square(voxel.x() - centerX) + square(voxel.y() - centerY) + square(voxel.z() - centerZ);
            if (distance < best) {
                best = distance;
                center = voxel;
            }
        }
        if (center == null) return;

        placeMagazine(center.x(), center.y(), center.z(), material);
        for (int[] side : NEIGHBOURS) {
            placeMagazine(center.x() + side[0], center.y() + side[1], center.z() + side[2], material);
        }
    }

    private void placeMagazine(int x, int y, int z, T material) {
        if (get(x, y, z) == null) return;
        set(x, y, z, material);
        magazine.set(index(x, y, z));
    }

    /**
     * Removes the voxels around the given point. The edge of the crater is random.
     *
     * @return the removed voxels
     */
    List<Voxel<T>> explode(double x, double y, double z, double radius, RandomGenerator random) {
        List<Voxel<T>> removed = new ArrayList<>();
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == null) continue;

            Voxel<T> voxel = voxel(i);
            double distance = Math.sqrt(square(voxel.x() + 0.5 - x) + square(voxel.y() + 0.5 - y) + square(voxel.z() + 0.5 - z));
            if (distance > radius * (0.85 + 0.3 * random.nextDouble())) continue;

            removed.add(voxel);
        }
        removed.forEach(voxel -> set(voxel.x(), voxel.y(), voxel.z(), null));
        return removed;
    }

    /**
     * @return the center of the magazine if one of the voxels belongs to it. This only happens once per magazine.
     */
    Voxel<T> detonateMagazine(List<Voxel<T>> removed) {
        for (Voxel<T> voxel : removed) {
            if (!magazine.get(index(voxel.x(), voxel.y(), voxel.z()))) continue;

            magazine.clear();
            return voxel;
        }
        return null;
    }

    /**
     * Removes all voxels which are no longer connected to the lowest layer.
     *
     * @return the removed voxels
     */
    List<Voxel<T>> collapse() {
        BitSet supported = new BitSet(cells.length);
        for (int i = 0; i < sizeX * sizeZ; i++) {
            if (cells[i] != null && !supported.get(i)) markConnected(i, supported);
        }

        List<Voxel<T>> removed = voxels();
        removed.removeIf(voxel -> supported.get(index(voxel.x(), voxel.y(), voxel.z())));
        removed.forEach(voxel -> set(voxel.x(), voxel.y(), voxel.z(), null));
        return removed;
    }

    /**
     * @return a new grid that only contains the largest connected part, cropped to its size
     */
    VoxelGrid<T> largestPart() {
        BitSet visited = new BitSet(cells.length);
        BitSet largest = new BitSet();
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == null || visited.get(i)) continue;

            BitSet part = new BitSet(cells.length);
            markConnected(i, part);
            visited.or(part);
            if (part.cardinality() > largest.cardinality()) largest = part;
        }
        if (largest.isEmpty()) return new VoxelGrid<>(0, 0, 0);

        List<Voxel<T>> voxels = largest.stream().mapToObj(this::voxel).toList();
        int minX = voxels.stream().mapToInt(Voxel::x).min().orElseThrow();
        int minY = voxels.stream().mapToInt(Voxel::y).min().orElseThrow();
        int minZ = voxels.stream().mapToInt(Voxel::z).min().orElseThrow();
        VoxelGrid<T> cropped = new VoxelGrid<>(
                voxels.stream().mapToInt(Voxel::x).max().orElseThrow() - minX + 1,
                voxels.stream().mapToInt(Voxel::y).max().orElseThrow() - minY + 1,
                voxels.stream().mapToInt(Voxel::z).max().orElseThrow() - minZ + 1
        );
        voxels.forEach(voxel -> cropped.set(voxel.x() - minX, voxel.y() - minY, voxel.z() - minZ, voxel.material()));
        return cropped;
    }

    /**
     * Marks everything connected to the start, voxels that only share an edge or a corner count as connected.
     */
    private void markConnected(int start, BitSet marked) {
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(start);
        marked.set(start);
        while (!queue.isEmpty()) {
            Voxel<T> voxel = voxel(queue.poll());
            for (int x = voxel.x() - 1; x <= voxel.x() + 1; x++) {
                for (int y = voxel.y() - 1; y <= voxel.y() + 1; y++) {
                    for (int z = voxel.z() - 1; z <= voxel.z() + 1; z++) {
                        if (get(x, y, z) == null || marked.get(index(x, y, z))) continue;
                        marked.set(index(x, y, z));
                        queue.add(index(x, y, z));
                    }
                }
            }
        }
    }

    private static double square(double value) {
        return value * value;
    }
}
