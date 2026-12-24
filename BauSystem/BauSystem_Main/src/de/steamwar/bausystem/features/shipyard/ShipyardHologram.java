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

package de.steamwar.bausystem.features.shipyard;

import de.steamwar.bausystem.features.shipyard.hull.HullPart;
import de.steamwar.bausystem.features.shipyard.hull.Palette;
import de.steamwar.bausystem.features.shipyard.hull.VoxelModel;
import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntityServer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Shows a hull with block displays. A hologram never changes its hull, it gets replaced by a new one instead:
 * players are added after all displays are set up, so they get every display with a single update.
 */
class ShipyardHologram {

    static final Display.Brightness BRIGHTNESS = new Display.Brightness(15, 15);

    /**
     * Hulls are visible from the other end of large regions, a view range of 1 equals 64 blocks.
     */
    static final float FULL_SIZE_VIEW_RANGE = 4;

    private static final int TURN_TICKS = 20;
    private static final float TURN_DEGREES = 360 / 32F;

    private static final double MINIATURE_LENGTH = 5;
    private static final double MINIATURE_HEIGHT = 2.6;

    private final REntityServer server = new REntityServer();
    private final List<RBlockDisplay> turning = new ArrayList<>();
    private final byte headYaw;
    private float yaw;

    private ShipyardHologram(float yaw) {
        this.yaw = yaw;
        this.headYaw = (byte) (int) (yaw * 256 / 360);
    }

    /**
     * A small hull that turns around itself.
     *
     * @param bottom where the middle of the bottom of the hull is
     */
    static ShipyardHologram miniature(ShipyardPlan plan, Location bottom, float yaw) {
        ShipyardHologram hologram = new ShipyardHologram(yaw);
        VoxelModel model = plan.miniature();
        double scale = Math.min(MINIATURE_LENGTH / Math.hypot(model.sizeX(), model.sizeZ()), MINIATURE_HEIGHT / model.sizeY());

        // All displays are at the same location, so turning them turns the hull as a whole
        Location center = bottom.clone();
        center.setYaw(yaw);
        center.setPitch(0);
        Map<HullPart, BlockData> blocks = blocks(plan.blueprint().palette());
        for (VoxelModel.Box box : plan.miniatureBoxes()) {
            RBlockDisplay display = new RBlockDisplay(hologram.server, center);
            display.setBlock(blocks.get(box.part()));
            display.setBrightness(BRIGHTNESS);
            display.setInterpolationDuration(TURN_TICKS);
            display.setTransform(transform(
                    new Vector3f((float) ((box.x() - model.sizeX() / 2.0) * scale), (float) (box.y() * scale), (float) ((box.z() - model.sizeZ() / 2.0) * scale)),
                    new Vector3f((float) (box.sizeX() * scale), (float) (box.sizeY() * scale), (float) (box.sizeZ() * scale))
            ));
            hologram.turning.add(display);
        }
        hologram.show();
        return hologram;
    }

    /**
     * The hull exactly where it would be built.
     */
    static ShipyardHologram fullSize(ShipyardPlan plan, World world) {
        ShipyardHologram hologram = new ShipyardHologram(0);
        Map<HullPart, BlockData> blocks = blocks(plan.blueprint().palette());
        for (VoxelModel.Box box : plan.boxes()) {
            RBlockDisplay display = new RBlockDisplay(hologram.server, location(plan, box, world));
            display.setBlock(blocks.get(box.part()));
            display.setBrightness(BRIGHTNESS);
            display.setViewRange(FULL_SIZE_VIEW_RANGE);
            display.setTransform(fullSizeTransform(box));
        }
        hologram.show();
        return hologram;
    }

    static Location location(ShipyardPlan plan, VoxelModel.Box box, World world) {
        return plan.origin().add(box.x(), box.y(), box.z()).toLocation(world);
    }

    static Transformation fullSizeTransform(VoxelModel.Box box) {
        // A bit larger than the blocks, otherwise it flickers where blocks are already built
        float overlap = 0.004F;
        return transform(
                new Vector3f(-overlap / 2),
                new Vector3f(box.sizeX() + overlap, box.sizeY() + overlap, box.sizeZ() + overlap)
        );
    }

    static Transformation transform(Vector3f translation, Vector3f scale) {
        return new Transformation(translation, new Quaternionf(), scale, new Quaternionf());
    }

    static Map<HullPart, BlockData> blocks(Palette palette) {
        Map<HullPart, BlockData> blocks = new EnumMap<>(HullPart.class);
        for (HullPart part : HullPart.values()) {
            blocks.put(part, palette.material(part).createBlockData());
        }
        return blocks;
    }

    private void show() {
        Bukkit.getOnlinePlayers().forEach(server::addPlayer);
    }

    void addPlayer(Player player) {
        server.addPlayer(player);
    }

    float getYaw() {
        return yaw;
    }

    void tick(int tick) {
        if (turning.isEmpty() || tick % TURN_TICKS != 0) return;

        yaw = (yaw + TURN_DEGREES) % 360;
        for (RBlockDisplay display : turning) {
            display.move(display.getX(), display.getY(), display.getZ(), 0, yaw, headYaw);
        }
    }

    void close() {
        server.close();
    }
}
