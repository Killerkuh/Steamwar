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


package de.steamwar.misslewars.ultimate;

import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Rocket made of block displays. All parts and the pilot ride on one invisible root entity, which is the point the
 * pilot sits on. The model points towards positive z and is rotated by the rotation of its entities.
 */
class RocketModel {

    private static final int INTERPOLATION_TICKS = 2;
    private static final float VIEW_RANGE = 4;

    private record Part(Material material, Vector3f size, Vector3f center) {
    }

    private final BlockDisplay root;
    private final List<BlockDisplay> parts = new ArrayList<>();

    RocketModel(Location location, Material teamMaterial, Color glowColor) {
        root = spawn(location, Material.AIR);
        for (Part part : createParts(teamMaterial)) {
            BlockDisplay display = spawn(location, part.material);
            Vector3f corner = new Vector3f(part.size).mul(-0.5f).add(part.center);
            display.setTransformation(new Transformation(corner, new Quaternionf(), part.size, new Quaternionf()));
            display.setBrightness(new Display.Brightness(15, 15));
            display.setViewRange(VIEW_RANGE);
            display.setGlowColorOverride(glowColor);
            display.setGlowing(true);
            root.addPassenger(display);
            parts.add(display);
        }
    }

    private static List<Part> createParts(Material teamMaterial) {
        return List.of(
                new Part(Material.WHITE_CONCRETE, new Vector3f(1, 1, 3), new Vector3f(0, -0.5f, 0)),
                new Part(Material.TNT, new Vector3f(1.04f, 1.04f, 1), new Vector3f(0, -0.5f, 0.9f)),
                new Part(teamMaterial, new Vector3f(0.7f, 0.7f, 0.6f), new Vector3f(0, -0.5f, 1.8f)),
                new Part(teamMaterial, new Vector3f(0.4f, 0.4f, 0.4f), new Vector3f(0, -0.5f, 2.3f)),
                new Part(Material.POLISHED_BLACKSTONE, new Vector3f(0.8f, 0.8f, 0.4f), new Vector3f(0, -0.5f, -1.7f)),
                new Part(Material.MAGMA_BLOCK, new Vector3f(0.5f, 0.5f, 0.2f), new Vector3f(0, -0.5f, -1.95f)),
                new Part(teamMaterial, new Vector3f(2.6f, 0.15f, 0.9f), new Vector3f(0, -0.5f, -1.2f)),
                new Part(teamMaterial, new Vector3f(0.15f, 2.6f, 0.9f), new Vector3f(0, -0.5f, -1.2f)),
                new Part(Material.BROWN_WOOL, new Vector3f(0.7f, 0.1f, 0.8f), new Vector3f(0, 0.05f, 0))
        );
    }

    private static BlockDisplay spawn(Location location, Material material) {
        return location.getWorld().spawn(location, BlockDisplay.class, display -> {
            display.setBlock(material.createBlockData());
            display.setTeleportDuration(INTERPOLATION_TICKS);
            display.setPersistent(false);
        });
    }

    void mount(Player pilot) {
        root.addPassenger(pilot);
    }

    void dismount(Player pilot) {
        root.removePassenger(pilot);
    }

    void move(Location location) {
        root.teleport(location, TeleportFlag.EntityState.RETAIN_PASSENGERS);
        parts.forEach(part -> part.setRotation(location.getYaw(), location.getPitch()));
    }

    void remove() {
        parts.forEach(Entity::remove);
        root.remove();
    }

    Entity getRoot() {
        return root;
    }
}
