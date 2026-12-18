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

package de.steamwar.visibility;

/**
 * The faces of a block that are fully covered and stop rays, one bit per face.
 * The layout is the one of the VoxelVis library, so the masks are passed on unchanged.
 */
public final class Faces {

    public static final int NEG_X = 1;
    public static final int POS_X = 1 << 1;
    public static final int NEG_Y = 1 << 2;
    public static final int POS_Y = 1 << 3;
    public static final int NEG_Z = 1 << 4;
    public static final int POS_Z = 1 << 5;

    public static final int NONE = 0;
    public static final int ALL = 0b111111;

    private Faces() {
    }

    /**
     * @return the bit of the face in the single-axis direction
     */
    public static int face(int dx, int dy, int dz) {
        if (dx != 0) return dx > 0 ? POS_X : NEG_X;
        if (dy != 0) return dy > 0 ? POS_Y : NEG_Y;
        return dz > 0 ? POS_Z : NEG_Z;
    }
}
