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

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntity;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * The visible miniature of one side.
 */
class Miniature {

    /**
     * Miniatures are built up from bottom to top, which also spreads the packets over multiple ticks.
     */
    private static final int BOXES_PER_TICK = 10;

    /**
     * Share of the voxels a direct hit should destroy. The size of explosions depends on the size of the miniature,
     * so that small and large ones withstand the same number of hits.
     */
    private static final double DAMAGE_PER_HIT = 0.035;
    private static final double MAGAZINE_FACTOR = 1.5;

    record Damage(List<Vec> blasted, List<Vec> collapsed, Vec magazine) {
    }

    private final TableGeometry geometry;
    private final VoxelGrid<Material> grid;
    private final Placement placement;
    private final double blastRadius;
    private final VoxelMesh<Material> mesh;
    private final Map<VoxelBox<Material>, RBlockDisplay> displays = new HashMap<>();
    private final List<VoxelBox<Material>> buildQueue;

    Miniature(TableGeometry geometry, int side, VoxelGrid<Material> template) {
        this.geometry = geometry;
        this.grid = template.copy();
        this.grid.placeMagazine(Material.TNT);
        this.placement = Placement.of(side, grid);
        this.mesh = new VoxelMesh<>(grid);
        this.buildQueue = new ArrayList<>(mesh.update().added());

        // Hits are at the surface, so only half of the sphere is inside the miniature
        double volume = 2 * DAMAGE_PER_HIT * grid.count();
        this.blastRadius = Math.cbrt(volume * 3 / (4 * Math.PI));
    }

    void build() {
        List<VoxelBox<Material>> next = buildQueue.subList(0, Math.min(BOXES_PER_TICK, buildQueue.size()));
        next.forEach(this::show);
        next.clear();
    }

    void finishBuild() {
        buildQueue.forEach(this::show);
        buildQueue.clear();
    }

    void remove() {
        displays.values().forEach(REntity::die);
        displays.clear();
        buildQueue.clear();
    }

    double intact() {
        return grid.intact();
    }

    boolean isHit(Vec point) {
        Vec position = placement.toGrid(point);
        return grid.get((int) Math.floor(position.x()), (int) Math.floor(position.y()), (int) Math.floor(position.z())) != null;
    }

    /**
     * @return a random visible point of the miniature
     */
    Vec randomTarget(RandomGenerator random) {
        List<VoxelGrid.Voxel<Material>> voxels = grid.exposedVoxels();
        if (voxels.isEmpty()) return placement.toTable(placement.sizeX() / 2.0, 0, placement.sizeZ() / 2.0);
        return center(voxels.get(random.nextInt(voxels.size())));
    }

    Damage explode(Vec point, RandomGenerator random) {
        Vec position = placement.toGrid(point);
        List<VoxelGrid.Voxel<Material>> blasted = grid.explode(position.x(), position.y(), position.z(), blastRadius, random);
        VoxelGrid.Voxel<Material> magazine = grid.detonateMagazine(blasted);
        if (magazine != null) {
            blasted.addAll(grid.explode(magazine.x() + 0.5, magazine.y() + 0.5, magazine.z() + 0.5, blastRadius * MAGAZINE_FACTOR, random));
        }

        Damage damage = new Damage(centers(blasted), centers(grid.collapse()), magazine == null ? null : center(magazine));
        if (!blasted.isEmpty()) updateDisplays();
        return damage;
    }

    /**
     * Blows up everything that is left.
     */
    List<Vec> destroy() {
        List<VoxelGrid.Voxel<Material>> voxels = grid.voxels();
        voxels.forEach(voxel -> grid.set(voxel.x(), voxel.y(), voxel.z(), null));
        updateDisplays();
        return centers(voxels);
    }

    private void updateDisplays() {
        VoxelMesh.Change<Material> change = mesh.update();
        for (VoxelBox<Material> box : change.removed()) {
            RBlockDisplay display = displays.remove(box);
            if (display != null) display.die();
        }
        change.added().forEach(this::show);
    }

    private void show(VoxelBox<Material> box) {
        Vec corner1 = placement.toTable(box.x(), box.y(), box.z());
        Vec corner2 = placement.toTable(box.x() + box.sizeX(), box.y() + box.sizeY(), box.z() + box.sizeZ());
        displays.put(box, geometry.showBox(corner1, corner2, box.material()));
    }

    private List<Vec> centers(List<VoxelGrid.Voxel<Material>> voxels) {
        return voxels.stream().map(this::center).toList();
    }

    private Vec center(VoxelGrid.Voxel<Material> voxel) {
        return placement.toTable(voxel.x() + 0.5, voxel.y() + 0.5, voxel.z() + 0.5);
    }
}
