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

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Where the texts and buttons of a panel are. The rows are added from top to bottom, x is 0 in the middle of the panel
 * and grows to the right, y is 0 at the bottom of the panel and grows upwards.
 */
class PanelLayout {

    static final double ROW_HEIGHT = 0.17;
    private static final double ARROW_MARGIN = 0.1;
    private static final int MAX_SLIDER_STEPS = 10;

    /**
     * A text and the part of its row that can be clicked.
     *
     * @param x      the middle of the text
     * @param action null if this is only a text
     */
    record Cell(Supplier<String> text, double x, double minX, double maxX, Runnable action) {

        private boolean isClickableAt(double x) {
            return action != null && x >= minX && x < maxX;
        }
    }

    private final double width;
    private final List<List<Cell>> rows = new ArrayList<>();

    PanelLayout(double width) {
        this.width = width;
    }

    /**
     * @return a layout that does not change if rows are added to this one
     */
    PanelLayout copy() {
        PanelLayout copy = new PanelLayout(width);
        copy.rows.addAll(rows);
        return copy;
    }

    void addText(Supplier<String> text) {
        rows.add(List.of(label(text)));
    }

    void addSetting(Supplier<String> text, IntConsumer change) {
        rows.add(List.of(
                new Cell(() -> "§e◀", -width / 2 + ARROW_MARGIN, -width / 2, 0, () -> change.accept(-1)),
                new Cell(() -> "§e▶", width / 2 - ARROW_MARGIN, 0, width / 2, () -> change.accept(1)),
                label(text)
        ));
    }

    void addButtons(PanelButton... buttons) {
        List<Cell> row = new ArrayList<>();
        for (int i = 0; i < buttons.length; i++) {
            double minX = -width / 2 + i * width / buttons.length;
            double maxX = -width / 2 + (i + 1) * width / buttons.length;
            row.add(new Cell(buttons[i].text(), (minX + maxX) / 2, minX, maxX, buttons[i].action()));
        }
        rows.add(row);
    }

    void addToggle(Supplier<String> text, BooleanSupplier value, Runnable toggle) {
        addButtons(new PanelButton(() -> text.get() + (value.getAsBoolean() ? " §a✔" : " §c✘"), toggle));
    }

    <T> void addChoice(List<T> options, Function<T, String> name, Supplier<T> selected, Consumer<T> select) {
        addButtons(options.stream()
                .map(option -> new PanelButton(() -> (option.equals(selected.get()) ? "§a● " : "§7○ ") + name.apply(option), () -> select.accept(option)))
                .toArray(PanelButton[]::new));
    }

    /**
     * Every step is a text of its own, so it is exactly where it can be clicked.
     */
    void addSlider(Supplier<String> text, int min, int max, IntSupplier value, IntConsumer change) {
        if (min >= max) throw new IllegalArgumentException("A slider from " + min + " to " + max + " has no steps");

        List<Cell> row = new ArrayList<>();
        row.add(new Cell(text, -width / 4, -width / 2, 0, null));
        long range = (long) max - min;
        int steps = (int) Math.min(range + 1, MAX_SLIDER_STEPS);
        double stepWidth = width / 2 / steps;
        for (int i = 0; i < steps; i++) {
            int stepValue = (int) (min + Math.round(i * (double) range / (steps - 1)));
            row.add(new Cell(() -> value.getAsInt() >= stepValue ? "§a■" : "§8■", (i + 0.5) * stepWidth, i * stepWidth, (i + 1) * stepWidth, () -> change.accept(stepValue)));
        }
        rows.add(row);
    }

    private Cell label(Supplier<String> text) {
        return new Cell(text, 0, -width / 2, width / 2, null);
    }

    double width() {
        return width;
    }

    double height() {
        return rows.size() * ROW_HEIGHT;
    }

    List<List<Cell>> rows() {
        return rows;
    }

    boolean isClickable() {
        return rows.stream().flatMap(List::stream).anyMatch(cell -> cell.action() != null);
    }

    /**
     * @param row counted from the top
     * @return the bottom of the row
     */
    double rowY(int row) {
        return (rows.size() - 1 - row) * ROW_HEIGHT;
    }

    /**
     * @return the cell that is clicked at this point or null if there is nothing to click
     */
    Cell clickableAt(double x, double y) {
        int row = rows.size() - 1 - (int) Math.floor(y / ROW_HEIGHT);
        if (row < 0 || row >= rows.size()) return null;

        for (Cell cell : rows.get(row)) {
            if (cell.isClickableAt(x)) return cell;
        }
        return null;
    }
}
