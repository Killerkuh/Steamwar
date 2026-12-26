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

package de.steamwar.bausystem.features.crew;

import lombok.experimental.UtilityClass;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits long descriptions of items, the client would show them as one very wide line.
 */
@UtilityClass
class Lore {

    /** Without colors. Longer words are not split */
    private static final int WIDTH = 40;
    private static final char COLOR = '§';
    /** Bold and so on, which are added to the color instead of replacing it */
    private static final String FORMATS = "klmno";

    List<String> split(List<String> lines) {
        return lines.stream().flatMap(line -> split(line).stream()).toList();
    }

    List<String> split(String line) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        String color = "";
        int width = 0;
        for (String word : line.split(" ")) {
            int length = length(word);
            if (width > 0 && width + 1 + length > WIDTH) {
                lines.add(current.toString());
                current = new StringBuilder(color);
                width = 0;
            } else if (!current.isEmpty()) {
                current.append(' ');
                width++;
            }
            current.append(word);
            width += length;
            color = colorAfter(color, word);
        }
        lines.add(current.toString());
        return lines;
    }

    private static int length(String word) {
        return word.length() - 2 * (int) word.chars().filter(character -> character == COLOR).count();
    }

    /**
     * Every line begins without a color.
     */
    private static String colorAfter(String color, String word) {
        String after = color;
        for (int i = word.indexOf(COLOR); i != -1 && i + 1 < word.length(); i = word.indexOf(COLOR, i + 2)) {
            String code = word.substring(i, i + 2);
            after = FORMATS.indexOf(word.charAt(i + 1)) == -1 ? code : after + code;
        }
        return after;
    }
}
