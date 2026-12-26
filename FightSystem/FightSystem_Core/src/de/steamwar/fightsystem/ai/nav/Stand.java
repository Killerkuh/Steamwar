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

/**
 * A place where a bot can be.
 *
 * @param cell the block carrying the bot, or the ladder it holds on to
 * @param feet absolute height of the feet
 */
public record Stand(Cell cell, double feet) {

    public static final double BODY_HEIGHT = 1.8;
    public static final double EYE_HEIGHT = 1.62;
    public static final double SNEAKING_HEIGHT = 1.5;
    public static final double SNEAKING_EYE_HEIGHT = 1.27;
    /** From the center of the block, a sneaking player does not fall down there yet */
    public static final double LEAN = 0.79;

    /**
     * @return the block the feet are in, for example above the block carrying the bot
     */
    public Cell feetCell() {
        return new Cell(cell.x(), (int) Math.floor(feet + 0.01), cell.z());
    }

    public double centerX() {
        return cell.x() + 0.5;
    }

    public double eyes() {
        return feet + EYE_HEIGHT;
    }

    public double centerZ() {
        return cell.z() + 0.5;
    }

    /**
     * @return whether the body of a bot standing here is inside of the block
     */
    public boolean occupies(Cell block) {
        return cell.x() == block.x() && cell.z() == block.z() && feet < block.y() + 1 && feet + BODY_HEIGHT > block.y();
    }
}
