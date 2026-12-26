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

package de.steamwar.bausystem.features.crew;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.features.crew.CrewMarkers.Kind;
import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.RDisplay;
import de.steamwar.entity.REntity;
import de.steamwar.entity.REntityAction;
import de.steamwar.entity.REntityServer;
import de.steamwar.entity.RInteraction;
import de.steamwar.entity.RTextDisplay;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Shows {@link CrewMarkers} to a single player, also through walls.
 */
class CrewView {

    /** Slightly larger than a block to be visible around it */
    private static final float CUBE_SIZE = 1.01F;
    private static final float LABEL_SIZE = 0.5F;
    /** In multiples of 64 blocks, labels are only readable from nearby */
    private static final float LABEL_RANGE = 0.375F;

    private final Player player;
    private final Function<Position, Location> locations;
    private final Consumer<Position> onClick;
    private final REntityServer server = new REntityServer();
    private final Map<Marker, List<REntity>> shown = new HashMap<>();

    CrewView(Player player, Function<Position, Location> locations, Consumer<Position> onClick) {
        this.player = player;
        this.onClick = onClick;
        this.locations = locations;
        server.addPlayer(player);
    }

    /**
     * @param clickable whether clicking on markers does something, otherwise the blocks behind them can be used
     */
    void show(CrewMarkers markers, boolean clickable) {
        Set<Marker> wanted = new LinkedHashSet<>();
        markers.getAreas().forEach(area -> wanted.add(new Marker(area, clickable && isClickable(area.purposes()))));
        shown.entrySet().removeIf(entry -> {
            if (wanted.contains(entry.getKey())) return false;
            entry.getValue().forEach(REntity::die);
            return true;
        });
        wanted.forEach(marker -> shown.computeIfAbsent(marker, this::spawn));
    }

    void close() {
        server.close();
    }

    /**
     * Settings are changed by clicking on the block itself.
     */
    private static boolean isClickable(Map<Kind, Set<String>> purposes) {
        return !purposes.containsKey(Kind.SETTING) && purposes.keySet().stream().anyMatch(Kind::isClickable);
    }

    private List<REntity> spawn(Marker marker) {
        Position from = marker.area().from();
        Position to = marker.area().to();
        Map<Kind, Set<String>> purposes = marker.area().purposes();
        // The schematic can be rotated, then the other corner is the minimum
        Location location = locations.apply(from);
        Location corner = locations.apply(to);
        location.set(Math.min(location.getX(), corner.getX()), location.getY(), Math.min(location.getZ(), corner.getZ()));
        Vector3f size = new Vector3f(to.x() - from.x() + 1, to.y() - from.y() + 1, to.z() - from.z() + 1);
        List<REntity> entities = new ArrayList<>();

        Kind kind = purposes.keySet().iterator().next();
        float overlap = (CUBE_SIZE - 1) / 2;
        RBlockDisplay cube = new RBlockDisplay(server, location.clone().subtract(overlap, overlap, overlap));
        cube.setBlock(kind.getMaterial().createBlockData());
        cube.setGlowColorOverride(kind.getColor());
        cube.setGlowing(true);
        scale(cube, new Vector3f(size).add(2 * overlap, 2 * overlap, 2 * overlap));
        entities.add(cube);

        if (marker.clickable()) {
            RInteraction interaction = new RInteraction(server, location.clone().add(0.5, -overlap, 0.5));
            interaction.setInteractionWidth(CUBE_SIZE);
            interaction.setInteractionHeight(CUBE_SIZE);
            interaction.setCallback((clicking, entity, action) -> {
                if (action == REntityAction.INTERACT) onClick.accept(from);
            });
            entities.add(interaction);
        }

        String text = text(purposes);
        if (!text.isEmpty()) {
            RTextDisplay label = new RTextDisplay(server, location.clone().add(size.x / 2, size.y / 2, size.z / 2));
            label.setText(text);
            label.setBillboard(Display.Billboard.CENTER);
            label.setSeeThrough(true);
            label.setViewRange(LABEL_RANGE);
            scale(label, new Vector3f(LABEL_SIZE));
            entities.add(label);
        }
        return entities;
    }

    private static void scale(RDisplay display, Vector3f size) {
        display.setBrightness(new Display.Brightness(15, 15));
        display.setTransform(new Transformation(new Vector3f(), new Quaternionf(), size, new Quaternionf()));
    }

    private String text(Map<Kind, Set<String>> purposes) {
        List<String> lines = new ArrayList<>();
        purposes.forEach((kind, details) -> {
            // The color already tells that it is TNT
            if (details.isEmpty() && kind == Kind.TNT) return;
            lines.add(BauSystem.MESSAGE.parse("CREW_MARK_" + kind.name(), player, String.join(", ", details)));
        });
        return String.join("\n", lines);
    }

    private record Marker(CrewMarkers.Area area, boolean clickable) {
    }
}
