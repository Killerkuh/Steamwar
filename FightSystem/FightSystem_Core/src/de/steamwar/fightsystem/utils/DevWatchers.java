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

package de.steamwar.fightsystem.utils;

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.linkage.Linked;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Players on a dev server who left survival with the gamemode command, for example to watch bots inside their machine.
 * They see everything and can go everywhere.
 */
@Linked
public class DevWatchers implements Listener {

    /** Normal fights must never offer this to players */
    public static final boolean ENABLED = ArenaMode.Normal.contains(Config.mode) && !System.getProperty("user.home").endsWith("minecraft");

    // Also read by netty threads
    private static final Set<UUID> watchers = ConcurrentHashMap.newKeySet();

    public static boolean isWatching(Player player) {
        return watchers.contains(player.getUniqueId());
    }

    /**
     * @return whether the player only watches and is not in the way of anything, also in a normal fight
     */
    public static boolean isOnlyWatching(Player player) {
        return player.getGameMode() == GameMode.SPECTATOR || isWatching(player);
    }

    /**
     * Has to be called after the gamemode has been changed by the player.
     */
    public static void update(Player player) {
        if (ENABLED) setWatching(player, isFree(player.getGameMode()));
    }

    private static boolean isFree(GameMode gameMode) {
        return gameMode == GameMode.CREATIVE || gameMode == GameMode.SPECTATOR;
    }

    private static void setWatching(Player player, boolean watching) {
        boolean changed = watching ? watchers.add(player.getUniqueId()) : watchers.remove(player.getUniqueId());
        if (!changed) return;

        FightSystem.getHullHider().updatePlayer(player);
        FightSystem.getTechHider().reloadChunks(player, Config.ArenaRegion, Region.EMPTY);
    }

    public DevWatchers() {
        new StateDependentListener(ENABLED, FightState.All, this);
    }

    // The fight also puts players back into survival, for example for the next round
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        if (!isFree(event.getNewGameMode())) setWatching(event.getPlayer(), false);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        watchers.remove(event.getPlayer().getUniqueId());
    }
}
