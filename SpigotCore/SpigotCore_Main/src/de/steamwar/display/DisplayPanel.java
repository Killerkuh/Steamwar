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
import de.steamwar.entity.RInteraction;
import de.steamwar.entity.RTextDisplay;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * A panel with texts and buttons that floats in the world. Everybody in its world sees it, the owner gets the button
 * they look at highlighted. With {@link Builder#onlyForOwner()} nobody else sees it. It stays open until it is closed or the owner leaves.
 * <p>
 * All texts are suppliers. They are evaluated when the panel opens, after every click and on {@link #update()}.
 * <pre>{@code
 * Location location = DisplayPanel.relativeTo(player.getLocation(), 2.3, 0, 0.3);
 * DisplayPanel panel = DisplayPanel.builder(player, location, 2.1, lamp::canUse)
 *         .text(() -> BauSystem.MESSAGE.parse("LAMP_TITLE", player))
 *         .setting(() -> BauSystem.MESSAGE.parse("LAMP_BRIGHTNESS", player, lamp.getBrightness()), lamp::changeBrightness)
 *         .toggle(() -> BauSystem.MESSAGE.parse("LAMP_BLINKING", player), lamp::isBlinking, lamp::toggleBlinking)
 *         .buttons(new PanelButton(() -> BauSystem.MESSAGE.parse("LAMP_TOGGLE", player), lamp::toggle))
 *         .open();
 * }</pre>
 */
public class DisplayPanel extends OwnedDisplay {

    private static final Display.Brightness BRIGHTNESS = new Display.Brightness(15, 15);
    private static final float TEXT_SCALE = 0.5F;
    private static final double TEXT_OFFSET = 0.015;
    private static final double INTERACTION_WIDTH = 0.35;
    private static final int TRANSPARENT = 0;
    private static final int HOVERED = 0xA0E0A000;

    /**
     * @param forward how far the location is in front of the viewer, ignoring whether they look up or down
     * @param right   how far the location is to the right of the viewer, negative for the left
     * @param up      how far the location is above the feet of the viewer
     */
    public static Location relativeTo(Location viewer, double forward, double right, double up) {
        double yaw = Math.toRadians(viewer.getYaw());
        Vector forwardDirection = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector rightDirection = new Vector(-forwardDirection.getZ(), 0, forwardDirection.getX());
        return viewer.clone().add(forwardDirection.multiply(forward)).add(rightDirection.multiply(right)).add(0, up, 0);
    }

    /**
     * @param bottom   the middle of the bottom of the panel, it faces to where the owner stands
     * @param width    in blocks, a row has a height of 0.17 blocks
     * @param canClick asked for every click on a button, also for the owner. A denied click does nothing, so tell the player why in here.
     */
    public static Builder builder(Player owner, Location bottom, double width, Predicate<Player> canClick) {
        return new Builder(owner, bottom, width, canClick);
    }

    /**
     * Adds the rows of a panel from top to bottom.
     */
    public static class Builder {

        private final Player owner;
        private final Location bottom;
        private final Predicate<Player> canClick;
        private final PanelLayout layout;
        private boolean onlyForOwner = false;

        private Builder(Player owner, Location bottom, double width, Predicate<Player> canClick) {
            this.owner = owner;
            this.bottom = bottom.clone();
            this.canClick = canClick;
            this.layout = new PanelLayout(width);
        }

        public Builder text(Supplier<String> text) {
            layout.addText(text);
            return this;
        }

        /**
         * A text between ◀ and ▶.
         *
         * @param change gets -1 for a click on the left half and 1 for one on the right half
         */
        public Builder setting(Supplier<String> text, IntConsumer change) {
            layout.addSetting(text, change);
            return this;
        }

        /**
         * A text with ✔ or ✘ behind it.
         */
        public Builder toggle(Supplier<String> text, BooleanSupplier value, Runnable toggle) {
            layout.addToggle(text, value, toggle);
            return this;
        }

        /**
         * All options next to each other, the selected one is marked.
         */
        public <T> Builder choice(List<T> options, Function<T, String> name, Supplier<T> selected, Consumer<T> select) {
            layout.addChoice(options, name, selected, select);
            return this;
        }

        /**
         * A text on the left and a bar on the right, a click on the bar selects the value at this point.
         * The bar has up to 10 steps, use a {@link #setting} if every value of a larger range has to be selectable.
         *
         * @param min    selected by the first step
         * @param max    selected by the last step
         * @param change gets the new value
         */
        public Builder slider(Supplier<String> text, int min, int max, IntSupplier value, IntConsumer change) {
            layout.addSlider(text, min, max, value, change);
            return this;
        }

        /**
         * One or more buttons of the same width next to each other.
         */
        public Builder buttons(PanelButton... buttons) {
            layout.addButtons(buttons);
            return this;
        }

        /**
         * For panels with content that is not meant for everybody in the world.
         */
        public Builder onlyForOwner() {
            onlyForOwner = true;
            return this;
        }

        public DisplayPanel open() {
            return new DisplayPanel(owner, bottom.getWorld(), new PanelPlane(bottom, owner.getLocation()), layout.copy(), canClick, onlyForOwner);
        }
    }

    private static class ShownCell {

        private final PanelLayout.Cell cell;
        private final RTextDisplay display;
        private String text = "";

        private ShownCell(PanelLayout.Cell cell, RTextDisplay display) {
            this.cell = cell;
            this.display = display;
        }

        private void update() {
            String newText = cell.text().get();
            if (newText.equals(text)) return;

            text = newText;
            display.setText(newText);
        }
    }

    private final PanelPlane plane;
    private final PanelLayout layout;
    private final Predicate<Player> canClick;
    /**
     * By identity, as rows with the same text and action would be equal.
     */
    private final Map<PanelLayout.Cell, ShownCell> cells = new IdentityHashMap<>();
    private ShownCell hovered = null;

    private DisplayPanel(Player owner, World world, PanelPlane plane, PanelLayout layout, Predicate<Player> canClick, boolean onlyForOwner) {
        super(owner, world, onlyForOwner);
        this.plane = plane;
        this.layout = layout;
        this.canClick = canClick;

        show(server -> {
            createBackground(server);
            createCells(server);
            // Otherwise nobody could click on what is behind a panel with only texts
            if (layout.isClickable()) createInteractions(server);
        });
    }

    private void createBackground(REntityServer server) {
        RBlockDisplay background = new RBlockDisplay(server, plane.at(0, 0));
        background.setBlock(Material.BLACK_CONCRETE.createBlockData());
        background.setBrightness(BRIGHTNESS);
        background.setTransform(new Transformation(
                new Vector3f((float) -layout.width() / 2, -0.05F, -0.07F),
                new Quaternionf(),
                new Vector3f((float) layout.width(), (float) layout.height() + 0.1F, 0.05F),
                new Quaternionf()
        ));
    }

    private void createCells(REntityServer server) {
        List<List<PanelLayout.Cell>> rows = layout.rows();
        for (int row = 0; row < rows.size(); row++) {
            for (PanelLayout.Cell cell : rows.get(row)) {
                RTextDisplay display = new RTextDisplay(server, plane.at(cell.x(), layout.rowY(row) + TEXT_OFFSET));
                display.setBrightness(BRIGHTNESS);
                display.setBackgroundColor(TRANSPARENT);
                display.setLineWidth(Integer.MAX_VALUE);
                display.setTransform(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(TEXT_SCALE), new Quaternionf()));
                ShownCell shownCell = new ShownCell(cell, display);
                shownCell.update();
                cells.put(cell, shownCell);
            }
        }
    }

    /**
     * Interaction entities only tell that somebody clicked the panel, the button is found by where the player looks at,
     * as they cannot be turned and are too coarse for the rows.
     */
    private void createInteractions(REntityServer server) {
        int count = (int) Math.ceil(layout.width() / INTERACTION_WIDTH);
        for (int i = 0; i < count; i++) {
            RInteraction interaction = new RInteraction(server, plane.at((i + 0.5) * layout.width() / count - layout.width() / 2, 0));
            interaction.setInteractionWidth((float) INTERACTION_WIDTH);
            interaction.setInteractionHeight((float) layout.height());
            interaction.setCallback((player, action) -> click(player));
        }
    }

    /**
     * Evaluates all texts again. Only needed if something changed without a click on the panel.
     */
    public void update() {
        if (isOpen()) cells.values().forEach(ShownCell::update);
    }

    private void click(Player player) {
        // The click arrives a tick later than the packet
        if (!isOpen()) return;

        ShownCell button = lookedAt(player);
        if (button == null || !canClick.test(player)) return;
        button.cell.action().run();
        update();
    }

    /**
     * Highlights the button the owner looks at.
     */
    @Override
    void tick() {
        ShownCell button = lookedAt(owner);
        if (button == hovered) return;

        if (hovered != null) hovered.display.setBackgroundColor(TRANSPARENT);
        if (button != null) button.display.setBackgroundColor(HOVERED);
        hovered = button;
    }

    private ShownCell lookedAt(Player player) {
        PanelPlane.Point point = plane.lookedAt(player.getEyeLocation());
        return point == null ? null : cells.get(layout.clickableAt(point.x(), point.y()));
    }
}
