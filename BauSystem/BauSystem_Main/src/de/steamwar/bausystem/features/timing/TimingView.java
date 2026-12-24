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

package de.steamwar.bausystem.features.timing;

import de.steamwar.bausystem.features.timing.model.Probe;
import de.steamwar.core.SWPlayer;
import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntity;
import de.steamwar.entity.REntityServer;
import de.steamwar.entity.RTextDisplay;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Optional;

/**
 * Shows a player the probes in the world and, once opened, the diagram.
 */
class TimingView implements SWPlayer.Component {

    private static final double DIAGRAM_DISTANCE = 4;

    /** The displays of the probes are inside of blocks, where it is dark */
    private static final Display.Brightness FULL_BRIGHTNESS = new Display.Brightness(15, 15);
    private static final int DIAGRAM_BACKGROUND = 0xD0101018;
    private static final Transformation DIAGRAM_TRANSFORM = transformation(0, 0.4F);
    private static final Transformation LABEL_TRANSFORM = transformation(0, 0.6F);

    /** Slightly larger than the block, so the glass does not flicker inside of it */
    private static final Transformation MARKER_TRANSFORM = transformation(-0.01F, 1.02F);

    private static Transformation transformation(float offset, float scale) {
        return new Transformation(new Vector3f(offset), new Quaternionf(), new Vector3f(scale), new Quaternionf());
    }

    private final Player player;
    private final TimingRegion timing;
    private final REntityServer entityServer = new REntityServer();

    /** null while the diagram is closed */
    private Location diagram;

    private TimingView(Player player, TimingRegion timing) {
        this.player = player;
        this.timing = timing;
    }

    static Optional<TimingView> get(Player player) {
        return SWPlayer.of(player).getComponent(TimingView.class);
    }

    static List<Player> of(TimingRegion timing) {
        return SWPlayer.allWithSingleComponent(TimingView.class)
                .filter(viewer -> viewer.getComponent().timing == timing)
                .map(viewer -> viewer.getSwPlayer().getPlayer())
                .toList();
    }

    static TimingView show(Player player, TimingRegion timing) {
        TimingView current = get(player).orElse(null);
        if (current != null && current.timing == timing) return current;

        TimingView view = new TimingView(player, timing);
        SWPlayer.of(player).setComponent(view);
        view.update();
        return view;
    }

    static void hide(Player player) {
        SWPlayer.of(player).removeComponent(TimingView.class);
    }

    @Override
    public void onMount(SWPlayer player) {
        entityServer.addPlayer(player.getPlayer());
    }

    @Override
    public void onUnmount(SWPlayer player) {
        entityServer.close();
    }

    boolean isDiagramOpen() {
        return diagram != null;
    }

    void openDiagram() {
        Location location = player.getLocation();
        location.setPitch(0);
        Vector direction = location.getDirection().multiply(DIAGRAM_DISTANCE);
        location.add(direction).add(0, 0.5, 0);
        location.setYaw(location.getYaw() + 180);
        diagram = location;
        update();
    }

    void closeDiagram() {
        diagram = null;
        update();
    }

    void update() {
        entityServer.getEntities().forEach(REntity::die);
        for (Probe probe : timing.getProbes()) {
            showProbe(probe);
        }
        if (diagram != null && timing.getMeasurement() != null) showDiagram();
    }

    private void showProbe(Probe probe) {
        Location corner = new Location(player.getWorld(), probe.x(), probe.y(), probe.z());
        RBlockDisplay marker = new RBlockDisplay(entityServer, corner);
        marker.setTransform(MARKER_TRANSFORM);
        marker.setBrightness(FULL_BRIGHTNESS);
        marker.setBlock(Material.LIGHT_BLUE_STAINED_GLASS.createBlockData());

        RTextDisplay label = new RTextDisplay(entityServer, corner.clone().add(0.5, 0.4, 0.5));
        label.setBillboard(Display.Billboard.CENTER);
        label.setTransform(LABEL_TRANSFORM);
        label.setSeeThrough(true);
        label.setBrightness(FULL_BRIGHTNESS);
        label.setText(TimingText.label(player, probe, timing));
    }

    private void showDiagram() {
        RTextDisplay text = new RTextDisplay(entityServer, diagram);
        text.setTransform(DIAGRAM_TRANSFORM);
        text.setAlignment(TextDisplay.TextAlignment.LEFT);
        text.setLineWidth(Integer.MAX_VALUE);
        text.setBackgroundColor(DIAGRAM_BACKGROUND);
        text.setBrightness(FULL_BRIGHTNESS);
        text.setText(TimingText.diagram(player, timing.getMeasurement(), timing.getReference()));
    }
}
