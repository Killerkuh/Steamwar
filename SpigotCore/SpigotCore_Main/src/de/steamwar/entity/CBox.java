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

package de.steamwar.entity;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Collections;
import java.util.Objects;

/**
 * A box with translucent faces around all blocks between two positions, the faces are visible from the outside and the inside.
 * Every face is the background of a stretched text display.
 */
public class CBox extends CEntity {

    /**
     * Moves the faces out of the surface of the blocks inside the box, as they would flicker otherwise.
     */
    private static final float OFFSET = 1 / 256f;

    private Location pos1;
    private Location pos2;
    private Color color;

    public CBox(REntityServer server) {
        super(server);
        for (Face face : Face.values()) {
            FaceDisplay display = new FaceDisplay(server, face);
            display.setText(Face.TEXT);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setViewRange(560);
            entities.add(display);
        }
    }

    public CBox setPos1And2(Location pos1, Location pos2) {
        if (Objects.equals(pos1, this.pos1) && Objects.equals(pos2, this.pos2)) return this;
        this.pos1 = pos1;
        this.pos2 = pos2;

        Vector offset = new Vector(OFFSET, OFFSET, OFFSET);
        Location min = Vector.getMinimum(pos1.toVector(), pos2.toVector()).subtract(offset).toLocation(pos1.getWorld());
        Location max = Vector.getMaximum(pos1.toVector(), pos2.toVector()).add(new Vector(1, 1, 1)).add(offset).toLocation(pos1.getWorld());
        Vector3f size = max.toVector().subtract(min.toVector()).toVector3f();
        ChunkSpan span = ChunkSpan.of(min, max);

        // Respawning the faces keeps the client from showing the new position with the old size
        boolean hidden = isHidden();
        hide(true);
        for (FaceDisplay display : getEntitiesByType(FaceDisplay.class)) {
            display.span = span;
            display.move(min);
            display.setTransform(display.face.transformation(size));
            server.updateViewers(display);
        }
        hide(hidden);
        return this;
    }

    /**
     * @param color the color of the faces, its alpha is the opacity
     */
    public CBox setColor(Color color) {
        if (color.equals(this.color)) return this;
        this.color = color;
        getEntitiesByType(FaceDisplay.class).forEach(display -> {
            display.setBackgroundColor(color.asARGB());
        });
        return this;
    }

    /**
     * Text displays are only visible from the front, therefore every side of the box has a face for each direction.
     * The rotation turns the front, which is south by default. The origin is the lower left corner seen from the front,
     * as a fraction of the box size.
     */
    enum Face {
        SOUTH_OUTSIDE(0, 0, 0, 0, 1),
        SOUTH_INSIDE(0, 180, 1, 0, 1),
        NORTH_OUTSIDE(0, 180, 1, 0, 0),
        NORTH_INSIDE(0, 0, 0, 0, 0),
        EAST_OUTSIDE(0, 90, 1, 0, 1),
        EAST_INSIDE(0, -90, 1, 0, 0),
        WEST_OUTSIDE(0, -90, 0, 0, 0),
        WEST_INSIDE(0, 90, 0, 0, 1),
        TOP_OUTSIDE(-90, 0, 0, 1, 1),
        TOP_INSIDE(90, 0, 0, 1, 0),
        BOTTOM_OUTSIDE(90, 0, 0, 0, 0),
        BOTTOM_INSIDE(-90, 0, 0, 0, 1),
        ;

        /**
         * Clients before 1.21.2 draw the background one pixel higher, no matter how many lines there are.
         * With a single line this would be 10% of the face.
         */
        private static final int LINES = 32;
        static final String TEXT = String.join("\n", Collections.nCopies(LINES, " "));

        /**
         * Size of the background in blocks: A pixel is 1/40 block, a space is 4 pixels wide plus 1 pixel border
         * and a line is 10 pixels high. The background starts 2 pixels left of the entity.
         */
        static final float BACKGROUND_WIDTH = 5 / 40f;
        static final float BACKGROUND_HEIGHT = LINES * 10 / 40f;
        static final float BACKGROUND_LEFT = 2 / 40f;

        private final Quaternionf rotation;
        private final Vector3f origin;

        Face(float rotationX, float rotationY, float originX, float originY, float originZ) {
            this.rotation = new Quaternionf().rotateX((float) Math.toRadians(rotationX)).rotateY((float) Math.toRadians(rotationY));
            this.origin = new Vector3f(originX, originY, originZ);
        }

        Transformation transformation(Vector3f size) {
            // Rotating back the size gives the extent of the face along the axes of the text
            Vector3f extent = rotation.transformInverse(new Vector3f(size)).absolute();
            Vector3f scale = new Vector3f(extent.x / BACKGROUND_WIDTH, extent.y / BACKGROUND_HEIGHT, 1);
            Vector3f translation = rotation.transform(new Vector3f(BACKGROUND_LEFT * scale.x, 0, 0)).add(new Vector3f(origin).mul(size));
            return new Transformation(translation, new Quaternionf(rotation), scale, new Quaternionf());
        }
    }

    private static class FaceDisplay extends RTextDisplay {

        private final Face face;
        private ChunkSpan span;

        private FaceDisplay(REntityServer server, Face face) {
            super(server, new Location(null, 0, 0, 0));
            this.face = face;
        }

        @Override
        protected boolean canView(Player player, int playerChunkX, int playerChunkZ, int entityChunkX, int entityChunkZ) {
            // The super constructor already asks for viewers, before there is a span
            return span != null && inViewDistance(player, span.distance(playerChunkX, playerChunkZ));
        }
    }
}
