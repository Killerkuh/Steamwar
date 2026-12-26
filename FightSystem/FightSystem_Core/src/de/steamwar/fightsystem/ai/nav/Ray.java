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

import lombok.experimental.UtilityClass;

import java.util.function.Predicate;

@UtilityClass
public class Ray {

    /** Corners of a block a bot aims at, a bit inside of it */
    private static final double EDGE = 0.1;

    public interface Visitor {

        /**
         * @return false to stop the ray at this block
         */
        boolean visit(int x, int y, int z);
    }

    /**
     * Visits all blocks on the line in order, beginning with the block containing the start.
     *
     * @return whether the end was reached
     */
    public boolean trace(double fromX, double fromY, double fromZ, double toX, double toY, double toZ, Visitor visitor) {
        int x = (int) Math.floor(fromX);
        int y = (int) Math.floor(fromY);
        int z = (int) Math.floor(fromZ);
        int remaining = Math.abs((int) Math.floor(toX) - x) + Math.abs((int) Math.floor(toY) - y) + Math.abs((int) Math.floor(toZ) - z);

        double dx = toX - fromX;
        double dy = toY - fromY;
        double dz = toZ - fromZ;
        double nextX = firstCrossing(fromX, x, dx);
        double nextY = firstCrossing(fromY, y, dy);
        double nextZ = firstCrossing(fromZ, z, dz);

        while (visitor.visit(x, y, z)) {
            if (remaining-- == 0) return true;

            if (nextX <= nextY && nextX <= nextZ) {
                x += dx > 0 ? 1 : -1;
                nextX += Math.abs(1 / dx);
            } else if (nextY <= nextZ) {
                y += dy > 0 ? 1 : -1;
                nextY += Math.abs(1 / dy);
            } else {
                z += dz > 0 ? 1 : -1;
                nextZ += Math.abs(1 / dz);
            }
        }
        return false;
    }

    private double firstCrossing(double from, int block, double delta) {
        if (delta == 0) return Double.POSITIVE_INFINITY;
        return delta > 0 ? (block + 1 - from) / delta : (from - block) / -delta;
    }

    /**
     * @return whether a bot with its eyes at the given position can touch the block
     */
    public boolean touches(BlockView view, double eyeX, double eyeY, double eyeZ, Cell target, double range) {
        return reaches(view, eyeX, eyeY, eyeZ, target, range, BlockShape::blocksHand);
    }

    /**
     * @return whether a bot with its eyes at the given position can see the block, also through glass
     */
    public boolean sees(BlockView view, double eyeX, double eyeY, double eyeZ, Cell target, double range) {
        return reaches(view, eyeX, eyeY, eyeZ, target, range, BlockShape::blocksSight);
    }

    /**
     * Any visible part of the block is enough, like for a player who aims at it.
     */
    private boolean reaches(BlockView view, double eyeX, double eyeY, double eyeZ, Cell target, double range, Predicate<BlockShape> blocking) {
        if (reaches(view, eyeX, eyeY, eyeZ, target, 0.5, 0.5, 0.5, range, blocking)) return true;

        for (double x = EDGE; x < 1; x += 1 - 2 * EDGE) {
            for (double y = EDGE; y < 1; y += 1 - 2 * EDGE) {
                for (double z = EDGE; z < 1; z += 1 - 2 * EDGE) {
                    if (reaches(view, eyeX, eyeY, eyeZ, target, x, y, z, range, blocking)) return true;
                }
            }
        }
        return false;
    }

    private boolean reaches(BlockView view, double eyeX, double eyeY, double eyeZ, Cell target, double x, double y, double z, double range, Predicate<BlockShape> blocking) {
        double targetX = target.x() + x;
        double targetY = target.y() + y;
        double targetZ = target.z() + z;
        double dx = targetX - eyeX;
        double dy = targetY - eyeY;
        double dz = targetZ - eyeZ;
        if (dx * dx + dy * dy + dz * dz > range * range) return false;

        return trace(eyeX, eyeY, eyeZ, targetX, targetY, targetZ, (blockX, blockY, blockZ) -> {
            if (blockX == target.x() && blockY == target.y() && blockZ == target.z()) return true;

            BlockShape shape = view.get(blockX, blockY, blockZ);
            if (!blocking.test(shape)) return true;
            return shape != BlockShape.SOLID && !shape.isHit(eyeX - blockX, eyeY - blockY, eyeZ - blockZ, targetX - blockX, targetY - blockY, targetZ - blockZ);
        });
    }
}
