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

package de.steamwar.lobby.tabletop;

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.RTextDisplay;
import de.steamwar.lobby.LobbySystem;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One side of a table with its WarGear, cannon and gunner.
 */
class TableSide {

    /**
     * A side loses when only this share of its miniature is left.
     */
    static final double DEFEAT_LIMIT = 0.5;

    private static final int RELOAD_TICKS = 50;
    private static final double LABEL_HEIGHT = 14;
    private static final double BARREL_LENGTH = 4;
    private static final float BARREL_THICKNESS = 0.16f;
    private static final int BARREL_INTERPOLATION = 2;

    final int index;
    private final TableGeometry geometry;
    private final RTextDisplay label;
    private final RBlockDisplay barrel;

    Gunner gunner;
    Miniature miniature;
    private VoxelGrid<Material> template;
    private int reload = 0;
    private Vec barrelDirection;

    TableSide(TableGeometry geometry, int index) {
        this.geometry = geometry;
        this.index = index;
        this.template = DefaultMiniature.create(index);
        this.miniature = new Miniature(geometry, index, template);

        label = new RTextDisplay(LobbySystem.getEntityServer(false), geometry.toWorld(new Vec(Placement.sideX(index, 7), LABEL_HEIGHT, Placement.TABLE_WIDTH / 2.0)));
        label.setBillboard(Display.Billboard.CENTER);
        TableGeometry.setup(label);

        Vec restDirection = new Aim(0, Math.toRadians(35), 0).direction(Placement.forward(index));
        barrel = geometry.showBlock(geometry.toWorld(Placement.cannon(index)), Material.POLISHED_DEEPSLATE, barrelTransformation(restDirection), BARREL_INTERPOLATION);
        barrelDirection = restDirection;
    }

    /**
     * Removes everything that belongs to the side.
     */
    void remove() {
        miniature.remove();
        label.die();
        barrel.die();
    }

    PlayerGunner player() {
        return gunner instanceof PlayerGunner playerGunner ? playerGunner : null;
    }

    void useDefaultTemplate() {
        template = DefaultMiniature.create(index);
    }

    void setTemplate(VoxelGrid<Material> template) {
        this.template = template;
    }

    void rebuild() {
        miniature.remove();
        miniature = new Miniature(geometry, index, template);
        reload = 0;
    }

    void reload() {
        if (reload > 0) reload--;
    }

    boolean isLoaded() {
        return reload == 0;
    }

    Shell shoot() {
        reload = RELOAD_TICKS;
        return new Shell(muzzle(), gunner.aim().velocity(Placement.forward(index)));
    }

    Vec muzzle() {
        return Placement.cannon(index);
    }

    boolean isDefeated() {
        return miniature.intact() < DEFEAT_LIMIT;
    }

    void updateLabel() {
        String text = "";
        if (gunner != null) {
            long health = Math.round(Math.max(0, miniature.intact() - DEFEAT_LIMIT) / (1 - DEFEAT_LIMIT) * 100);
            String color = health > 60 ? "§a" : health > 30 ? "§e" : "§c";
            text = coloredName() + " §8• " + color + health + "%";
        }
        if (!text.equals(label.getText())) label.setText(text);
    }

    String coloredName() {
        return (index == 0 ? "§9" : "§c") + gunner.getName();
    }

    void updateBarrel() {
        Vec direction = gunner.aim().direction(Placement.forward(index));
        if (direction.add(barrelDirection.multiply(-1)).length() < 0.01) return;

        barrelDirection = direction;
        // Restarts the interpolation on the client
        barrel.setInterpolationDelay(0);
        barrel.setTransform(barrelTransformation(direction));
    }

    private Transformation barrelTransformation(Vec direction) {
        Quaternionf rotation = new Quaternionf().rotationTo(new Vector3f(0, 0, 1), geometry.directionToWorld(direction).toVector3f());
        Vector3f offset = rotation.transform(new Vector3f(-BARREL_THICKNESS / 2, -BARREL_THICKNESS / 2, 0));
        Vector3f scale = new Vector3f(BARREL_THICKNESS, BARREL_THICKNESS, (float) (BARREL_LENGTH * TableGeometry.VOXEL));
        return new Transformation(offset, rotation, scale, new Quaternionf());
    }
}
