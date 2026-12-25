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

import de.steamwar.lobby.Fightserver;
import de.steamwar.lobby.LobbySystem;
import de.steamwar.lobby.portal.FightserverPortal;
import de.steamwar.network.packets.common.FightInfoPacket;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Overview of all arenas with players in a team.
 */
class FightSlides {

    private static final int FIGHTS_PER_SLIDE = 5;
    private static final int MARGIN = 24;
    private static final int TOP = 84;
    private static final int ROW_HEIGHT = 84;
    private static final int PANEL_HEIGHT = 74;
    private static final int CENTER = SlideCanvas.WIDTH / 2;
    private static final int VERSUS_SPACE = 36;
    private static final int SIDE_WIDTH = CENTER - MARGIN - 10 - VERSUS_SPACE;
    private static final int MAX_HEADS = 7;
    private static final int HEAD_SCALE = 4;
    private static final int HEAD_BORDER = 2;
    private static final int HEAD_SIZE = PlayerHeads.SIZE * HEAD_SCALE + 2 * HEAD_BORDER;
    private static final int HEAD_SPACE = HEAD_SIZE + 6;
    // Only the servers of event fights are named after the teams
    private static final String EVENT_SERVER_NAME = "_vs_";

    private final PlayerHeads heads = new PlayerHeads();

    private List<Fight> fights = List.of();
    private List<Slide> slides = List.of();

    List<Slide> get() {
        List<Fight> current = Fightserver.getFights().stream()
                .filter(info -> !info.getBluePlayers().isEmpty() || !info.getRedPlayers().isEmpty())
                .sorted(Comparator.comparing(FightInfoPacket::getServerName))
                .map(this::fight)
                .toList();
        if (current.equals(fights)) return slides;

        fights = current;
        List<Slide> drawn = new ArrayList<>();
        for (int i = 0; i < current.size(); i += FIGHTS_PER_SLIDE) {
            drawn.add(new Slide("fights" + i, draw(message("BANNER_FIGHTS_TITLE"), current.subList(i, Math.min(i + FIGHTS_PER_SLIDE, current.size())))));
        }
        slides = drawn;
        return slides;
    }

    static byte[] draw(String title, List<Fight> fights) {
        SlideCanvas canvas = new SlideCanvas();
        canvas.centeredText(title, CENTER, 24, 5, SlideCanvas.YELLOW);

        int y = TOP;
        for (Fight fight : fights) {
            canvas.fill(MARGIN, y, SlideCanvas.WIDTH - 2 * MARGIN, PANEL_HEIGHT, SlideCanvas.PANEL);
            canvas.text(fight.arena(), MARGIN + 10, y + 8, 2, SlideCanvas.GRAY);
            canvas.centeredText(fight.players(), CENTER, y + 8, 2, SlideCanvas.GRAY);
            canvas.rightAlignedText(fight.state(), SlideCanvas.WIDTH - MARGIN - 10, y + 8, 2, SlideCanvas.YELLOW);

            Side blue = fight.blue();
            Side red = fight.red();
            int scale = Math.min(blue.nameScale(), red.nameScale());
            int nameY = y + 50 - 4 * scale;
            for (int i = 0; i < blue.heads().size(); i++) {
                drawHead(canvas, blue, i, CENTER - VERSUS_SPACE - HEAD_SIZE - i * HEAD_SPACE, y + 50 - HEAD_SIZE / 2);
            }
            canvas.rightAlignedText(blue.name(), CENTER - VERSUS_SPACE - blue.headsWidth(), nameY, scale, SlideCanvas.WHITE);
            canvas.centeredText("vs", CENTER, y + 42, 2, SlideCanvas.GRAY);
            for (int i = 0; i < red.heads().size(); i++) {
                drawHead(canvas, red, i, CENTER + VERSUS_SPACE + i * HEAD_SPACE, y + 50 - HEAD_SIZE / 2);
            }
            canvas.text(red.name(), CENTER + VERSUS_SPACE + red.headsWidth(), nameY, scale, SlideCanvas.WHITE);
            y += ROW_HEIGHT;
        }
        return canvas.pixels();
    }

    private static void drawHead(SlideCanvas canvas, Side side, int index, int x, int y) {
        canvas.fill(x, y, HEAD_SIZE, HEAD_SIZE, SlideCanvas.startColor(side.name()));
        canvas.image(side.heads().get(index), PlayerHeads.SIZE, x + HEAD_BORDER, y + HEAD_BORDER, HEAD_SCALE);
    }

    private static String message(String key) {
        return LobbySystem.getMessage().parse(key, Bukkit.getConsoleSender());
    }

    private Fight fight(FightInfoPacket info) {
        SchematicType type = SchematicType.fromDB(info.getGameMode());
        String gameMode = type != null ? type.name() : info.getGameMode();
        String state = stateName(info.getFightState());
        if (FightserverPortal.fightStateCountdown(info.getFightState())) {
            state += String.format(" %d:%02d", info.getCountdown() / 60, info.getCountdown() % 60);
        }
        return new Fight(gameMode + " - " + info.getServerName(), info.getBluePlayers().size() + " vs " + info.getRedPlayers().size(), state,
                side(info, info.getBlueName(), info.getBluePlayers()), side(info, info.getRedName(), info.getRedPlayers()));
    }

    /**
     * Outside of events the team names say nothing about who is fighting, so the players are shown instead.
     */
    private Side side(FightInfoPacket info, String teamName, List<Integer> players) {
        if (players.isEmpty() || info.getServerName().contains(EVENT_SERVER_NAME)) return new Side(teamName, List.of());

        String color = ChatColor.getLastColors(teamName);
        List<SteamwarUser> shown = players.stream().sorted().limit(MAX_HEADS).map(SteamwarUser::byId).toList();
        String name = "";
        if (players.size() == 1) {
            name = shown.getFirst().getUserName();
        } else if (players.size() > MAX_HEADS) {
            name = "+" + (players.size() - MAX_HEADS);
        }
        return new Side(color + name, shown.stream().map(user -> heads.get(user.getUUID())).toList());
    }

    private static String stateName(String state) {
        return switch (state) {
            case "waiting", "PRE_LEADER_SETUP" -> message("BANNER_FIGHT_WAITING");
            case "PRE_SCHEM_SETUP" -> message("BANNER_FIGHT_SCHEMATIC");
            case "PRE_RUNNING" -> message("BANNER_FIGHT_STARTING");
            case "fighting", "RUNNING", "running" -> message("BANNER_FIGHT_RUNNING");
            case "end", "SPECTATE" -> message("BANNER_FIGHT_FINISHED");
            default -> message("BANNER_FIGHT_PREPARING");
        };
    }

    record Fight(String arena, String players, String state, Side blue, Side red) {
    }

    /**
     * @param name  starts with the color of the team
     * @param heads from the center to the outside, see {@link PlayerHeads#get}
     */
    record Side(String name, List<int[]> heads) {

        private int headsWidth() {
            return heads.size() * HEAD_SPACE;
        }

        private int nameScale() {
            return SlideCanvas.fittingScale(name, 4, SIDE_WIDTH - headsWidth());
        }
    }
}
