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

import lombok.With;

import java.util.Locale;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Everything that defines a generated hull. Two equal blueprints always result in the same hull,
 * so a blueprint can be shared as the short code of {@link #toCode()}.
 *
 * @param length    how much of the available length is used, 0 to {@link #MAX_SIZE}
 * @param width     how much of the available width is used, 0 to {@link #MAX_SIZE}
 * @param height    how much of the available height is used, 0 to {@link #MAX_SIZE}
 * @param bow       how sharp the front is, 0 to {@link #MAX_FORM}
 * @param tower     how large the superstructure is, 0 to {@link #MAX_FORM}
 * @param variation changes the details, 0 to {@link #MAX_VARIATION}
 */
@With
public record Blueprint(HullShape shape, Palette palette, Paint paint, int length, int width, int height, int bow, int tower, int variation) {

    public static final int MAX_SIZE = 6;
    public static final int MAX_FORM = 4;
    public static final int MAX_VARIATION = 31;

    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int CODE_LENGTH = 7;
    private static final int CHECKSUM_BITS = 5;

    private static final String[] NAMES = {
            "Kraken", "Leviathan", "Nautilus", "Poseidon", "Valkyrie", "Tempest", "Hydra", "Behemoth",
            "Fenrir", "Orion", "Phoenix", "Hyperion", "Medusa", "Typhon", "Nemesis", "Colossus",
            "Odin", "Banshee", "Triton", "Cerberus", "Icarus", "Artemis", "Ragnarok", "Atlas",
            "Pandora", "Chimera", "Vulcan", "Basilisk", "Helios", "Scylla", "Prometheus", "Aurora"
    };

    private static final HullShape[] SHAPES = HullShape.values();
    private static final Palette[] PALETTES = Palette.values();
    private static final Paint[] PAINTS = Paint.values();

    public static Blueprint random(RandomGenerator random) {
        return new Blueprint(
                SHAPES[random.nextInt(SHAPES.length)],
                PALETTES[random.nextInt(PALETTES.length)],
                PAINTS[random.nextInt(PAINTS.length)],
                random.nextInt(MAX_SIZE - 2, MAX_SIZE + 1),
                random.nextInt(MAX_SIZE - 3, MAX_SIZE + 1),
                random.nextInt(MAX_SIZE - 2, MAX_SIZE + 1),
                random.nextInt(MAX_FORM + 1),
                random.nextInt(MAX_FORM + 1),
                random.nextInt(MAX_VARIATION + 1)
        );
    }

    /**
     * @return the blocks to use of the available blocks for one of the sizes of this blueprint
     */
    public static int scale(int available, int size) {
        return Math.max(1, (int) Math.round(available * (0.4 + 0.6 * size / MAX_SIZE)));
    }

    /**
     * @return the name the hull is christened with, always the same for the same blueprint
     */
    public String name() {
        return NAMES[Math.floorMod(toCode().hashCode(), NAMES.length)];
    }

    public String toCode() {
        long bits = shape.ordinal();
        bits = bits << 4 | palette.ordinal();
        bits = bits << 3 | paint.ordinal();
        bits = bits << 3 | length;
        bits = bits << 3 | width;
        bits = bits << 3 | height;
        bits = bits << 3 | bow;
        bits = bits << 3 | tower;
        bits = bits << 5 | variation;
        bits = bits << CHECKSUM_BITS | checksum(bits);

        StringBuilder code = new StringBuilder();
        for (int i = CODE_LENGTH - 1; i >= 0; i--) {
            code.append(ALPHABET.charAt((int) (bits >> i * 5 & 31)));
        }
        return code.toString();
    }

    /**
     * @return empty if the code is mistyped
     */
    public static Optional<Blueprint> fromCode(String code) {
        if (code.length() != CODE_LENGTH) return Optional.empty();

        long bits = 0;
        for (char c : code.toUpperCase(Locale.ROOT).toCharArray()) {
            int value = ALPHABET.indexOf(c);
            if (value == -1) return Optional.empty();
            bits = bits << 5 | value;
        }

        long content = bits >> CHECKSUM_BITS;
        if (checksum(content) != (bits & 31)) return Optional.empty();

        int variation = (int) (content & 31);
        int tower = (int) (content >> 5 & 7);
        int bow = (int) (content >> 8 & 7);
        int height = (int) (content >> 11 & 7);
        int width = (int) (content >> 14 & 7);
        int length = (int) (content >> 17 & 7);
        int paint = (int) (content >> 20 & 7);
        int palette = (int) (content >> 23 & 15);
        int shape = (int) (content >> 27 & 7);
        if (length > MAX_SIZE || width > MAX_SIZE || height > MAX_SIZE || bow > MAX_FORM || tower > MAX_FORM) return Optional.empty();
        if (paint >= PAINTS.length || palette >= PALETTES.length || shape >= SHAPES.length) return Optional.empty();
        return Optional.of(new Blueprint(SHAPES[shape], PALETTES[palette], PAINTS[paint], length, width, height, bow, tower, variation));
    }

    private static long checksum(long content) {
        // 5 is no divisor of 37, so every single wrong or swapped character changes the sum
        long sum = 7;
        for (long rest = content; rest != 0; rest >>= 5) {
            sum = (sum * 5 + (rest & 31)) % 37;
        }
        return sum & 31;
    }
}
