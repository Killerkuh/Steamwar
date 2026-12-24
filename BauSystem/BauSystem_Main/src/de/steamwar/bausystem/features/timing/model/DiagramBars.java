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

package de.steamwar.bausystem.features.timing.model;

import lombok.AllArgsConstructor;

import java.util.List;
import java.util.function.Function;

/**
 * Draws the lines of a diagram as text. The font is not monospaced, so every column uses the same character and only
 * the colors differ.
 */
@AllArgsConstructor
public enum DiagramBars {
    MEASUREMENT("§8", "§e", "§c"),
    REFERENCE("§8", "§3", "§b");

    private static final char BAR = '▌';
    private static final String SHORTENED = "§0";

    private final String rest;
    private final String switched;
    private final String fired;

    public String draw(Diagram diagram, Track track) {
        return draw(diagram.getColumns(), column -> switch (track.cell(column.tick())) {
            case REST -> rest;
            case SWITCHED -> switched;
            case FIRED -> fired;
        });
    }

    /**
     * Marks every fifth and tenth tick
     */
    public static String drawRuler(Diagram diagram) {
        return draw(diagram.getColumns(), column -> {
            if (column.tick() % 10 == 0) return "§f";
            return column.tick() % 5 == 0 ? "§7" : "§8";
        });
    }

    private static String draw(List<Diagram.Column> columns, Function<Diagram.Column, String> colors) {
        StringBuilder bars = new StringBuilder();
        String lastColor = null;
        for (Diagram.Column column : columns) {
            String color = column.isShortened() ? SHORTENED : colors.apply(column);
            if (!color.equals(lastColor)) bars.append(color);
            lastColor = color;
            bars.append(BAR);
        }
        return bars.toString();
    }
}
