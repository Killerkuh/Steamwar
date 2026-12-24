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

package de.steamwar.bausystem.features.shipyard;

import de.steamwar.bausystem.features.shipyard.hull.Blueprint;
import de.steamwar.bausystem.features.shipyard.hull.BowDirection;
import de.steamwar.bausystem.features.shipyard.hull.VoxelModel;
import de.steamwar.bausystem.region.Point;
import de.steamwar.bausystem.region.Region;

import java.util.List;

/**
 * A blueprint fitted into the build area of a region.
 *
 * @param origin       the lowest corner of the hull in the world
 * @param boxes        the blocks of the hull, ordered from the bottom to the top
 * @param miniature    the same hull with fewer blocks if it is large, as nobody sees that many details on a hologram
 */
record ShipyardPlan(Blueprint blueprint, Point origin, VoxelModel model, List<VoxelModel.Box> boxes, VoxelModel miniature, List<VoxelModel.Box> miniatureBoxes) {

    private static final double MAX_MINIATURE_SIZE = 96;

    /**
     * The space a hull can use, read on the main thread as {@link #create} runs on another one.
     */
    record Dock(Point min, Point max, int waterDepth) {

        static Dock of(Region region) {
            Region.Area area = region.getBuildArea();
            return new Dock(area.getMinPoint(false), area.getMaxPoint(false), region.getGameModeConfig().Arena.WaterDepth);
        }

        int sizeX() {
            return max.getX() - min.getX() + 1;
        }

        int sizeY() {
            return max.getY() - min.getY() + 1;
        }

        int sizeZ() {
            return max.getZ() - min.getZ() + 1;
        }
    }

    /**
     * Does not use the world, so it can run on any thread.
     */
    static ShipyardPlan create(Blueprint blueprint, BowDirection direction, Dock dock) {
        int availableLength = direction.isAlongX() ? dock.sizeX() : dock.sizeZ();
        int availableWidth = direction.isAlongX() ? dock.sizeZ() : dock.sizeX();
        int length = Blueprint.scale(availableLength, blueprint.length());
        int width = Blueprint.scale(availableWidth, blueprint.width());
        // Otherwise the hull cannot be in the middle of the build area
        if ((availableWidth - width) % 2 != 0) width++;
        int height = Blueprint.scale(dock.sizeY(), blueprint.height());

        VoxelModel model = generate(blueprint, direction, length, height, width, dock.waterDepth());
        double scale = Math.min(1, MAX_MINIATURE_SIZE / Math.max(length, Math.max(height, width)));
        VoxelModel miniature = scale == 1 ? model : generate(blueprint, direction, scaled(length, scale), scaled(height, scale), scaled(width, scale), (int) Math.round(dock.waterDepth() * scale));

        Point origin = dock.min().add(
                (dock.sizeX() - model.sizeX()) / 2,
                blueprint.shape().isFlying() ? (dock.sizeY() - model.sizeY()) / 2 : 0,
                (dock.sizeZ() - model.sizeZ()) / 2
        );
        return new ShipyardPlan(blueprint, origin, model, model.toBoxes(), miniature, miniature.toBoxes());
    }

    private static VoxelModel generate(Blueprint blueprint, BowDirection direction, int length, int height, int width, int waterDepth) {
        return blueprint.shape().generate(blueprint, length, height, width, waterDepth).turn(direction);
    }

    private static int scaled(int size, double scale) {
        return Math.max(1, (int) Math.round(size * scale));
    }
}
