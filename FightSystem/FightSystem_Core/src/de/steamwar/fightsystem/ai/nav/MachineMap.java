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

package de.steamwar.fightsystem.ai.nav;

import de.steamwar.fightsystem.utils.Region;

/**
 * The undamaged machine including its surroundings, as every member of the crew knows it by heart.
 */
public class MachineMap implements BlockView {

    private final Region region;
    private final BlockShape[] shapes;

    public MachineMap(Region region, BlockView source) {
        this.region = region;
        this.shapes = new BlockShape[region.volume()];
        region.forEach((x, y, z) -> shapes[index(x, y, z)] = source.get(x, y, z));
    }

    public boolean contains(int x, int y, int z) {
        return region.inRegion(x, y, z);
    }

    @Override
    public BlockShape get(int x, int y, int z) {
        if (contains(x, y, z)) return shapes[index(x, y, z)];
        return region.in2dRegion(x, z) && y >= region.getMaxY() ? BlockShape.EMPTY : BlockShape.SOLID;
    }

    int volume() {
        return shapes.length;
    }

    /**
     * @return a different number below the volume for every block inside
     */
    int index(int x, int y, int z) {
        return ((x - region.getMinX()) * region.getSizeY() + y - region.getMinY()) * region.getSizeZ() + z - region.getMinZ();
    }
}
