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

final class TankShape implements HullShape.ShapeGenerator {

    @Override
    public double draw(HullCanvas canvas, Blueprint blueprint) {
        double height = canvas.height;
        double beam = canvas.beam;
        double sharpness = blueprint.bow() / (double) Blueprint.MAX_FORM;
        double body = canvas.length * 0.84;
        double trackHeight = height * 0.4;
        double trackInside = beam * 0.62;
        double hullTop = Math.round(height * 0.52);

        tracks(canvas, body, trackHeight, trackInside);

        double hullBottom = Math.max(1, Math.round(height * 0.1));
        double edge = hullBottom + (hullTop - hullBottom) * 0.55;
        canvas.fill(HullPart.HULL, 0, body, hullBottom, hullTop, (x, y, side) -> {
            if (y < hullBottom || y > hullTop) return false;
            // Above the tracks the hull reaches over them
            if (side > trackInside + 0.5 && y < trackHeight) return false;
            double fromEdge = y > edge ? (y - edge) / (hullTop - edge) : (edge - y) / (edge - hullBottom);
            double front = body - body * (y > edge ? 0.08 + 0.22 * sharpness : 0.1) * fromEdge;
            double back = body * (y > edge ? 0.03 : 0.08) * fromEdge;
            return x <= front && x >= back;
        });
        double skirt = Math.max(1, Math.round(trackHeight * 0.3));
        canvas.sideBox(HullPart.ACCENT, body * 0.06, body * 0.94, trackHeight - skirt, trackHeight + 1, beam - 1, beam);
        canvas.recolor(HullPart.HULL, HullPart.DECK, (x, y, side) -> y > hullTop - 1 && x < body * 0.22 && side < beam * 0.5 && Math.floorMod((long) x, 2L) == 0);

        double lightY = Math.floor(edge);
        canvas.sideBox(HullPart.LIGHT, body - 2, body, lightY, lightY + 1, Math.floor(beam * 0.45), Math.floor(beam * 0.45) + 1);

        turret(canvas, blueprint, body, hullTop);
        return hullTop;
    }

    private static void tracks(HullCanvas canvas, double body, double trackHeight, double trackInside) {
        double radius = trackHeight / 2;
        double front = body - radius;
        canvas.fill(HullPart.DETAIL, 0, body, 0, trackHeight, (x, y, side) -> {
            if (side < trackInside) return false;
            double outside = Math.max(0, Math.max(radius - x, x - front));
            return Math.hypot(outside, y - radius) <= radius;
        });

        double wheel = Math.max(1, radius * 0.62);
        int wheels = Math.max(2, (int) (body / (wheel * 2.5)));
        double spacing = (front - radius) / (wheels - 1);
        for (int i = 0; i < wheels; i++) {
            double wheelX = radius + i * spacing;
            canvas.fill(HullPart.STRUCTURE, wheelX - wheel, wheelX + wheel, radius - wheel, radius + wheel, (x, y, side) -> {
                double distance = Math.hypot(x - wheelX, y - radius);
                return side > canvas.beam - 1 && distance <= wheel && (wheel < 2.5 || distance > 0.8);
            });
        }
    }

    private static void turret(HullCanvas canvas, Blueprint blueprint, double body, double hullTop) {
        double length = canvas.length;
        double height = canvas.height;
        double size = 0.8 + 0.1 * blueprint.tower();
        double turretX = body * (0.42 + 0.02 * (blueprint.variation() % 4));
        double turretLength = body * 0.25 * size;
        double turretWidth = canvas.beam * 0.68 * size;
        double turretTop = Math.round(hullTop + height * 0.26 * size);
        canvas.fill(HullPart.HULL, turretX - turretLength, turretX + turretLength, hullTop, turretTop, (x, y, side) -> {
            double level = (y - hullTop) / (turretTop - hullTop);
            if (level < 0 || level > 1) return false;
            double shrink = 1 - 0.28 * level;
            double position = Math.abs(x - turretX) / (turretLength * shrink);
            return Math.pow(position, 2.6) + Math.pow(side / (turretWidth * shrink), 2.6) <= 1;
        });

        double barrelY = hullTop + (turretTop - hullTop) * 0.45;
        double barrel = Math.max(0.9, Math.min(height, canvas.beam * 2) * 0.045);
        double barrelStart = turretX + turretLength * 0.5;
        double barrelEnd = length;
        canvas.horizontalCylinder(HullPart.STRUCTURE, barrelStart, turretX + turretLength * 1.15, barrelY, 0, barrel * 2);
        canvas.horizontalCylinder(HullPart.DETAIL, barrelStart, barrelEnd, barrelY, 0, barrel);
        double brake = Math.max(2, length * 0.05);
        canvas.horizontalCylinder(HullPart.ACCENT, barrelEnd - brake, barrelEnd - 1, barrelY, 0, barrel * 1.6);

        double hatch = Math.max(1, turretWidth * 0.3);
        double hatchX = turretX - turretLength * 0.15;
        double hatchTop = turretTop + Math.max(2, height * 0.06);
        canvas.verticalCylinder(HullPart.STRUCTURE, hatchX, 0, hatch, turretTop - 1, hatchTop);
        canvas.recolor(HullPart.STRUCTURE, HullPart.GLASS, (x, y, side) -> y > turretTop && y < turretTop + 1 && x > hatchX && Math.hypot(x - hatchX, side) > hatch - 1.2 && Math.hypot(x - hatchX, side) <= hatch);

        double antennaX = Math.floor(turretX - turretLength * 0.55);
        double antennaSide = Math.floor(turretWidth * 0.35);
        canvas.sideBox(HullPart.DETAIL, antennaX, antennaX + 1, turretTop - 1, height * (0.86 + 0.14 * (blueprint.variation() / 4 % 2)), antennaSide, antennaSide + 0.9);
    }
}
