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

package de.steamwar.fightsystem.highlight;

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.countdown.Countdown;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependent;
import de.steamwar.fightsystem.states.StateDependentCountdown;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.UserConfig;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Shows the {@link HighlightShow} after every fight and on demand.
 */
@Linked
public class HighlightDirector extends StateDependent {

    private static final String CONFIG_KEY = "FightHighlights";
    private static final String CONFIG_OFF = "off";

    private static final int MAX_SCENES = 3;
    private static final int FINISH_DELAY = 20;
    // Leaves time for the title of the winner
    private static final int SHOW_DELAY = 50;
    private static final int RESERVED_TICKS = 40;

    private BukkitTask finishTask = null;
    private HighlightShow show = null;

    public HighlightDirector() {
        super(ArenaMode.AntiTestCheckPrepare, FightState.Spectate);
        register();
    }

    @Override
    public void enable() {
        if (ArenaMode.Replay.contains(Config.mode)) {
            // Otherwise a replay that was fast-forwarded with /tick sprint would also skip the show and the time to watch it
            Bukkit.getServerTickManager().stopSprinting();
            // The recording removes all remaining players and TNT right after the end of the fight
            finishTape();
            scheduleShow(SHOW_DELAY);
        } else {
            finishTask = Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> {
                finishTape();
                scheduleShow(SHOW_DELAY - FINISH_DELAY);
            }, FINISH_DELAY);
        }
    }

    @Override
    public void disable() {
        if (finishTask != null) {
            finishTask.cancel();
            finishTask = null;
        }
        if (show != null) show.abort();
    }

    private void finishTape() {
        FightTeam winner = FightSystem.getLastWinner();
        Side loser = Side.NONE;
        if (winner != null) loser = winner.isBlue() ? Side.RED : Side.BLUE;
        HighlightRecorder.getTape().finish(loser);
    }

    private void scheduleShow(int delay) {
        HighlightTape tape = HighlightRecorder.getTape();
        if (tape.getBest(1).isEmpty()) return;

        List<UUID> players = Bukkit.getOnlinePlayers().stream().map(Player::getUniqueId).toList();
        Bukkit.getScheduler().runTaskAsynchronously(FightSystem.getPlugin(), () -> {
            Set<UUID> audience = players.stream().filter(HighlightDirector::isAutomatic).collect(Collectors.toSet());
            Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> {
                if (FightState.getFightState() != FightState.SPECTATE || HighlightRecorder.getTape() != tape) return;
                show(audience.stream().map(Bukkit::getPlayer).filter(player -> player != null && HighlightShow.canWatch(player)).toList());
            }, delay);
        });
    }

    private static boolean isAutomatic(UUID player) {
        return !CONFIG_OFF.equals(UserConfig.getConfig(player, CONFIG_KEY));
    }

    /**
     * @return whether the highlights are shown automatically from now on
     */
    public boolean toggleAutomatic(Player player) {
        boolean automatic = !isAutomatic(player.getUniqueId());
        UserConfig.updatePlayerConfig(player.getUniqueId(), CONFIG_KEY, automatic ? null : CONFIG_OFF);
        return automatic;
    }

    /**
     * Joins or leaves the running show or starts it again.
     *
     * @return false if there is nothing to show
     */
    public boolean toggle(Player player) {
        if (show != null && show.isWatching(player)) {
            show.leave(player);
            return true;
        }
        if (FightState.getFightState() != FightState.SPECTATE || !HighlightShow.canWatch(player)) return false;
        return show(List.of(player));
    }

    private boolean show(Collection<Player> audience) {
        if (audience.isEmpty()) return false;
        if (show == null) {
            List<HighlightScene> scenes = planScenes();
            if (scenes.isEmpty()) return false;
            show = new HighlightShow(HighlightRecorder.getTape(), scenes, () -> show = null);
        }
        audience.forEach(show::join);
        return true;
    }

    /**
     * @return the scenes that fit into the remaining time, the best one last
     */
    private List<HighlightScene> planScenes() {
        HighlightTape tape = HighlightRecorder.getTape();
        if (!tape.isFinished()) return List.of();

        Countdown countdown = StateDependentCountdown.getMainCountdown();
        int remainingTicks = countdown == null ? Integer.MAX_VALUE : countdown.getTimeLeft() * 20 - RESERVED_TICKS;

        List<HighlightScene> scenes = new ArrayList<>();
        for (Impact impact : tape.getBest(MAX_SCENES)) {
            HighlightScene scene = new HighlightScene(tape, impact, scenes.size() + 1);
            remainingTicks -= scene.duration();
            if (remainingTicks < 0) break;
            scenes.add(scene);
        }
        Collections.reverse(scenes);
        return scenes;
    }
}
