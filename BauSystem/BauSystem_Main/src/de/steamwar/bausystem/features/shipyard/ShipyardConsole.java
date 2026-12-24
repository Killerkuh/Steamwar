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

import de.steamwar.bausystem.BauSystem;
import de.steamwar.entity.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The panel floating next to the hologram. Interaction entities only tell that somebody clicked the panel,
 * the button is found by where the player looks at, as they cannot be turned and are too coarse for the rows.
 */
class ShipyardConsole {

    private static final double WIDTH = 2.1;
    private static final double ROW_HEIGHT = 0.17;
    private static final float TEXT_SCALE = 0.5F;
    private static final double INTERACTION_WIDTH = 0.35;
    private static final int TRANSPARENT = 0;
    private static final int HOVERED = 0xA0E0A000;

    private record Button(double minX, double maxX, double minY, RTextDisplay display, Runnable action) {

        private boolean contains(double x, double y) {
            return x >= minX && x < maxX && y >= minY && y < minY + ROW_HEIGHT;
        }
    }

    private final REntityServer server = new REntityServer();
    private final Shipyard shipyard;
    private final Player owner;

    /**
     * The middle of the bottom of the panel.
     */
    private final Location bottom;
    /**
     * Points from the panel to where the owner stood.
     */
    private final Vector normal;
    /**
     * Points to the right as seen by the owner.
     */
    private final Vector right;

    private final List<Button> buttons = new ArrayList<>();
    private final Map<ShipyardSetting, RTextDisplay> settings = new EnumMap<>(ShipyardSetting.class);
    private final RTextDisplay title;
    private final RTextDisplay direction;
    private Button hovered = null;

    ShipyardConsole(Shipyard shipyard, Player owner, Location bottom, Location viewer) {
        this.shipyard = shipyard;
        this.owner = owner;
        this.normal = viewer.toVector().subtract(bottom.toVector()).setY(0).normalize();
        this.right = new Vector(normal.getZ(), 0, -normal.getX());
        this.bottom = bottom.clone().setDirection(normal);

        int rows = ShipyardSetting.values().length + 5;
        background(rows * ROW_HEIGHT);

        int row = rows - 1;
        title = text(0, row--);
        for (ShipyardSetting setting : ShipyardSetting.values()) {
            settings.put(setting, settingRow(row--, step -> shipyard.change(setting, step)));
        }
        direction = settingRow(row--, shipyard::turn);
        actionRow(row--, "SHIPYARD_BUTTON_RANDOM", shipyard::randomize, "SHIPYARD_BUTTON_BACK", shipyard::back);
        actionRow(row--, "SHIPYARD_BUTTON_FULL_SIZE", shipyard::toggleFullSize, "SHIPYARD_BUTTON_CODE", shipyard::sendCode);
        actionRow(row, "SHIPYARD_BUTTON_LAUNCH", shipyard::launch, "SHIPYARD_BUTTON_CLOSE", shipyard::close);

        interactions(rows * ROW_HEIGHT);
        update();
        Bukkit.getOnlinePlayers().forEach(server::addPlayer);
    }

    private void background(double height) {
        RBlockDisplay background = new RBlockDisplay(server, bottom);
        background.setBlock(Material.BLACK_CONCRETE.createBlockData());
        background.setBrightness(ShipyardHologram.BRIGHTNESS);
        background.setTransform(new Transformation(
                new Vector3f((float) -WIDTH / 2, -0.05F, -0.07F),
                new Quaternionf(),
                new Vector3f((float) WIDTH, (float) height + 0.1F, 0.05F),
                new Quaternionf()
        ));
    }

    private void interactions(double height) {
        int count = (int) Math.ceil(WIDTH / INTERACTION_WIDTH);
        for (int i = 0; i < count; i++) {
            RInteraction interaction = new RInteraction(server, at((i + 0.5) * WIDTH / count - WIDTH / 2, 0));
            interaction.setInteractionWidth((float) INTERACTION_WIDTH);
            interaction.setInteractionHeight((float) height);
            interaction.setCallback((player, action) -> click(player));
        }
    }

    private Location at(double x, double y) {
        return bottom.clone().add(right.clone().multiply(x)).add(0, y, 0);
    }

    private RTextDisplay text(double x, int row) {
        RTextDisplay display = new RTextDisplay(server, at(x, row * ROW_HEIGHT + 0.015));
        display.setBrightness(ShipyardHologram.BRIGHTNESS);
        display.setBackgroundColor(TRANSPARENT);
        display.setTransform(ShipyardHologram.transform(new Vector3f(), new Vector3f(TEXT_SCALE)));
        return display;
    }

    private interface StepAction {
        void step(int step);
    }

    /**
     * A click on the left half goes to the previous value, one on the right half to the next one.
     */
    private RTextDisplay settingRow(int row, StepAction action) {
        RTextDisplay previous = text(-WIDTH / 2 + 0.1, row);
        previous.setText("§e◀");
        buttons.add(new Button(-WIDTH / 2, 0, row * ROW_HEIGHT, previous, () -> action.step(-1)));
        RTextDisplay next = text(WIDTH / 2 - 0.1, row);
        next.setText("§e▶");
        buttons.add(new Button(0, WIDTH / 2, row * ROW_HEIGHT, next, () -> action.step(1)));
        return text(0, row);
    }

    private void actionRow(int row, String leftKey, Runnable leftAction, String rightKey, Runnable rightAction) {
        RTextDisplay left = text(-WIDTH / 4, row);
        left.setText(BauSystem.MESSAGE.parse(leftKey, owner));
        buttons.add(new Button(-WIDTH / 2, 0, row * ROW_HEIGHT, left, leftAction));
        RTextDisplay right = text(WIDTH / 4, row);
        right.setText(BauSystem.MESSAGE.parse(rightKey, owner));
        buttons.add(new Button(0, WIDTH / 2, row * ROW_HEIGHT, right, rightAction));
    }

    /**
     * Shows the current values of the shipyard.
     */
    void update() {
        title.setText(BauSystem.MESSAGE.parse("SHIPYARD_TITLE", owner, shipyard.getBlueprint().name(), shipyard.getBlueprint().toCode()));
        settings.forEach((setting, display) -> display.setText(setting.text(shipyard.getBlueprint(), owner)));
        direction.setText(BauSystem.MESSAGE.parse("SHIPYARD_SETTING_DIRECTION", owner, BauSystem.MESSAGE.parse("SHIPYARD_DIRECTION_" + shipyard.getDirection().name(), owner)));
    }

    /**
     * Highlights the button the owner looks at.
     */
    void tick() {
        Button button = lookingAt(owner);
        if (button == hovered) return;

        if (hovered != null) hovered.display().setBackgroundColor(TRANSPARENT);
        if (button != null) button.display().setBackgroundColor(HOVERED);
        hovered = button;
    }

    private void click(Player player) {
        Button button = lookingAt(player);
        if (button == null || !shipyard.canUse(player)) return;
        button.action().run();
    }

    private Button lookingAt(Player player) {
        Location eye = player.getEyeLocation();
        if (eye.getWorld() != bottom.getWorld()) return null;

        Vector look = eye.getDirection();
        double towardsPanel = -look.dot(normal);
        if (towardsPanel <= 0.01) return null;

        Vector toEye = eye.toVector().subtract(bottom.toVector());
        double distance = toEye.dot(normal) / towardsPanel;
        if (distance < 0 || distance > 8) return null;

        Vector hit = toEye.add(look.multiply(distance));
        double x = hit.dot(right);
        for (Button button : buttons) {
            if (button.contains(x, hit.getY())) return button;
        }
        return null;
    }

    void addPlayer(Player player) {
        server.addPlayer(player);
    }

    void close() {
        server.close();
    }
}
