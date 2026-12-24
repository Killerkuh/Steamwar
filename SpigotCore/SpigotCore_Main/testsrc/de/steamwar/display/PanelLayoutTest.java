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

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class PanelLayoutTest {

    private static final double WIDTH = 2.1;
    private static final double EPSILON = 1e-9;

    private final List<String> clicks = new ArrayList<>();
    private final PanelLayout layout = new PanelLayout(WIDTH);

    private PanelButton button(String name) {
        return new PanelButton(() -> name, () -> clicks.add(name));
    }

    private void click(double x, int row) {
        PanelLayout.Cell cell = layout.clickableAt(x, layout.rowY(row) + PanelLayout.ROW_HEIGHT / 2);
        assertNotNull(cell);
        cell.action().run();
    }

    @Test
    public void rowsGoFromTopToBottom() {
        layout.addText(() -> "title");
        layout.addButtons(button("first"));
        layout.addButtons(button("second"));

        assertEquals(3 * PanelLayout.ROW_HEIGHT, layout.height(), EPSILON);
        assertEquals(2 * PanelLayout.ROW_HEIGHT, layout.rowY(0), EPSILON);
        assertEquals(0, layout.rowY(2), EPSILON);
        click(0, 1);
        click(0, 2);
        assertEquals(List.of("first", "second"), clicks);
    }

    @Test
    public void textsAndPointsOutsideAreNotClickable() {
        layout.addText(() -> "title");
        layout.addButtons(button("button"));

        assertNull(layout.clickableAt(0, 1.5 * PanelLayout.ROW_HEIGHT));
        assertNull(layout.clickableAt(0, -0.01));
        assertNull(layout.clickableAt(0, layout.height() + 0.01));
        assertNull(layout.clickableAt(-WIDTH / 2 - 0.01, 0.1));
        assertNull(layout.clickableAt(WIDTH / 2 + 0.01, 0.1));
    }

    @Test
    public void halvesOfSettingStepInTheirDirection() {
        layout.addSetting(() -> "setting", step -> clicks.add("step " + step));

        click(-WIDTH / 2, 0);
        click(-0.01, 0);
        click(0, 0);
        click(WIDTH / 2 - 0.01, 0);
        assertEquals(List.of("step -1", "step -1", "step 1", "step 1"), clicks);
    }

    @Test
    public void buttonsShareTheRowEvenly() {
        layout.addButtons(button("a"), button("b"));
        layout.addButtons(button("c"), button("d"), button("e"));

        assertEquals(-WIDTH / 4, layout.rows().get(0).get(0).x(), EPSILON);
        assertEquals(WIDTH / 4, layout.rows().get(0).get(1).x(), EPSILON);
        assertEquals(0, layout.rows().get(1).get(1).x(), EPSILON);
        click(-0.01, 0);
        click(0.01, 0);
        click(-0.36, 1);
        click(0, 1);
        click(0.36, 1);
        assertEquals(List.of("a", "b", "c", "d", "e"), clicks);
    }

    private String texts(int row) {
        return layout.rows().get(row).stream().map(cell -> cell.text().get()).collect(Collectors.joining(","));
    }

    @Test
    public void sliderSelectsTheValueAtTheClickedPoint() {
        int[] value = {50};
        layout.addSlider(() -> "volume", 0, 100, () -> value[0], newValue -> value[0] = newValue);
        layout.addSlider(() -> "level", 1, 3, () -> value[0], newValue -> value[0] = newValue);

        assertEquals("volume" + ",§a■".repeat(5) + ",§8■".repeat(5), texts(0));
        assertNull(layout.clickableAt(-0.01, layout.rowY(0) + 0.01));
        click(0, 0);
        assertEquals(0, value[0]);
        click(WIDTH / 2 - 0.01, 0);
        assertEquals(100, value[0]);
        click(WIDTH / 4, 1);
        assertEquals(2, value[0]);
        assertEquals("level,§a■,§a■,§8■", texts(1));
    }

    @Test
    public void choiceMarksAndSelectsTheOption() {
        String[] selected = {"a"};
        layout.addChoice(List.of("a", "b"), name -> name, () -> selected[0], option -> selected[0] = option);

        assertEquals("§a● a,§7○ b", texts(0));
        click(0.01, 0);
        assertEquals("§7○ a,§a● b", texts(0));
    }
}
