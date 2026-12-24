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

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.features.shipyard.hull.Blueprint;
import de.steamwar.bausystem.features.shipyard.hull.HullShape;
import de.steamwar.bausystem.features.shipyard.hull.Paint;
import de.steamwar.bausystem.features.shipyard.hull.Palette;
import lombok.AllArgsConstructor;
import org.bukkit.entity.Player;

import java.util.function.BiFunction;

/**
 * The properties of a {@link Blueprint} that can be changed at the console, in the order of the rows.
 */
@AllArgsConstructor
enum ShipyardSetting {
    SHAPE((blueprint, step) -> blueprint.withShape(next(HullShape.values(), blueprint.shape(), step)),
            (blueprint, player) -> BauSystem.MESSAGE.parse("SHIPYARD_SHAPE_" + blueprint.shape().name(), player)),
    PALETTE((blueprint, step) -> blueprint.withPalette(next(Palette.values(), blueprint.palette(), step)),
            (blueprint, player) -> BauSystem.MESSAGE.parse("SHIPYARD_PALETTE_" + blueprint.palette().name(), player)),
    PAINT((blueprint, step) -> blueprint.withPaint(next(Paint.values(), blueprint.paint(), step)),
            (blueprint, player) -> BauSystem.MESSAGE.parse("SHIPYARD_PAINT_" + blueprint.paint().name(), player)),
    LENGTH((blueprint, step) -> blueprint.withLength(next(Blueprint.MAX_SIZE, blueprint.length(), step)),
            (blueprint, player) -> percent(blueprint.length())),
    WIDTH((blueprint, step) -> blueprint.withWidth(next(Blueprint.MAX_SIZE, blueprint.width(), step)),
            (blueprint, player) -> percent(blueprint.width())),
    HEIGHT((blueprint, step) -> blueprint.withHeight(next(Blueprint.MAX_SIZE, blueprint.height(), step)),
            (blueprint, player) -> percent(blueprint.height())),
    BOW((blueprint, step) -> blueprint.withBow(next(Blueprint.MAX_FORM, blueprint.bow(), step)),
            (blueprint, player) -> level(blueprint.bow(), Blueprint.MAX_FORM)),
    TOWER((blueprint, step) -> blueprint.withTower(next(Blueprint.MAX_FORM, blueprint.tower(), step)),
            (blueprint, player) -> level(blueprint.tower(), Blueprint.MAX_FORM)),
    VARIATION((blueprint, step) -> blueprint.withVariation(next(Blueprint.MAX_VARIATION, blueprint.variation(), step)),
            (blueprint, player) -> level(blueprint.variation(), Blueprint.MAX_VARIATION));

    private final BiFunction<Blueprint, Integer, Blueprint> change;
    private final BiFunction<Blueprint, Player, String> value;

    Blueprint change(Blueprint blueprint, int step) {
        return change.apply(blueprint, step);
    }

    String text(Blueprint blueprint, Player player) {
        return BauSystem.MESSAGE.parse("SHIPYARD_SETTING_" + name(), player, value.apply(blueprint, player));
    }

    static <T extends Enum<T>> T next(T[] values, T current, int step) {
        return values[Math.floorMod(current.ordinal() + step, values.length)];
    }

    private static int next(int max, int current, int step) {
        return Math.floorMod(current + step, max + 1);
    }

    private static String percent(int size) {
        return Blueprint.scale(100, size) + "%";
    }

    private static String level(int value, int max) {
        return (value + 1) + "/" + (max + 1);
    }
}
