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
import org.bukkit.Bukkit;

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

    private List<Fight> fights = List.of();
    private List<Slide> slides = List.of();

    List<Slide> get() {
        List<Fight> current = Fightserver.getFights().stream()
                .filter(info -> !info.getBluePlayers().isEmpty() || !info.getRedPlayers().isEmpty())
                .sorted(Comparator.comparing(FightInfoPacket::getServerName))
                .map(Fight::of)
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

            int nameWidth = CENTER - MARGIN - 10 - VERSUS_SPACE;
            int scale = Math.min(SlideCanvas.fittingScale(fight.blue(), 4, nameWidth), SlideCanvas.fittingScale(fight.red(), 4, nameWidth));
            int nameY = y + 50 - 4 * scale;
            canvas.rightAlignedText(fight.blue(), CENTER - VERSUS_SPACE, nameY, scale, SlideCanvas.WHITE);
            canvas.centeredText("vs", CENTER, y + 42, 2, SlideCanvas.GRAY);
            canvas.text(fight.red(), CENTER + VERSUS_SPACE, nameY, scale, SlideCanvas.WHITE);
            y += ROW_HEIGHT;
        }
        return canvas.pixels();
    }

    private static String message(String key) {
        return LobbySystem.getMessage().parse(key, Bukkit.getConsoleSender());
    }

    record Fight(String arena, String players, String state, String blue, String red) {

        private static Fight of(FightInfoPacket info) {
            SchematicType type = SchematicType.fromDB(info.getGameMode());
            String gameMode = type != null ? type.name() : info.getGameMode();
            String state = stateName(info.getFightState());
            if (FightserverPortal.fightStateCountdown(info.getFightState())) {
                state += String.format(" %d:%02d", info.getCountdown() / 60, info.getCountdown() % 60);
            }
            return new Fight(gameMode + " - " + info.getServerName(), info.getBluePlayers().size() + " vs " + info.getRedPlayers().size(), state, info.getBlueName(), info.getRedName());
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
    }
}
