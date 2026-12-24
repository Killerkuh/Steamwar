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

/**
 * Decides which blocks of the hull get the accent color.
 * New paints have to be appended, the ordinal is part of the {@link Blueprint} code.
 */
public enum Paint {
    PLAIN {
        @Override
        boolean isAccent(double x, double y, double side, double length, double height, int variation) {
            return false;
        }
    },
    STRIPE {
        @Override
        boolean isAccent(double x, double y, double side, double length, double height, int variation) {
            double level = y / height;
            return level > 0.62 && level < 0.78;
        }
    },
    BANDS {
        @Override
        boolean isAccent(double x, double y, double side, double length, double height, int variation) {
            double bands = 4 + variation % 4;
            return Math.floorMod((long) Math.floor(x / length * bands * 2), 2L) == 1;
        }
    },
    DAZZLE {
        @Override
        boolean isAccent(double x, double y, double side, double length, double height, int variation) {
            // The dazzle camouflage of the First World War: stripes that change direction and width between sections
            double section = x / length * (5 + variation % 3);
            int index = (int) Math.floor(section);
            double slope = (index % 2 == 0 ? 1 : -1) * (0.6 + noise(index, 1, variation));
            double width = Math.max(4, height * (0.35 + 0.35 * noise(index, 2, variation)));
            return Math.floorMod((long) Math.floor((x + (y + side) * slope) / width * 2), 2L) == 1;
        }
    },
    CAMOUFLAGE {
        @Override
        boolean isAccent(double x, double y, double side, double length, double height, int variation) {
            double scale = Math.max(3, height * 0.22);
            return smoothNoise(x / scale / 1.6, (y + side) / scale, variation) > 0.53;
        }
    };

    abstract boolean isAccent(double x, double y, double side, double length, double height, int variation);

    private static double smoothNoise(double x, double y, int seed) {
        int gridX = (int) Math.floor(x);
        int gridY = (int) Math.floor(y);
        double partX = smooth(x - gridX);
        double partY = smooth(y - gridY);
        double lower = lerp(noise(gridX, gridY, seed), noise(gridX + 1, gridY, seed), partX);
        double upper = lerp(noise(gridX, gridY + 1, seed), noise(gridX + 1, gridY + 1, seed), partX);
        return lerp(lower, upper, partY);
    }

    private static double smooth(double value) {
        return value * value * (3 - 2 * value);
    }

    private static double lerp(double from, double to, double part) {
        return from + (to - from) * part;
    }

    /**
     * @return a value from 0 to 1 that is always the same for the same arguments
     */
    private static double noise(int x, int y, int seed) {
        int hash = x * 374761393 + y * 668265263 + seed * 1274126177;
        hash = (hash ^ (hash >>> 13)) * 1103515245;
        hash ^= hash >>> 16;
        return (hash & 0xFFFF) / 65535.0;
    }
}
