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

final class WarshipShape implements HullShape.ShapeGenerator {

    @Override
    public double draw(HullCanvas canvas, Blueprint blueprint) {
        double length = canvas.length;
        double height = canvas.height;
        double beam = canvas.beam;
        int variation = blueprint.variation();
        double deck = Math.max(2, Math.round(height * 0.4));
        double sharpness = blueprint.bow() / (double) Blueprint.MAX_FORM;

        double bowStart = 0.74 - 0.28 * sharpness;
        double bowPower = 2.6 - 0.9 * sharpness;
        double rake = 0.05 + 0.09 * sharpness;
        HullCanvas.Solid hull = (x, y, side) -> {
            double top = deckHeight(x / length, deck, height);
            if (y > top + 1) return false;
            double level = Math.min(1, y / top);
            // The bow leans forward, so lower blocks are cut as if they were further in the front
            double front = Math.max(0, (x / length + rake * (1 - level) * (x / length) - bowStart) / (1 - bowStart));
            double stern = Math.max(0, (0.16 + 0.05 * (1 - level) - x / length) / 0.16);
            if (front >= 1) return false;
            double outline = beam * (1 - Math.pow(front, bowPower)) * (1 - 0.35 * stern * stern);
            double flare = Math.pow(level, 0.2 + 0.7 * front + 0.3 * stern);
            double outside = Math.max(0.6, outline * flare);
            if (y > top) {
                // Bulwark around the deck
                return side < outside && (side > outside - 1.1 || x > length - 2);
            }
            return side < outside;
        };
        canvas.fill(HullPart.HULL, 0, length, 0, deck + height * 0.12 + 2, hull);
        canvas.recolor(HullPart.HULL, HullPart.DECK, (x, y, side) -> y > deckHeight(x / length, deck, height) - 1 && !hull.contains(x, y + 1, side));

        for (int x = 3; x < length * 0.9; x += 4) {
            int y = (int) Math.round(deckHeight(x / length, deck, height) - Math.max(2, deck * 0.18));
            canvas.recolorOutermost(x, y, HullPart.HULL, HullPart.GLASS);
        }

        double towerSize = 0.6 + 0.1 * blueprint.tower();
        double room = height - deck;
        double centerX = length * (0.4 + 0.02 * (variation % 4));
        double tierHeight = Math.max(2, Math.round(room * 0.13));
        int tiers = 2 + blueprint.tower() / 2;
        double base = deck;
        double tierCenter = centerX;
        for (int tier = 0; tier < tiers; tier++) {
            double halfLength = Math.max(1.5, length * 0.15 * towerSize * (1 - 0.24 * tier));
            double halfWidth = Math.max(0.6, beam * 0.72 * towerSize * (1 - 0.18 * tier));
            tier(canvas, tierCenter, halfLength, halfWidth, tier == 0 ? base - 1 : base, base + tierHeight, tier == tiers - 1);
            base += tierHeight;
            tierCenter += length * 0.012;
        }

        // Conning tower with an open command post and the mast
        double towerHalf = Math.max(1, Math.min(length * 0.03, beam * 0.3));
        double towerTop = base + room * 0.12 * towerSize;
        canvas.box(HullPart.STRUCTURE, tierCenter - towerHalf, tierCenter + towerHalf, base, towerTop, towerHalf);
        canvas.box(HullPart.GLASS, tierCenter - towerHalf - 1, tierCenter + towerHalf + 1, towerTop, towerTop + 1, towerHalf + 1);
        canvas.box(HullPart.DETAIL, tierCenter - towerHalf - 1, tierCenter + towerHalf + 1, towerTop + 1, towerTop + 2, towerHalf + 1);
        double mastTop = Math.min(height - 1, towerTop + 2 + room * 0.35);
        canvas.box(HullPart.DETAIL, tierCenter - 0.5, tierCenter + 0.5, towerTop, mastTop, 0.6);
        canvas.box(HullPart.DETAIL, tierCenter - 0.5, tierCenter + 0.5, mastTop - 3, mastTop - 2, beam * 0.25);
        canvas.box(HullPart.LIGHT, tierCenter - 0.5, tierCenter + 0.5, mastTop, mastTop + 1, 0.6);

        funnels(canvas, centerX, deck, tierHeight, 1 + variation % 3, towerSize);
        turrets(canvas, blueprint, centerX, deck, towerSize);
        return deck;
    }

    /**
     * The deck rises towards the bow and a bit towards the stern.
     */
    private static double deckHeight(double position, double deck, double height) {
        double front = Math.max(0, (position - 0.55) / 0.45);
        double back = Math.max(0, (0.2 - position) / 0.2);
        return deck + Math.round(height * (0.1 * front * front + 0.03 * back * back));
    }

    private static void tier(HullCanvas canvas, double centerX, double halfLength, double halfWidth, double fromY, double toY, boolean bridge) {
        HullCanvas.Solid tier = (x, y, side) -> {
            if (y < fromY || y > toY || side >= halfWidth) return false;
            double position = (x - centerX) / halfLength;
            // The front is round, the back straight
            return position >= -1 && position <= 1 - 0.3 * HullCanvas.square(side / halfWidth);
        };
        canvas.fill(HullPart.STRUCTURE, centerX - halfLength, centerX + halfLength, fromY, toY, tier);
        double windows = toY - 1;
        canvas.fill(HullPart.GLASS, centerX - halfLength, centerX + halfLength, windows - 1, windows, (x, y, side) -> {
            if (!tier.contains(x, y, side)) return false;
            boolean outside = !tier.contains(x + 1, y, side) || !tier.contains(x, y, side + 1);
            return outside && (bridge && x > centerX || Math.floorMod((long) (x + side), 3L) != 0);
        });
    }

    private static void funnels(HullCanvas canvas, double centerX, double deck, double tierHeight, int count, double towerSize) {
        double radius = Math.max(1, Math.min(canvas.beam * 0.26, canvas.length * 0.026));
        double top = Math.min(canvas.height - 1, deck + (canvas.height - deck) * 0.62 * towerSize + tierHeight);
        for (int i = 0; i < count; i++) {
            double funnelX = centerX - canvas.length * (0.07 + 0.075 * i);
            double lean = radius * 0.8;
            canvas.fill(HullPart.STRUCTURE, funnelX - radius * 3, funnelX + radius * 2, deck, top, (x, y, side) -> {
                double middle = funnelX - lean * (y - deck) / (top - deck);
                return y >= deck - 1 && HullCanvas.square((x - middle) / 1.3) + HullCanvas.square(side) <= radius * radius;
            });
            double band = Math.max(1, (top - deck) * 0.12);
            canvas.recolor(HullPart.STRUCTURE, HullPart.DETAIL, (x, y, side) -> y > top - band && Math.abs(x - funnelX + lean) <= radius * 1.5 && side <= radius);
            canvas.recolor(HullPart.STRUCTURE, HullPart.ACCENT, (x, y, side) -> y > top - band * 2.5 && y < top - band && Math.abs(x - funnelX + lean) <= radius * 1.6 && side <= radius);
        }
    }

    private static void turrets(HullCanvas canvas, Blueprint blueprint, double centerX, double deck, double towerSize) {
        double radius = Math.min(canvas.beam * 0.42, canvas.length * 0.035);
        if (radius < 1.4) return;

        double spacing = radius * 3.3;
        double front = centerX + canvas.length * 0.17 * towerSize + radius * 1.5;
        turret(canvas, front, deck, radius, radius * 1.1, 1);
        turret(canvas, front + spacing, deck, radius, 0, 1);
        double back = canvas.length * 0.13;
        turret(canvas, back, deck, radius, 0, -1);
        if (blueprint.variation() / 4 % 2 == 1) {
            turret(canvas, back + spacing, deck, radius, radius * 1.1, -1);
        }
    }

    private static void turret(HullCanvas canvas, double centerX, double deck, double radius, double raise, int direction) {
        double base = deckHeight(centerX / canvas.length, deck, canvas.height) - 1;
        double bottom = base + 1 + raise;
        double houseHeight = Math.max(2, radius * 0.8);
        canvas.verticalCylinder(HullPart.STRUCTURE, centerX, 0, radius * 0.8, base, bottom);
        canvas.fill(HullPart.HULL, centerX - radius * 1.5, centerX + radius * 1.5, bottom, bottom + houseHeight, (x, y, side) -> {
            double along = (x - centerX) * direction;
            double level = (y - bottom) / houseHeight;
            return level >= 0 && level <= 1 && along >= -radius * 1.2 && along <= radius * (1.2 - 0.7 * level) && side <= radius * (1 - 0.15 * level);
        });
        double barrel = radius * 2.6;
        double from = direction > 0 ? centerX : centerX - barrel;
        double barrelY = Math.floor(bottom + houseHeight * 0.4);
        double offset = Math.max(1, radius * 0.45);
        canvas.sideBox(HullPart.DETAIL, from, from + barrel, barrelY, barrelY + 1, Math.floor(offset), Math.floor(offset) + 0.9);
    }
}
