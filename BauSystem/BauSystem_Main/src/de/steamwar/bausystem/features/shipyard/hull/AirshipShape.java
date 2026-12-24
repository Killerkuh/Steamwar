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

final class AirshipShape implements HullShape.ShapeGenerator {

    @Override
    public double draw(HullCanvas canvas, Blueprint blueprint) {
        double length = canvas.length;
        double height = canvas.height;
        double beam = canvas.beam;
        double sharpness = blueprint.bow() / (double) Blueprint.MAX_FORM;
        double radiusY = height * (0.4 - 0.015 * blueprint.tower());
        double centerY = height - radiusY;

        double nosePower = 3 - 1.3 * sharpness;
        double noseStart = 0.72 - 0.17 * sharpness;
        canvas.fill(HullPart.HULL, 0, length, centerY - radiusY, height, (x, y, side) -> {
            double scale = profile(x / length, noseStart, nosePower);
            return scale > 0 && HullCanvas.square((y - centerY) / (radiusY * scale)) + HullCanvas.square(side / (beam * scale)) <= 1;
        });
        // Nose cap for the mooring mast
        canvas.recolor(HullPart.HULL, HullPart.DETAIL, (x, y, side) -> x > length * 0.97 && Math.hypot(y - centerY, side) < Math.min(beam, radiusY) * 0.3);

        fins(canvas, centerY, radiusY);

        double gondolaTop = centerY - radiusY * 0.85;
        double gondolaHeight = Math.max(3, height * (0.14 + 0.025 * blueprint.tower()));
        double gondolaBottom = Math.max(0, gondolaTop - gondolaHeight);
        double gondolaX = length * (0.52 + 0.02 * (blueprint.variation() % 4));
        double gondolaLength = Math.max(2, length * (0.12 + 0.03 * blueprint.tower()));
        double gondolaWidth = Math.max(1, beam * 0.32);
        HullCanvas.Solid gondola = (x, y, side) -> {
            double position = (x - gondolaX) / gondolaLength;
            double level = (y - gondolaBottom) / (gondolaTop - gondolaBottom);
            if (Math.abs(position) > 1 || level < 0 || y > gondolaTop) return false;
            double outline = position > 0 ? Math.sqrt(1 - Math.pow(position, 3)) : 1 - 0.4 * position * position;
            return side <= gondolaWidth * outline * Math.pow(level, 0.3) && position <= 0.75 + 0.25 * level;
        };
        canvas.fill(HullPart.STRUCTURE, gondolaX - gondolaLength, gondolaX + gondolaLength, gondolaBottom, gondolaTop, gondola);
        double floor = Math.max(1, Math.round((gondolaTop - gondolaBottom) * 0.25));
        canvas.recolor(HullPart.STRUCTURE, HullPart.KEEL, (x, y, side) -> y < gondolaBottom + floor);
        double windows = Math.floor(gondolaBottom + (gondolaTop - gondolaBottom) * 0.55);
        canvas.recolor(HullPart.STRUCTURE, HullPart.GLASS, (x, y, side) -> {
            if (y < windows || y > windows + Math.max(1, gondolaHeight * 0.2)) return false;
            boolean outside = !gondola.contains(x + 1, y, side) || !gondola.contains(x, y, side + 1);
            return outside && (x > gondolaX + gondolaLength * 0.6 || Math.floorMod((long) x, 4L) != 0);
        });

        engines(canvas, blueprint, centerY, radiusY, gondolaX);

        canvas.box(HullPart.LIGHT, gondolaX + gondolaLength * 0.4, gondolaX + gondolaLength * 0.4 + 1, gondolaBottom, gondolaBottom + 1, 0.6);
        return height;
    }

    private static double profile(double position, double noseStart, double nosePower) {
        if (position > noseStart) {
            double front = (position - noseStart) / (1 - noseStart);
            return Math.sqrt(Math.max(0, 1 - Math.pow(front, nosePower)));
        }
        double back = Math.max(0, (0.6 - position) / 0.6);
        return Math.max(0, 1 - 0.95 * Math.pow(back, 2.3));
    }

    private static void fins(HullCanvas canvas, double centerY, double radiusY) {
        double length = canvas.length;
        double start = length * 0.02;
        double end = length * 0.2;
        double thickness = Math.max(0.6, canvas.beam * 0.05);
        canvas.fill(HullPart.ACCENT, start, end, 0, canvas.height, (x, y, side) -> {
            double level = Math.abs(y - centerY) / radiusY;
            return side < thickness && level <= 0.95 && x >= start + length * 0.02 * level && x <= end - (end - start) * 0.65 * level;
        });
        double finY = Math.floor(centerY);
        canvas.fill(HullPart.ACCENT, start, end, finY, finY + 1, (x, y, side) -> {
            double level = side / canvas.beam;
            return level <= 0.95 && x >= start + length * 0.02 * level && x <= end - (end - start) * 0.65 * level;
        });
    }

    private static void engines(HullCanvas canvas, Blueprint blueprint, double centerY, double radiusY, double gondolaX) {
        int pairs = 1 + blueprint.variation() / 4 % 2;
        double podRadius = Math.max(1, Math.min(canvas.beam, canvas.height) * 0.1);
        double podLength = Math.max(1.5, canvas.length * 0.045);
        double podSide = canvas.beam * 0.72;
        double podY = Math.max(podRadius, centerY - radiusY * 0.95);
        for (int i = 0; i < pairs; i++) {
            double podX = gondolaX - canvas.length * (0.02 + 0.2 * i);
            canvas.sideBox(HullPart.DETAIL, podX - 0.5, podX + 0.5, podY, centerY - radiusY * 0.3, podSide - 0.5, podSide + 0.5);
            canvas.ellipsoid(HullPart.STRUCTURE, podX, podY, podSide, podLength, podRadius, podRadius);
            double propeller = podRadius * 1.7;
            double propellerX = Math.floor(podX - podLength);
            canvas.fill(HullPart.DETAIL, propellerX, propellerX + 1, podY - propeller, podY + propeller, (x, y, side) -> {
                double up = Math.abs(y - podY);
                double out = Math.abs(side - podSide);
                return up <= propeller && out < 0.6 || out <= propeller && up < 0.6;
            });
        }
    }
}
