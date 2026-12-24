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

final class SubmarineShape implements HullShape.ShapeGenerator {

    @Override
    public double draw(HullCanvas canvas, Blueprint blueprint) {
        double length = canvas.length;
        double height = canvas.height;
        double sharpness = blueprint.bow() / (double) Blueprint.MAX_FORM;
        double radiusY = height * 0.33;
        double radiusSide = canvas.beam;
        double centerY = radiusY;

        double noseStart = 0.88 - 0.25 * sharpness;
        double nosePower = 2.2 - 0.5 * sharpness;
        HullCanvas.Solid body = (x, y, side) -> {
            double scale = profile(x / length, noseStart, nosePower);
            return scale > 0 && HullCanvas.square((y - centerY) / (radiusY * scale)) + HullCanvas.square(side / (radiusSide * scale)) <= 1;
        };
        canvas.fill(HullPart.HULL, 0, length, 0, radiusY * 2, body);

        // Flat deck on top of the pressure hull
        double deck = Math.floor(radiusY * 1.9);
        canvas.fill(HullPart.DECK, length * 0.16, length * 0.86, centerY, deck + 1, (x, y, side) -> {
            double position = (x / length - 0.51) / 0.35;
            return y <= deck + 1 && y >= centerY && Math.abs(position) <= 1 && side <= radiusSide * 0.34 * Math.sqrt(1 - HullCanvas.square(position) * 0.8);
        });
        canvas.recolor(HullPart.DECK, HullPart.HULL, (x, y, side) -> y < deck);

        double towerSize = 0.6 + 0.1 * blueprint.tower();
        double sailX = length * (0.56 + 0.02 * (blueprint.variation() % 4));
        double sailLength = Math.max(2, length * 0.09 * (0.7 + 0.15 * blueprint.tower()));
        double sailWidth = Math.max(0.7, canvas.beam * 0.26);
        double sailTop = deck + (height - deck) * 0.62 * towerSize + 1;
        canvas.fill(HullPart.HULL, sailX - sailLength, sailX + sailLength, centerY, sailTop, (x, y, side) -> {
            double lean = Math.max(0, y - deck) * 0.12;
            double position = (x - sailX + lean) / sailLength;
            return y <= sailTop && Math.abs(position) <= 1 && side <= Math.max(0.6, sailWidth * wing(position));
        });
        double windows = Math.floor(sailTop - 2);
        canvas.fill(HullPart.GLASS, sailX, sailX + sailLength, windows, windows + 1, (x, y, side) -> {
            double position = (x - sailX + (y - deck) * 0.12) / sailLength;
            return position > 0.3 && position <= 1 && side <= Math.max(0.6, sailWidth * wing(position));
        });

        double planeY = Math.floor(deck + (sailTop - deck) * 0.5);
        canvas.fill(HullPart.ACCENT, sailX - sailLength, sailX + sailLength, planeY, planeY + 1, (x, y, side) ->
                side <= canvas.beam * 0.75 && Math.abs(x - sailX) <= sailLength * (0.5 - 0.25 * side / canvas.beam));

        int periscopes = 1 + blueprint.variation() / 4 % 3;
        for (int i = 0; i < periscopes; i++) {
            double periscopeX = Math.floor(sailX - sailLength * (0.1 + 0.3 * i));
            double top = Math.min(height, sailTop + (height - sailTop) * (1 - 0.3 * i));
            canvas.box(HullPart.DETAIL, periscopeX, periscopeX + 1, sailTop - 1, top, 0.6);
            if (i == 0) canvas.box(HullPart.LIGHT, periscopeX + 1, periscopeX + 2, top - 1, top, 0.6);
        }

        tail(canvas, centerY, radiusY, noseStart, nosePower);

        for (int x = (int) (length * 0.3); x < length * noseStart; x += 5) {
            canvas.recolorOutermost(x, (int) (centerY + radiusY * 0.35), HullPart.HULL, HullPart.LIGHT);
        }
        return radiusY * 2;
    }

    private static double profile(double position, double noseStart, double nosePower) {
        if (position > noseStart) {
            double front = (position - noseStart) / (1 - noseStart);
            return Math.sqrt(Math.max(0, 1 - Math.pow(front, nosePower)));
        }
        double back = Math.max(0, (0.38 - position) / 0.38);
        return 1 - 0.88 * Math.pow(back, 1.7);
    }

    /**
     * @return the width of a wing section from -1, the pointed back, to 1, the round front
     */
    private static double wing(double position) {
        if (position > 0.4) return Math.sqrt(Math.max(0, 1 - HullCanvas.square((position - 0.4) / 0.6)));
        return 1 - 0.8 * HullCanvas.square((0.4 - position) / 1.4);
    }

    private static void tail(HullCanvas canvas, double centerY, double radiusY, double noseStart, double nosePower) {
        double length = canvas.length;
        double finStart = length * 0.04;
        double finEnd = length * 0.15;
        canvas.fill(HullPart.ACCENT, finStart, finEnd, 0, centerY + radiusY * 1.25, (x, y, side) -> {
            double level = Math.abs(y - centerY) / (radiusY * 1.25);
            return side < 0.9 && x >= finStart && x <= finEnd - (finEnd - finStart) * 0.6 * level;
        });
        canvas.fill(HullPart.ACCENT, finStart, finEnd, centerY - 1, centerY + 1, (x, y, side) ->
                Math.abs(y - Math.floor(centerY) - 0.5) < 0.1 && x >= finStart && x <= finEnd - (finEnd - finStart) * 0.6 * side / canvas.beam);

        // Propeller at the end of the shaft
        double propeller = Math.max(1.5, Math.min(radiusY, canvas.beam) * 0.55);
        canvas.fill(HullPart.DETAIL, 0, Math.max(1, length * 0.012), centerY - propeller, centerY + propeller, (x, y, side) -> {
            double up = y - centerY;
            double distance = Math.hypot(up, side);
            return distance <= propeller && (distance < 1.2 || Math.cos(Math.atan2(up, side) * 6) > 0.1);
        });
        canvas.horizontalCylinder(HullPart.DETAIL, 0, finStart + 1, centerY, 0, Math.max(0.8, Math.min(radiusY, canvas.beam) * 0.1));
    }
}
