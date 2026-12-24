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

/**
 * Where the miniature of one side stands on the table.
 */
record Placement(int side, int sizeX, int sizeY, int sizeZ) {

    static final int TABLE_LENGTH = 56;
    static final int TABLE_WIDTH = 24;
    static final int MAX_SIZE_X = 15;
    static final int MAX_SIZE_Y = 11;
    static final int MAX_SIZE_Z = 13;

    private static final int FRONT = 14;
    private static final double MUZZLE_DISTANCE = 3;
    private static final double MUZZLE_HEIGHT = 1.5;

    static Placement of(int side, VoxelGrid<?> grid) {
        return new Placement(side, grid.sizeX, grid.sizeY, grid.sizeZ);
    }

    /**
     * @return 1 if the side looks towards positive x, -1 otherwise
     */
    static int forward(int side) {
        return side == 0 ? 1 : -1;
    }

    /**
     * Mirrors the x coordinate for the second side.
     */
    static double sideX(int side, double x) {
        return side == 0 ? x : TABLE_LENGTH - x;
    }

    static Vec cannon(int side) {
        return new Vec(sideX(side, FRONT + MUZZLE_DISTANCE), MUZZLE_HEIGHT, TABLE_WIDTH / 2.0);
    }

    static boolean isOnTable(Vec point) {
        return point.x() >= 0 && point.x() <= TABLE_LENGTH && point.z() >= 0 && point.z() <= TABLE_WIDTH;
    }

    Vec toTable(double x, double y, double z) {
        double offset = x - sizeX / 2.0;
        return new Vec(sideX(side, FRONT - sizeZ + z), y, TABLE_WIDTH / 2.0 - offset * forward(side));
    }

    Vec toGrid(Vec point) {
        double offset = (TABLE_WIDTH / 2.0 - point.z()) * forward(side);
        return new Vec(offset + sizeX / 2.0, point.y(), sideX(side, point.x()) - FRONT + sizeZ);
    }
}
