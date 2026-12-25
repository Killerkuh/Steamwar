/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.lobby.map;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Tournament tree. The last fight is on the right, the fights whose winners meet there are to its left.
 */
class Bracket {

    private static final int MAX_ROUNDS = 5;
    private static final int MAX_SLOTS = 9;
    private static final int MARGIN = 16;
    private static final int TOP = 72;
    private static final int GAP = 28;
    private static final int MAX_COLUMN_WIDTH = 330;
    private static final int MAX_SLOT_HEIGHT = 110;
    private static final int LINE = 2;

    /**
     * @param shortName shown if the name does not fit
     */
    record Side(String name, String shortName) {
    }

    /**
     * @param winner  0 if there is none yet, 1 for blue, 2 for red
     * @param sources ids of the matches whose winners play in this match
     */
    record Match(int id, Side blue, Side red, int winner, boolean running, List<Integer> sources) {
    }

    /**
     * @param round 0 for the last round
     * @param slot  vertical position
     */
    private record Box(Match match, int round, double slot, List<Box> sources) {
    }

    private final Map<Integer, Match> matches;
    private final List<Match> lastMatches;

    private final List<Box> boxes = new ArrayList<>();
    private final Set<Integer> placed = new HashSet<>();
    private int slots;

    /**
     * @param matches the last match first
     */
    Bracket(List<Match> matches) {
        this.matches = matches.stream().collect(Collectors.toMap(Match::id, match -> match));
        Set<Integer> sources = matches.stream().flatMap(match -> match.sources().stream()).collect(Collectors.toSet());
        lastMatches = matches.stream().filter(match -> !sources.contains(match.id())).toList();

        // Drop the first rounds if the tree is too high
        int rounds = MAX_ROUNDS;
        do {
            layout(rounds--);
        } while (slots > MAX_SLOTS && rounds > 0);
    }

    private void layout(int rounds) {
        boxes.clear();
        placed.clear();
        slots = 0;
        lastMatches.forEach(match -> place(match, 0, rounds));
    }

    private Box place(Match match, int round, int rounds) {
        placed.add(match.id());
        List<Box> sources = new ArrayList<>();
        if (round + 1 < rounds) {
            for (int id : match.sources()) {
                if (matches.containsKey(id) && !placed.contains(id)) sources.add(place(matches.get(id), round + 1, rounds));
            }
        }
        double slot = sources.isEmpty() ? slots++ : (sources.getFirst().slot() + sources.getLast().slot()) / 2;
        Box box = new Box(match, round, slot, sources);
        boxes.add(box);
        return box;
    }

    byte[] draw(String title, String subtitle) {
        SlideCanvas canvas = new SlideCanvas();
        int subtitleWidth = SlideCanvas.textWidth(subtitle, 3);
        int titleScale = SlideCanvas.fittingScale(title, 5, SlideCanvas.WIDTH - 3 * MARGIN - subtitleWidth);
        canvas.text(title, MARGIN, 36 - 4 * titleScale, titleScale, SlideCanvas.YELLOW);
        canvas.rightAlignedText(subtitle, SlideCanvas.WIDTH - MARGIN, 24, 3, SlideCanvas.GRAY);

        int columns = boxes.stream().mapToInt(Box::round).max().orElse(0) + 1;
        int columnWidth = Math.min((SlideCanvas.WIDTH - 2 * MARGIN + GAP) / columns, MAX_COLUMN_WIDTH);
        int boxWidth = columnWidth - GAP;
        int height = SlideCanvas.HEIGHT - TOP - MARGIN;
        int slotHeight = Math.min(height / Math.clamp(slots, 1, MAX_SLOTS), MAX_SLOT_HEIGHT);
        int scale = slotHeight >= 76 && boxWidth >= 240 ? 3 : 2;
        int rowHeight = 8 * scale + 4;
        int left = (SlideCanvas.WIDTH - columns * columnWidth + GAP) / 2;
        int top = TOP + Math.max(height - slots * slotHeight, 0) / 2;

        for (Box box : boxes) {
            int x = left + (columns - 1 - box.round()) * columnWidth;
            int y = centerY(box, top, slotHeight);
            for (Box source : box.sources()) {
                int sourceY = centerY(source, top, slotHeight);
                canvas.fill(x - GAP, sourceY, GAP / 2, LINE, SlideCanvas.GRAY);
                canvas.fill(x - GAP / 2, Math.min(y, sourceY), LINE, Math.abs(y - sourceY) + LINE, SlideCanvas.GRAY);
                canvas.fill(x - GAP / 2, y, GAP / 2, LINE, SlideCanvas.GRAY);
            }

            Match match = box.match();
            if (match.running()) {
                canvas.fill(x - LINE, y - rowHeight - LINE, boxWidth + 2 * LINE, 2 * rowHeight + 3 * LINE, SlideCanvas.YELLOW);
            }
            drawSide(canvas, match.blue(), match.winner() == 2, x, y - rowHeight, boxWidth, rowHeight, scale);
            drawSide(canvas, match.red(), match.winner() == 1, x, y + LINE, boxWidth, rowHeight - LINE + 1, scale);
        }
        return canvas.pixels();
    }

    private static int centerY(Box box, int top, int slotHeight) {
        return top + (int) ((box.slot() + 0.5) * slotHeight);
    }

    private static void drawSide(SlideCanvas canvas, Side side, boolean lost, int x, int y, int width, int height, int scale) {
        canvas.fill(x, y, width, height, SlideCanvas.PANEL);
        String name = SlideCanvas.textWidth(side.name(), scale) <= width - 8 ? side.name() : side.shortName();
        if (lost) {
            name = "§8" + name.replaceAll("§.", "");
        }
        canvas.text(name, x + 6, y + 2, scale, SlideCanvas.WHITE);
    }
}
