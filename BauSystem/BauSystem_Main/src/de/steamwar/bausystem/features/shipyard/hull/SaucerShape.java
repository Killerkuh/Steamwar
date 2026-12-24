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

final class SaucerShape implements HullShape.ShapeGenerator {

    @Override
    public double draw(HullCanvas canvas, Blueprint blueprint) {
        double radiusX = canvas.length / 2;
        double radiusSide = canvas.beam;
        double height = canvas.height;
        double sharpness = blueprint.bow() / (double) Blueprint.MAX_FORM;
        double rimY = Math.floor(height * 0.42);
        double upper = height * 0.24;
        double lower = height * 0.26;
        // Below 1 the disc gets a thin rim, above it is bulbous
        double power = 2.4 - 1.5 * sharpness;

        canvas.fill(HullPart.HULL, 0, canvas.length, rimY - lower, rimY + upper + 1, (x, y, side) -> {
            double distance = Math.hypot((x - radiusX) / radiusX, side / radiusSide);
            if (distance > 1) return false;
            double thickness = 1 - Math.pow(distance, power);
            return y < rimY + 1 + upper * thickness && y > rimY - lower * thickness;
        });
        double ring = Math.max(1.2, Math.min(radiusX, radiusSide) * 0.08);
        double inner = 1 - ring / Math.min(radiusX, radiusSide);
        canvas.fill(HullPart.ACCENT, 0, canvas.length, rimY, rimY + 1, (x, y, side) -> {
            double distance = Math.hypot((x - radiusX) / radiusX, side / radiusSide);
            return distance <= 1 && distance >= inner;
        });
        int lights = 6 + blueprint.variation() % 4 * 2;
        canvas.recolor(HullPart.ACCENT, HullPart.LIGHT, (x, y, side) -> {
            double angle = Math.atan2(side / radiusSide, (x - radiusX) / radiusX) / Math.PI * lights;
            return Math.abs(angle - Math.round(angle)) < 0.17;
        });

        double domeSize = 0.26 + 0.04 * blueprint.tower();
        double domeBase = Math.floor(rimY + 1 + upper * 0.75);
        double domeHeight = Math.max(2, (height - domeBase) * (0.6 + 0.1 * blueprint.tower()));
        double collar = domeSize * 1.2;
        canvas.fill(HullPart.STRUCTURE, 0, canvas.length, rimY, domeBase + 1, (x, y, side) ->
                y > rimY + 1 && Math.hypot((x - radiusX) / radiusX, side / radiusSide) <= collar);
        canvas.fill(HullPart.GLASS, 0, canvas.length, domeBase + 1, height, (x, y, side) -> {
            double distance = Math.hypot((x - radiusX) / radiusX, side / radiusSide) / domeSize;
            return distance * distance + HullCanvas.square((y - domeBase - 1) / domeHeight) <= 1;
        });

        double reactor = 0.24;
        canvas.fill(HullPart.LIGHT, 0, canvas.length, rimY - lower - 1, rimY, (x, y, side) -> {
            double distance = Math.hypot((x - radiusX) / radiusX, side / radiusSide);
            return y > rimY - lower - 1 && distance <= reactor && distance >= reactor * 0.6;
        });

        legs(canvas, blueprint, radiusX, radiusSide, rimY);
        return rimY + upper;
    }

    private static void legs(HullCanvas canvas, Blueprint blueprint, double radiusX, double radiusSide, double rimY) {
        double thickness = Math.max(0.75, Math.min(radiusX, radiusSide) * 0.045);
        double spread = blueprint.variation() / 4 % 2 == 0 ? 0.25 : 0.12;
        for (int direction : new int[]{-1, 1}) {
            double footX = radiusX + direction * radiusX * 0.45;
            double footSide = radiusSide * 0.45;
            canvas.fill(HullPart.DETAIL, 0, canvas.length, 0, rimY, (x, y, side) -> {
                double level = 1 - y / rimY;
                return Math.hypot(x - footX - direction * radiusX * spread * level, side - footSide - radiusSide * spread * level) <= thickness;
            });
            canvas.verticalCylinder(HullPart.ACCENT, footX + direction * radiusX * spread, footSide + radiusSide * spread, thickness * 2.2, 0, 1);
        }
    }
}
