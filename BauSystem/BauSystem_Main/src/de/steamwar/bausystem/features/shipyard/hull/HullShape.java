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

package de.steamwar.bausystem.features.shipyard.hull;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * New shapes have to be appended, the ordinal is part of the {@link Blueprint} code.
 */
@AllArgsConstructor
public enum HullShape {
    WARSHIP(true, false, new WarshipShape()),
    SUBMARINE(true, false, new SubmarineShape()),
    AIRSHIP(false, true, new AirshipShape()),
    TANK(false, false, new TankShape()),
    SAUCER(false, false, new SaucerShape());

    /**
     * Whether the part of the hull below the water gets its own color.
     */
    @Getter
    private final boolean swimming;
    /**
     * Whether the hull is placed in the middle of the available height instead of on the ground.
     */
    @Getter
    private final boolean flying;
    private final ShapeGenerator generator;

    /**
     * Draws a hull of the size of the canvas.
     */
    @FunctionalInterface
    interface ShapeGenerator {

        /**
         * @return the height the hull without superstructures has, used to paint it
         */
        double draw(HullCanvas canvas, Blueprint blueprint);
    }

    /**
     * Does not use the world, so it can run on any thread.
     *
     * @param waterDepth the height of the hull that is below the water, 0 if there is no water
     */
    public VoxelModel generate(Blueprint blueprint, int length, int height, int width, int waterDepth) {
        HullCanvas canvas = new HullCanvas(length, height, width);
        double hullHeight = generator.draw(canvas, blueprint);
        canvas.recolor(HullPart.HULL, HullPart.ACCENT, (x, y, side) ->
                blueprint.paint().isAccent(x, y, side, length, hullHeight, blueprint.variation()));
        if (swimming) {
            int waterline = waterDepth > 0 ? waterDepth : (int) Math.round(hullHeight * 0.4);
            canvas.recolor(HullPart.HULL, HullPart.KEEL, (x, y, side) -> y < waterline);
            canvas.recolor(HullPart.ACCENT, HullPart.KEEL, (x, y, side) -> y < waterline);
        }
        return canvas.model().hollow();
    }
}
