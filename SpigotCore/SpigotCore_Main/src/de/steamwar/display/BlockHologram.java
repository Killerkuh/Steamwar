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

package de.steamwar.display;

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntityServer;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Shows a {@link BlockModel} in the world without placing blocks. Everybody in its world sees it,
 * unless it is only for its owner. It stays until it is
 * closed or the owner leaves.
 * <pre>{@code
 * BlockModel model = BlockModel.of(3, 2, 3, (x, y, z) -> y == 0 || x == 1 && z == 1 ? stone : null);
 * Location location = DisplayPanel.relativeTo(player.getLocation(), 5, 0, 0.6);
 * BlockHologram hologram = BlockHologram.turning(player, location, 3, 2, model);
 * }</pre>
 */
public class BlockHologram extends OwnedDisplay {

    public static final Display.Brightness BRIGHTNESS = new Display.Brightness(15, 15);

    /**
     * Models in full size are visible from the other end of large regions, a view range of 1 equals 64 blocks.
     */
    public static final float FULL_SIZE_VIEW_RANGE = 4;

    private static final int TURN_TICKS = 20;
    private static final float TURN_DEGREES = 360 / 32F;

    private final BiConsumer<REntityServer, BlockModel> createEntities;
    private List<RBlockDisplay> turning = List.of();
    private float yaw = 0;
    private byte headYaw = 0;
    private int tick = 0;

    /**
     * A model that turns around itself, scaled to be as large as possible.
     *
     * @param bottom    the middle of the bottom of the model
     * @param maxLength how much space it has to turn
     */
    public static BlockHologram turning(Player owner, Location bottom, double maxLength, double maxHeight, BlockModel model) {
        return new BlockHologram(owner, bottom, maxLength, maxHeight, model, false);
    }

    /**
     * Like {@link #turning}, but nobody else sees it. For models that are not meant for everybody in the world.
     */
    public static BlockHologram turningOnlyForOwner(Player owner, Location bottom, double maxLength, double maxHeight, BlockModel model) {
        return new BlockHologram(owner, bottom, maxLength, maxHeight, model, true);
    }

    /**
     * A model that looks like its blocks are placed in the world.
     *
     * @param corner the lowest corner of the model
     */
    public static BlockHologram fullSize(Player owner, Location corner, BlockModel model) {
        return new BlockHologram(owner, corner, model);
    }

    private BlockHologram(Player owner, Location bottom, double maxLength, double maxHeight, BlockModel model, boolean onlyForOwner) {
        super(owner, bottom.getWorld(), onlyForOwner);
        Location center = bottom.clone();
        this.createEntities = (server, newModel) -> createTurning(server, center, maxLength, maxHeight, newModel);
        show(server -> createEntities.accept(server, model));
    }

    private BlockHologram(Player owner, Location corner, BlockModel model) {
        super(owner, corner.getWorld(), false);
        // Every display would turn around its own corner
        Location origin = corner.clone();
        origin.setYaw(0);
        origin.setPitch(0);
        this.createEntities = (server, newModel) -> createFullSize(server, origin, newModel);
        show(server -> createEntities.accept(server, model));
    }

    /**
     * Shows another model instead, does nothing if the hologram is closed. This sends every box again, so throttle it if players can trigger it.
     */
    public void setModel(BlockModel model) {
        if (isOpen()) show(server -> createEntities.accept(server, model));
    }

    private void createTurning(REntityServer server, Location center, double maxLength, double maxHeight, BlockModel model) {
        double scale = Math.min(maxLength / Math.hypot(model.sizeX(), model.sizeZ()), maxHeight / model.sizeY());

        // All displays are at the same location, so turning them turns the model as a whole
        center.setYaw(yaw);
        center.setPitch(0);
        List<RBlockDisplay> displays = new ArrayList<>();
        for (BlockModel.Box box : model.boxes()) {
            RBlockDisplay display = new RBlockDisplay(server, center);
            display.setBlock(box.block());
            display.setBrightness(BRIGHTNESS);
            display.setInterpolationDuration(TURN_TICKS);
            display.setTransform(new Transformation(
                    new Vector3f((float) ((box.x() - model.sizeX() / 2.0) * scale), (float) (box.y() * scale), (float) ((box.z() - model.sizeZ() / 2.0) * scale)),
                    new Quaternionf(),
                    new Vector3f((float) (box.sizeX() * scale), (float) (box.sizeY() * scale), (float) (box.sizeZ() * scale)),
                    new Quaternionf()
            ));
            displays.add(display);
        }
        turning = displays;
        headYaw = (byte) (int) (yaw * 256 / 360);
    }

    private static void createFullSize(REntityServer server, Location origin, BlockModel model) {
        for (BlockModel.Box box : model.boxes()) {
            RBlockDisplay display = new RBlockDisplay(server, origin.clone().add(box.x(), box.y(), box.z()));
            display.setBlock(box.block());
            display.setBrightness(BRIGHTNESS);
            display.setViewRange(FULL_SIZE_VIEW_RANGE);
            display.setTransform(box.fullSize());
        }
    }

    @Override
    void tick() {
        tick++;
        if (turning.isEmpty() || tick % TURN_TICKS != 0) return;

        yaw = (yaw + TURN_DEGREES) % 360;
        for (RBlockDisplay display : turning) {
            display.move(display.getX(), display.getY(), display.getZ(), 0, yaw, headYaw);
        }
    }
}
