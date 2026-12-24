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

package de.steamwar.fightsystem.detection;

import de.steamwar.detection.BlockPosition;
import de.steamwar.detection.Box;
import de.steamwar.detection.Direction;
import de.steamwar.detection.SchematicFrame;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.utils.Region;
import org.bukkit.Location;

/**
 * Converts between the arena and the types of the detection.
 */
public class DetectionGeometry {

    private DetectionGeometry() {
    }

    /**
     * @return the frame of the schematic the team pasted, it needs to have one
     */
    public static SchematicFrame frame(FightTeam team) {
        return new SchematicFrame(box(team.getFightSchematic().getPastedRegion()), team.getFightSchematic().isUsedRotate(), toEnemy(team));
    }

    public static Direction toEnemy(FightTeam team) {
        int sign = team.isBlue() ? 1 : -1;
        if (Math.abs(Config.BlueToRedZ) >= Math.abs(Config.BlueToRedX)) {
            return Config.BlueToRedZ * sign > 0 ? Direction.SOUTH : Direction.NORTH;
        }
        return Config.BlueToRedX * sign > 0 ? Direction.EAST : Direction.WEST;
    }

    public static Box box(Region region) {
        return new Box(region.getMinX(), region.getMinY(), region.getMinZ(), region.getMaxX(), region.getMaxY(), region.getMaxZ());
    }

    public static BlockPosition position(Location location) {
        return new BlockPosition(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }
}
