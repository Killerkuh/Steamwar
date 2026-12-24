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

/**
 * Draws the shapes of a hull. The front points to positive x and everything is mirrored at the middle of the width,
 * so shapes only get the distance to the middle, called side.
 */
final class HullCanvas {

    /**
     * All coordinates are the ones of the middle of a block.
     */
    @FunctionalInterface
    interface Solid {
        boolean contains(double x, double y, double side);
    }

    final double length;
    final double height;
    /**
     * Distance from the middle to the outside.
     */
    final double beam;
    private final VoxelModel model;

    HullCanvas(int length, int height, int width) {
        this.length = length;
        this.height = height;
        this.beam = width / 2.0;
        this.model = new VoxelModel(length, height, width);
    }

    VoxelModel model() {
        return model;
    }

    void fill(HullPart part, Solid solid) {
        fill(part, 0, length, 0, height, solid);
    }

    /**
     * Only checks the blocks in the given range, so small shapes are fast on large hulls.
     */
    void fill(HullPart part, double fromX, double toX, double fromY, double toY, Solid solid) {
        int startX = Math.max(0, (int) Math.floor(fromX));
        int endX = Math.min(model.sizeX(), (int) Math.ceil(toX));
        int startY = Math.max(0, (int) Math.floor(fromY));
        int endY = Math.min(model.sizeY(), (int) Math.ceil(toY));
        for (int y = startY; y < endY; y++) {
            for (int x = startX; x < endX; x++) {
                for (int z = 0; z < (model.sizeZ() + 1) / 2; z++) {
                    if (solid.contains(x + 0.5, y + 0.5, side(z))) setMirrored(x, y, z, part);
                }
            }
        }
    }

    /**
     * @param halfWidth the box is always at least as wide as the middle of the hull
     */
    void box(HullPart part, double fromX, double toX, double fromY, double toY, double halfWidth) {
        sideBox(part, fromX, toX, fromY, toY, 0, halfWidth);
    }

    void sideBox(HullPart part, double fromX, double toX, double fromY, double toY, double fromSide, double toSide) {
        double outside = Math.max(toSide, fromSide + 0.6);
        fill(part, fromX, toX, fromY, toY, (x, y, side) -> x >= fromX && x <= toX && y >= fromY && y <= toY && side >= fromSide && side < outside);
    }

    void verticalCylinder(HullPart part, double centerX, double centerSide, double radius, double fromY, double toY) {
        fill(part, centerX - radius, centerX + radius, fromY, toY, (x, y, side) ->
                y >= fromY && y <= toY && Math.hypot(x - centerX, side - centerSide) <= radius);
    }

    void horizontalCylinder(HullPart part, double fromX, double toX, double centerY, double centerSide, double radius) {
        fill(part, fromX, toX, centerY - radius, centerY + radius, (x, y, side) ->
                x >= fromX && x <= toX && Math.hypot(y - centerY, side - centerSide) <= radius);
    }

    void ellipsoid(HullPart part, double centerX, double centerY, double centerSide, double radiusX, double radiusY, double radiusSide) {
        fill(part, centerX - radiusX, centerX + radiusX, centerY - radiusY, centerY + radiusY, (x, y, side) ->
                square((x - centerX) / radiusX) + square((y - centerY) / radiusY) + square((side - centerSide) / radiusSide) <= 1);
    }

    /**
     * Colors blocks of the hull that are already there.
     */
    void recolor(HullPart from, HullPart to, Solid solid) {
        for (int y = 0; y < model.sizeY(); y++) {
            for (int x = 0; x < model.sizeX(); x++) {
                for (int z = 0; z < (model.sizeZ() + 1) / 2; z++) {
                    if (model.get(x, y, z) == from && solid.contains(x + 0.5, y + 0.5, side(z))) setMirrored(x, y, z, to);
                }
            }
        }
    }

    /**
     * Puts a window or light in the outermost block of both sides, if that block is of the given part.
     */
    void recolorOutermost(int x, int y, HullPart from, HullPart to) {
        for (int z = 0; z < (model.sizeZ() + 1) / 2; z++) {
            HullPart part = model.get(x, y, z);
            if (part == HullPart.AIR) continue;
            if (part == from) setMirrored(x, y, z, to);
            return;
        }
    }

    private double side(int z) {
        return (model.sizeZ() - 1) / 2.0 - z;
    }

    private void setMirrored(int x, int y, int z, HullPart part) {
        model.set(x, y, z, part);
        model.set(x, y, model.sizeZ() - 1 - z, part);
    }

    static double square(double value) {
        return value * value;
    }
}
