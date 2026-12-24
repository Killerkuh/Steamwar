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
import de.steamwar.persistent.FightSearch;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static de.steamwar.persistent.Storage.fightSearches;

/**
 * Players looking for an opponent with /fight or /historic. They can keep playing until they are matched.
 * Two players match if they chose the same map or at least one of them chose none.
 * If their maps differ, the player already waiting is asked whether the other map is okay.
 * The searches themselves are kept in {@link de.steamwar.persistent.Storage} to survive a softreload.
 */
@UtilityClass
public class FightQueue {

    private static final long ANNOUNCE_COOLDOWN = TimeUnit.SECONDS.toMillis(30);
    private static final long FIGHT_START_TIME = TimeUnit.SECONDS.toMillis(10);

    private static final Map<FightSearch, Long> lastAnnounced = new ConcurrentHashMap<>();
    private static final Map<Player, Long> lastFightStart = new ConcurrentHashMap<>();

    /**
     * Starts the search, changes its map or stops it if the player already searches with the same map.
     *
     * @param map null if any map is okay
     */
    public static void toggle(PlayerChatter sender, GameModeConfig<String, String> mode, String map) {
        Player player = sender.getPlayer();
        if (isFightStarting(player) || inArena(player)) {
            sender.system("FIGHT_IN_ARENA");
            return;
        }

        FightSearch search = new FightSearch(player, getInternalName(mode), map);
        if (!addOrRemove(search)) {
            sender.system("FIGHT_QUEUE_LEFT", mode.GameName);
            return;
        }

        List<FightSearch> opponents = findOpponents(search);
        if (match(search, mode, opponents)) return;
        // Someone else was matched with this player in the meantime
        if (!fightSearches.contains(search)) return;

        sender.system("FIGHT_QUEUE_JOINED", new Message("FIGHT_QUEUE_LEAVE_HOVER"), leaveEvent(mode), mode.GameName, mapMessage(search));
        List<FightSearch> otherMaps = opponents.stream().filter(opponent -> !opponent.mapMatches(search)).toList();
        otherMaps.forEach(opponent -> sendTo(sender, opponent));
        announce(search, mode, otherMaps);
    }

    /**
     * Starts the fight against a searching player, used by the clickable messages.
     * These can be outdated, so this never puts the accepting player into the queue.
     */
    public static void accept(PlayerChatter sender, String opponent, GameModeConfig<String, String> mode, String map) {
        Player player = sender.getPlayer();
        if (isFightStarting(player) || inArena(player)) {
            sender.system("FIGHT_IN_ARENA");
            return;
        }

        FightSearch accepted = new FightSearch(player, getInternalName(mode), map);
        FightSearch search = findOpponents(accepted).stream()
                .filter(other -> other.player().getUsername().equalsIgnoreCase(opponent))
                .findFirst().orElse(null);
        if (search != null && !Objects.equals(search.map(), map)) {
            // The map was changed after the clicked message, so the player has to accept the new one
            sendTo(sender, search);
            return;
        }

        if (search == null || !claimAccepted(search, player)) {
            sender.system("FIGHT_QUEUE_OUTDATED", new Message("FIGHT_QUEUE_OUTDATED_HOVER"), ClickEvent.runCommand(command(mode) + mode.getChatName() + mapArgument(map)), opponent, mode.GameName);
            return;
        }
        startFight(search, accepted, mode);
    }

    public static void leave(PlayerChatter sender, GameModeConfig<String, String> mode) {
        String internalName = getInternalName(mode);
        fightSearches.removeIf(search -> search.player().equals(sender.getPlayer()) && search.mode().equals(internalName));
        sender.system("FIGHT_QUEUE_LEFT", mode.GameName);
    }

    /**
     * Adapts the searches to the current gamemodes, call it after these were reloaded.
     * If a chosen map is gone any map is okay, which can also match waiting players.
     */
    public static void reload() {
        if (VelocityCore.get().getConfig().isEventmode()) {
            fightSearches.clear();
            return;
        }

        for (FightSearch search : fightSearches) {
            Player player = search.player();
            GameModeConfig<String, String> mode = getMode(search);
            if (!player.isActive() || inArena(player)) {
                // Disconnects and server switches during a softreload are missed
                fightSearches.remove(search);
            } else if (mode == null || !mode.isActive()) {
                if (fightSearches.remove(search)) Chatter.of(player).system("FIGHT_QUEUE_LEFT", search.mode());
            } else if (search.map() != null) {
                updateMap(search, mode);
            }
        }

        for (FightSearch search : fightSearches) {
            GameModeConfig<String, String> mode = getMode(search);
            if (mode == null || !fightSearches.contains(search) || isPunished(search.player())) continue;
            match(search, mode, findOpponents(search));
        }
    }

    private static void updateMap(FightSearch search, GameModeConfig<String, String> mode) {
        String map = mode.convertToRealMapName(search.map());
        if (search.map().equals(map)) return;

        synchronized (fightSearches) {
            int index = fightSearches.indexOf(search);
            if (index == -1) return;
            fightSearches.set(index, new FightSearch(search.player(), search.mode(), map));
        }
        if (map == null) Chatter.of(search.player()).system("FIGHT_QUEUE_MAP_GONE", search.map(), mode.GameName);
    }

    /**
     * @return if the player is searching now
     */
    private static boolean addOrRemove(FightSearch search) {
        synchronized (fightSearches) {
            if (fightSearches.remove(search)) return false;

            fightSearches.removeIf(other -> other.player().equals(search.player()) && other.mode().equals(search.mode()));
            fightSearches.add(search);
            return true;
        }
    }

    private static List<FightSearch> findOpponents(FightSearch search) {
        return fightSearches.stream().filter(other -> canFight(search, other)).toList();
    }

    private static boolean canFight(FightSearch search, FightSearch other) {
        UUID player = search.player().getUniqueId();
        UUID opponent = other.player().getUniqueId();
        return !player.equals(opponent) && search.mode().equals(other.mode()) && !inArena(other.player())
                && !IgnoreSystem.isIgnored(player, opponent)
                && !IgnoreSystem.isIgnored(opponent, player)
                && !isPunished(other.player());
    }

    /**
     * @return if a fight starts
     */
    private static boolean match(FightSearch search, GameModeConfig<String, String> mode, List<FightSearch> opponents) {
        for (FightSearch opponent : opponents) {
            if (opponent.mapMatches(search) && claim(opponent, search)) {
                startFight(opponent, search, mode);
                return true;
            }
        }
        return false;
    }

    /**
     * @return false if one of the players stopped searching or was matched with someone else
     */
    private static boolean claim(FightSearch first, FightSearch second) {
        synchronized (fightSearches) {
            if (!fightSearches.contains(first) || !fightSearches.contains(second)) return false;

            fightStarts(first.player());
            fightStarts(second.player());
            return true;
        }
    }

    /**
     * @return false if the opponent stopped searching or one of the players was matched with someone else
     */
    private static boolean claimAccepted(FightSearch search, Player player) {
        synchronized (fightSearches) {
            if (!fightSearches.contains(search) || isFightStarting(player)) return false;

            fightStarts(search.player());
            fightStarts(player);
            return true;
        }
    }

    private static void startFight(FightSearch waiting, FightSearch joining, GameModeConfig<String, String> mode) {
        String map = joining.map() != null ? joining.map() : waiting.map();
        if (map == null) map = mode.getRandomMap();

        showTitle(waiting.player(), "FIGHT_QUEUE_FOUND_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", joining.player(), mode.GameName, map));
        showTitle(joining.player(), "FIGHT_QUEUE_FOUND_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", waiting.player(), mode.GameName, map));
        ChallengeCommand.startDuel(waiting.player(), joining.player(), mode, map);
    }

    private static void announce(FightSearch search, GameModeConfig<String, String> mode, List<FightSearch> otherMaps) {
        long now = System.currentTimeMillis();
        if (now - lastAnnounced.getOrDefault(search, 0L) < ANNOUNCE_COOLDOWN) return;
        lastAnnounced.put(search, now);

        Set<Player> informed = new HashSet<>();
        informed.add(search.player());
        for (FightSearch opponent : otherMaps) {
            Player player = opponent.player();
            informed.add(player);
            Chatter.of(player).system("FIGHT_QUEUE_ASK_MAP", new Message("FIGHT_BROADCAST_HOVER", search.player()), acceptEvent(search, mode), search.player(), mode.GameName, search.map());
            showTitle(player, "FIGHT_QUEUE_ASK_MAP_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", search.player(), mode.GameName, search.map()));
        }

        Chatter.allPlayers().filter(player -> !informed.contains(player)).forEach(player -> sendTo(Chatter.of(player), search));
    }

    private static void showTitle(Player player, String title, Message subtitle) {
        Chatter chatter = Chatter.of(player);
        player.showTitle(Title.title(chatter.parse(title), chatter.parse(subtitle)));
    }

    public static void sendList(PlayerChatter sender, boolean historic) {
        boolean first = true;
        for (FightSearch search : fightSearches) {
            GameModeConfig<String, String> mode = getMode(search);
            if (mode == null || mode.Server.Historic != historic) continue;

            if (first) sender.system("FIGHT_QUEUE_LIST_HEAD");
            first = false;

            Player player = search.player();
            boolean own = player.equals(sender.getPlayer());
            Message hover = own ? new Message("FIGHT_QUEUE_LEAVE_HOVER") : new Message("FIGHT_BROADCAST_HOVER", player);
            sender.prefixless("FIGHT_QUEUE_LIST_ENTRY", hover, own ? leaveEvent(mode) : acceptEvent(search, mode), mode.GameName, player, mapMessage(search));
        }
    }

    public static void sendSearches(Chatter chatter) {
        fightSearches.forEach(search -> sendTo(chatter, search));
    }

    private static void sendTo(Chatter chatter, FightSearch search) {
        GameModeConfig<String, String> mode = getMode(search);
        if (mode == null) return;

        chatter.system(mode.Server.Historic ? "HISTORIC_BROADCAST" : "FIGHT_BROADCAST", new Message("FIGHT_BROADCAST_HOVER", search.player()), acceptEvent(search, mode), mode.GameName, search.player(), mapMessage(search));
    }

    private static ClickEvent acceptEvent(FightSearch search, GameModeConfig<String, String> mode) {
        return ClickEvent.runCommand(command(mode) + "accept " + search.player().getUsername() + " " + mode.getChatName() + mapArgument(search.map()));
    }

    private static ClickEvent leaveEvent(GameModeConfig<String, String> mode) {
        return ClickEvent.runCommand(command(mode) + "leave " + mode.getChatName());
    }

    private static String command(GameModeConfig<String, String> mode) {
        return mode.Server.Historic ? "/historic " : "/fight ";
    }

    private static String mapArgument(String map) {
        return map == null ? "" : " " + map;
    }

    private static Object mapMessage(FightSearch search) {
        return search.map() == null ? "" : new Message("CHALLENGE_CHALLENGED_MAP", search.map());
    }

    /**
     * Ends all searches of a player whose fight is about to start.
     */
    public static void fightStarts(Player player) {
        lastFightStart.put(player, System.currentTimeMillis());
        fightSearches.removeIf(search -> search.player().equals(player));
    }

    public static void joinedArena(Player player) {
        if (fightSearches.removeIf(search -> search.player().equals(player))) {
            Chatter.of(player).system("FIGHT_QUEUE_LEFT_ARENA");
        }
    }

    public static void remove(Player player) {
        fightSearches.removeIf(search -> search.player().equals(player));
        lastAnnounced.keySet().removeIf(search -> search.player().equals(player));
        lastFightStart.remove(player);
    }

    /**
     * @return null if the gamemode does not exist anymore
     */
    private static GameModeConfig<String, String> getMode(FightSearch search) {
        return ArenaMode.getByInternal(search.mode());
    }

    private static String getInternalName(GameModeConfig<String, String> mode) {
        return mode.configFile.getName().replace(".yml", "");
    }

    /**
     * @return if the player was matched, but is not in the arena yet
     */
    private static boolean isFightStarting(Player player) {
        return System.currentTimeMillis() - lastFightStart.getOrDefault(player, 0L) < FIGHT_START_TIME;
    }

    private static boolean inArena(Player player) {
        return Subserver.isArena(Subserver.getSubserver(player));
    }

    private static boolean isPunished(Player player) {
        return SteamwarUser.get(player.getUniqueId()).isPunished(Punishment.PunishmentType.NoFightServer);
    }
}
