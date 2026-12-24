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

package de.steamwar.velocitycore;

import com.velocitypowered.api.proxy.Player;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.persistent.Subserver;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.IgnoreSystem;
import de.steamwar.sql.Punishment;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.velocitycore.commands.ChallengeCommand;
import lombok.experimental.UtilityClass;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.title.Title;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Players looking for an opponent with /fight or /historic. They can keep playing until they are matched.
 * Two players match if they chose the same map or at least one of them chose none.
 * If their maps differ, the player already waiting is asked whether the other map is okay.
 */
@UtilityClass
public class FightQueue {

    private static final long ANNOUNCE_COOLDOWN = TimeUnit.SECONDS.toMillis(30);
    private static final long FIGHT_START_TIME = TimeUnit.SECONDS.toMillis(10);

    private static final List<Search> searches = new CopyOnWriteArrayList<>();
    private static final Map<Search, Long> lastAnnounced = new ConcurrentHashMap<>();
    private static final Map<Player, Long> lastFightStart = new ConcurrentHashMap<>();

    /**
     * Starts the search, changes its map or stops it if the player already searches with the same map.
     *
     * @param map null if any map is okay
     */
    public static void toggle(PlayerChatter sender, GameModeConfig<String, String> mode, String map) {
        Player player = sender.getPlayer();
        // A second click on the same message must not queue players whose arena is still starting
        boolean fightStarting = System.currentTimeMillis() - lastFightStart.getOrDefault(player, 0L) < FIGHT_START_TIME;
        if (fightStarting || inArena(player)) {
            sender.system("FIGHT_IN_ARENA");
            return;
        }

        Search search = new Search(player, mode, map);
        if (!addOrRemove(search)) {
            sender.system("FIGHT_QUEUE_LEFT", mode.GameName);
            return;
        }

        List<Search> opponents = searches.stream().filter(search::canFight).toList();
        for (Search opponent : opponents) {
            if (opponent.mapMatches(search) && claim(opponent, search)) {
                startFight(opponent, search);
                return;
            }
        }
        // Someone else was matched with this player in the meantime
        if (!searches.contains(search)) return;

        sender.system("FIGHT_QUEUE_JOINED", new Message("FIGHT_QUEUE_LEAVE_HOVER"), search.clickEvent(), mode.GameName, search.mapMessage());
        List<Search> otherMaps = opponents.stream().filter(opponent -> !opponent.mapMatches(search)).toList();
        otherMaps.forEach(opponent -> opponent.sendTo(sender));
        announce(search, otherMaps);
    }

    /**
     * @return if the player is searching now
     */
    private static synchronized boolean addOrRemove(Search search) {
        if (searches.remove(search)) return false;

        searches.removeIf(other -> other.player().equals(search.player()) && other.sameMode(search));
        searches.add(search);
        return true;
    }

    /**
     * @return false if one of the players stopped searching or was matched with someone else
     */
    private static synchronized boolean claim(Search first, Search second) {
        if (!searches.contains(first) || !searches.contains(second)) return false;

        fightStarts(first.player());
        fightStarts(second.player());
        return true;
    }

    private static void startFight(Search waiting, Search joining) {
        GameModeConfig<String, String> mode = joining.mode();
        String map = joining.map() != null ? joining.map() : waiting.map();
        if (map == null) map = mode.getRandomMap();

        showTitle(waiting.player(), "FIGHT_QUEUE_FOUND_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", joining.player(), mode.GameName, map));
        showTitle(joining.player(), "FIGHT_QUEUE_FOUND_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", waiting.player(), mode.GameName, map));
        ChallengeCommand.startDuel(waiting.player(), joining.player(), mode, map);
    }

    private static void announce(Search search, List<Search> otherMaps) {
        long now = System.currentTimeMillis();
        if (now - lastAnnounced.getOrDefault(search, 0L) < ANNOUNCE_COOLDOWN) return;
        lastAnnounced.put(search, now);

        Set<Player> informed = new HashSet<>();
        informed.add(search.player());
        for (Search opponent : otherMaps) {
            Player player = opponent.player();
            informed.add(player);
            Chatter.of(player).system("FIGHT_QUEUE_ASK_MAP", new Message("FIGHT_BROADCAST_HOVER", search.player()), search.clickEvent(), search.player(), search.mode().GameName, search.map());
            showTitle(player, "FIGHT_QUEUE_ASK_MAP_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", search.player(), search.mode().GameName, search.map()));
        }

        Chatter.allPlayers().filter(player -> !informed.contains(player)).map(Chatter::of).forEach(search::sendTo);
    }

    private static void showTitle(Player player, String title, Message subtitle) {
        Chatter chatter = Chatter.of(player);
        player.showTitle(Title.title(chatter.parse(title), chatter.parse(subtitle)));
    }

    public static void sendList(PlayerChatter sender, boolean historic) {
        List<Search> listed = searches.stream().filter(search -> search.mode().Server.Historic == historic).toList();
        if (listed.isEmpty()) return;

        sender.system("FIGHT_QUEUE_LIST_HEAD");
        for (Search search : listed) {
            Player player = search.player();
            Message hover = player.equals(sender.getPlayer()) ? new Message("FIGHT_QUEUE_LEAVE_HOVER") : new Message("FIGHT_BROADCAST_HOVER", player);
            sender.prefixless("FIGHT_QUEUE_LIST_ENTRY", hover, search.clickEvent(), search.mode().GameName, player, search.mapMessage());
        }
    }

    public static void sendSearches(Chatter chatter) {
        searches.forEach(search -> search.sendTo(chatter));
    }

    /**
     * Ends all searches of a player whose fight is about to start.
     */
    public static void fightStarts(Player player) {
        lastFightStart.put(player, System.currentTimeMillis());
        searches.removeIf(search -> search.player().equals(player));
    }

    public static void joinedArena(Player player) {
        if (searches.removeIf(search -> search.player().equals(player))) {
            Chatter.of(player).system("FIGHT_QUEUE_LEFT_ARENA");
        }
    }

    public static void remove(Player player) {
        searches.removeIf(search -> search.player().equals(player));
        lastAnnounced.keySet().removeIf(search -> search.player().equals(player));
        lastFightStart.remove(player);
    }

    private static boolean inArena(Player player) {
        return Subserver.isArena(Subserver.getSubserver(player));
    }

    private record Search(Player player, GameModeConfig<String, String> mode, String map) {

        private boolean sameMode(Search other) {
            return mode.getChatName().equals(other.mode.getChatName());
        }

        private boolean mapMatches(Search other) {
            return map == null || other.map == null || map.equals(other.map);
        }

        private boolean canFight(Search other) {
            return !player.equals(other.player) && sameMode(other) && !inArena(other.player)
                    && !IgnoreSystem.isIgnored(player.getUniqueId(), other.player.getUniqueId())
                    && !IgnoreSystem.isIgnored(other.player.getUniqueId(), player.getUniqueId())
                    && !SteamwarUser.get(other.player.getUniqueId()).isPunished(Punishment.PunishmentType.NoFightServer);
        }

        /**
         * Runs the command that matches this search, or stops it for the searching player.
         */
        private ClickEvent clickEvent() {
            String command = (mode.Server.Historic ? "/historic " : "/fight ") + mode.getChatName();
            return ClickEvent.runCommand(map == null ? command : command + " " + map);
        }

        private Object mapMessage() {
            return map == null ? "" : new Message("CHALLENGE_CHALLENGED_MAP", map);
        }

        private void sendTo(Chatter chatter) {
            chatter.system(mode.Server.Historic ? "HISTORIC_BROADCAST" : "FIGHT_BROADCAST", new Message("FIGHT_BROADCAST_HOVER", player), clickEvent(), mode.GameName, player, mapMessage());
        }
    }
}
