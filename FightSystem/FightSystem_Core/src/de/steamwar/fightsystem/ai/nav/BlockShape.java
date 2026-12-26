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

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;

import java.util.List;

/**
 * The parts of a block that matter to a bot: where it stops a body, a look or a hand.
 */
@Getter
@Accessors(fluent = true)
public class BlockShape {

    private static final double BODY_MIN = 0.2;
    private static final double BODY_MAX = 0.8;
    private static final double EPSILON = 1.0e-4;

    public static final BlockShape EMPTY = new BlockShape(List.of(), false, false, false);
    /** Bots swim up and down in it like on a ladder */
    public static final BlockShape WATER = new BlockShape(List.of(), true, false, false);
    public static final BlockShape SOLID = new BlockShape(List.of(new BoundingBox(0, 0, 0, 1, 1, 1)), false, false, false);

    @Getter(AccessLevel.NONE)
    private final Span center;
    @Getter(AccessLevel.NONE)
    private final Span[] sides = new Span[Navigator.SIDES.size()];
    @Getter(AccessLevel.NONE)
    private final List<BoundingBox> boxes;
    private final boolean climbable;
    private final boolean transparent;
    private final boolean hazard;
    private final BlockShape toggled;
    private final int otherHalf;

    public BlockShape(List<BoundingBox> boxes, boolean climbable, boolean transparent, boolean hazard) {
        this(boxes, climbable, transparent, hazard, null, 0);
    }

    /**
     * @param toggled the shape after opening or closing it by hand, null if this is not possible
     * @param otherHalf vertical offset of the block opening together with this one, 0 if there is none
     */
    public BlockShape(List<BoundingBox> boxes, boolean climbable, boolean transparent, boolean hazard, BlockShape toggled, int otherHalf) {
        this.center = span(boxes, BODY_MIN, BODY_MIN, BODY_MAX, BODY_MAX);
        this.sides[BlockFace.NORTH.ordinal()] = span(boxes, BODY_MIN, 0, BODY_MAX, BODY_MIN);
        this.sides[BlockFace.EAST.ordinal()] = span(boxes, BODY_MAX, BODY_MIN, 1, BODY_MAX);
        this.sides[BlockFace.SOUTH.ordinal()] = span(boxes, BODY_MIN, BODY_MAX, BODY_MAX, 1);
        this.sides[BlockFace.WEST.ordinal()] = span(boxes, 0, BODY_MIN, BODY_MIN, BODY_MAX);
        this.boxes = boxes;
        this.climbable = climbable;
        this.transparent = transparent;
        this.hazard = hazard;
        this.toggled = toggled;
        this.otherHalf = otherHalf;
    }

    private static Span span(List<BoundingBox> boxes, double minX, double minZ, double maxX, double maxZ) {
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (BoundingBox box : boxes) {
            if (box.getMaxX() <= minX + EPSILON || box.getMinX() >= maxX - EPSILON) continue;
            if (box.getMaxZ() <= minZ + EPSILON || box.getMinZ() >= maxZ - EPSILON) continue;
            min = Math.min(min, box.getMinY());
            max = Math.max(max, box.getMaxY());
        }
        return max > min ? new Span(min, max) : null;
    }

    /**
     * @return whether a block can be placed there
     */
    public boolean isFree() {
        return this == EMPTY || this == WATER;
    }

    public boolean carries() {
        return center != null;
    }

    /**
     * Height of the walkable surface above the bottom of the block. Only valid if {@link #carries()}.
     */
    public double top() {
        return center.max;
    }

    public boolean blocksBody(double from, double to) {
        return overlaps(center, from, to);
    }

    public boolean blocksCrossing(BlockFace side, double from, double to) {
        return overlaps(sides[side.ordinal()], from, to);
    }

    public boolean blocksHand() {
        return center != null && center.max - center.min >= 0.5;
    }

    public boolean blocksSight() {
        return blocksHand() && !transparent;
    }

    /**
     * Stairs and slabs can be reached past, for example through the open half of the ones at the ceiling.
     *
     * @return whether the line goes through one of the parts, relative to the corner of the block
     */
    public boolean isHit(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        for (BoundingBox box : boxes) {
            double enter = 0;
            double leave = 1;
            for (int axis = 0; axis < 3 && enter < leave; axis++) {
                double from = axis == 0 ? fromX : axis == 1 ? fromY : fromZ;
                double delta = (axis == 0 ? toX : axis == 1 ? toY : toZ) - from;
                double min = axis == 0 ? box.getMinX() : axis == 1 ? box.getMinY() : box.getMinZ();
                double max = axis == 0 ? box.getMaxX() : axis == 1 ? box.getMaxY() : box.getMaxZ();
                if (Math.abs(delta) < EPSILON) {
                    if (from <= min || from >= max) leave = -1;
                    continue;
                }
                double first = (min - from) / delta;
                double second = (max - from) / delta;
                enter = Math.max(enter, Math.min(first, second));
                leave = Math.min(leave, Math.max(first, second));
            }
            if (enter < leave) return true;
        }
        return false;
    }

    private static boolean overlaps(Span span, double from, double to) {
        return span != null && span.max > from + EPSILON && span.min < to - EPSILON;
    }

    private record Span(double min, double max) {
    }
}
