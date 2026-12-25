/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.lobby.map;

import org.bukkit.ChatColor;
import org.bukkit.map.MapFont;
import org.bukkit.map.MinecraftFont;

import java.text.Normalizer;
import java.util.Arrays;

/**
 * Draws a {@link Slide} directly in map colors, so no dithering is needed.
 */
class SlideCanvas {

    static final int WIDTH = 7 * 128;
    static final int HEIGHT = 4 * 128;

    static final int BACKGROUND = 0x191919;
    static final int PANEL = 0x353535;
    static final int WHITE = 0xFFFFFF;
    static final int GRAY = 0xA0A0A0;
    static final int YELLOW = 0xFFFF55;

    private static final String COLOR_CODES = "0123456789abcdef";
    // Dark colors are lighter than in chat to be readable on the background, red and gold are adjusted to the map colors
    private static final int[] COLORS = {
            0x707070, 0x5555FF, 0x00AA00, 0x00AAAA, 0xB02020, 0xAA00AA, 0xD87F33, 0xAAAAAA,
            0x808080, 0x7777FF, 0x55FF55, 0x55FFFF, 0xFF3030, 0xFF55FF, 0xFFFF55, 0xFFFFFF
    };

    private final byte[] pixels = new byte[WIDTH * HEIGHT];

    SlideCanvas() {
        fill(0, 0, WIDTH, HEIGHT, BACKGROUND);
    }

    byte[] pixels() {
        return pixels;
    }

    void fill(int x, int y, int width, int height, int rgb) {
        byte color = mapColor(rgb);
        int fromX = Math.clamp(x, 0, WIDTH);
        int toX = Math.clamp(x + width, 0, WIDTH);
        for (int row = Math.max(y, 0); row < Math.min(y + height, HEIGHT); row++) {
            Arrays.fill(pixels, row * WIDTH + fromX, row * WIDTH + toX, color);
        }
    }

    /**
     * @param text may contain legacy color codes, rgb is the color until the first one
     */
    void text(String text, int x, int y, int scale, int rgb) {
        int color = rgb;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == ChatColor.COLOR_CHAR && i + 1 < text.length()) {
                i++;
                int code = COLOR_CODES.indexOf(Character.toLowerCase(text.charAt(i)));
                if (code != -1) color = COLORS[code];
                continue;
            }

            MapFont.CharacterSprite sprite = sprite(text.charAt(i));
            for (int row = 0; row < sprite.getHeight(); row++) {
                for (int column = 0; column < sprite.getWidth(); column++) {
                    if (sprite.get(row, column)) fill(x + column * scale, y + row * scale, scale, scale, color);
                }
            }
            x += (sprite.getWidth() + 1) * scale;
        }
    }

    void centeredText(String text, int centerX, int y, int scale, int rgb) {
        text(text, centerX - textWidth(text, scale) / 2, y, scale, rgb);
    }

    void rightAlignedText(String text, int rightX, int y, int scale, int rgb) {
        text(text, rightX - textWidth(text, scale), y, scale, rgb);
    }

    /**
     * @param pixels rgb colors of a square image, row by row
     */
    void image(int[] pixels, int size, int x, int y, int scale) {
        for (int i = 0; i < pixels.length; i++) {
            fill(x + i % size * scale, y + i / size * scale, scale, scale, pixels[i]);
        }
    }

    /**
     * @return the color of the color code at the start of the text, white without one
     */
    static int startColor(String text) {
        if (text.length() < 2 || text.charAt(0) != ChatColor.COLOR_CHAR) return WHITE;
        int code = COLOR_CODES.indexOf(Character.toLowerCase(text.charAt(1)));
        return code != -1 ? COLORS[code] : WHITE;
    }

    static int textWidth(String text, int scale) {
        return ChatColor.stripColor(text).chars().map(c -> sprite((char) c).getWidth() + 1).sum() * scale;
    }

    /**
     * @return the biggest scale up to maxScale with which the text fits into the width
     */
    static int fittingScale(String text, int maxScale, int width) {
        return Math.clamp(width / Math.max(textWidth(text, 1), 1), 1, maxScale);
    }

    private static MapFont.CharacterSprite sprite(char c) {
        // The font contains wrong characters outside of ASCII, so umlauts are drawn without their dots
        char base = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
        MapFont.CharacterSprite sprite = base < 127 ? MinecraftFont.Font.getChar(base) : null;
        return sprite != null ? sprite : MinecraftFont.Font.getChar('?');
    }

    private static byte mapColor(int rgb) {
        return ColorInit.getColorByte(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF);
    }
}
