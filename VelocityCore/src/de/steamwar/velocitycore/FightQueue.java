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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static de.steamwar.persistent.Storage.fightSearches;

/**
 * Players looking for an opponent with /fight or /historic. They can keep playing until they are matched.
 * Two players match if they chose the same map or at least one of them chose none.
 * If their maps differ, the player already waiting is asked whether the other map is okay.
 * A fight only starts after everyone who did not just run a command or click a message has confirmed it, as they could be AFK.
 * The searches themselves are kept in {@link de.steamwar.persistent.Storage} to survive a softreload.
 */
@UtilityClass
public class FightQueue {

    private static final long ANNOUNCE_COOLDOWN = TimeUnit.SECONDS.toMillis(30);
    private static final long FIGHT_START_TIME = TimeUnit.SECONDS.toMillis(10);

    private static final int CONFIRM_SECONDS = 30;

    private static final List<PendingFight> pendingFights = new CopyOnWriteArrayList<>(); // Compound changes synchronize on fightSearches
    private static final Map<FightSearch, Announcement> lastAnnounced = new ConcurrentHashMap<>(); // The keys have no map
    private static final Set<FightSearch> delayedAnnouncements = ConcurrentHashMap.newKeySet(); // Without map too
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
        boolean searching = addOrRemove(search);
        cancelPending(player, search.mode());
        if (searching) {
            searchOpponent(search, mode, false);
        } else {
            sender.system("FIGHT_QUEUE_LEFT", mode.GameName);
        }
    }

    /**
     * @param mustConfirm if the searching player has to confirm a match too, because the search was not started just now
     */
    private static void searchOpponent(FightSearch search, GameModeConfig<String, String> mode, boolean mustConfirm) {
        List<FightSearch> opponents = findOpponents(search);
        if (match(search, mode, opponents, mustConfirm)) return;
        // Someone else was matched with this player in the meantime
        PendingFight pending = getPending(search.player());
        if (!fightSearches.contains(search) || pending != null && pending.waiting().mode().equals(search.mode())) return;

        Chatter chatter = Chatter.of(search.player());
        chatter.system("FIGHT_QUEUE_JOINED", new Message("FIGHT_QUEUE_LEAVE_HOVER"), leaveEvent(mode), mode.GameName, mapMessage(search.map()));
        List<FightSearch> otherMaps = opponents.stream().filter(opponent -> !opponent.mapMatches(search)).toList();
        otherMaps.forEach(opponent -> sendTo(chatter, opponent));
        announce(search, mode, otherMaps);
    }

    /**
     * Accepts the fight against a searching player or confirms a match, used by the clickable messages.
     * These can be outdated, so this never puts the accepting player into the queue.
     */
    public static void accept(PlayerChatter sender, String opponent, GameModeConfig<String, String> mode, String map) {
        Player player = sender.getPlayer();
        if (isFightStarting(player) || inArena(player)) {
            sender.system("FIGHT_IN_ARENA");
            return;
        }

        PendingFight pending = getPending(player);
        if (pending != null) {
            FightSearch other = pending.opponentOf(player);
            boolean sameFight = other.player().getUsername().equalsIgnoreCase(opponent) && other.mode().equals(getInternalName(mode)) && Objects.equals(other.map(), map);
            if (sameFight && pending.unconfirmed().contains(player)) {
                confirm(pending, player, mode);
            } else {
                sender.system("FIGHT_QUEUE_PENDING", other.player());
            }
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

        if (search == null || !propose(search, accepted, mode, false)) {
            sender.system("FIGHT_QUEUE_OUTDATED", new Message("FIGHT_QUEUE_OUTDATED_HOVER"), ClickEvent.runCommand(command(mode) + mode.getChatName() + mapArgument(map)), opponent, mode.GameName);
        }
    }

    public static void leave(PlayerChatter sender, GameModeConfig<String, String> mode) {
        String internalName = getInternalName(mode);
        fightSearches.removeIf(search -> search.player().equals(sender.getPlayer()) && search.mode().equals(internalName));
        cancelPending(sender.getPlayer(), internalName);
        sender.system("FIGHT_QUEUE_LEFT", mode.GameName);
    }

    /**
     * Adapts the searches to the current gamemodes, call it after these were reloaded.
     * If a chosen map is gone any map is okay, which can also match waiting players.
     */
    public static void reload() {
        // Players still searching are matched and asked again below
        pendingFights.clear();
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
            match(search, mode, findOpponents(search), true);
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
                && getPending(other.player()) == null
                && !IgnoreSystem.isIgnored(player, opponent)
                && !IgnoreSystem.isIgnored(opponent, player)
                && !isPunished(other.player());
    }

    /**
     * @return if an opponent was found
     */
    private static boolean match(FightSearch search, GameModeConfig<String, String> mode, List<FightSearch> opponents, boolean mustConfirm) {
        for (FightSearch opponent : opponents) {
            if (opponent.mapMatches(search) && fightSearches.contains(search) && propose(opponent, search, mode, mustConfirm)) return true;
        }
        return false;
    }

    /**
     * Asks the waiting player to confirm the fight, and the joining player too if joiningMustConfirm is set.
     *
     * @return false if the waiting player stopped searching or one of the players was matched with someone else
     */
    private static boolean propose(FightSearch waiting, FightSearch joining, GameModeConfig<String, String> mode, boolean joiningMustConfirm) {
        PendingFight pending = new PendingFight(waiting, joining, ConcurrentHashMap.newKeySet());
        pending.unconfirmed().add(waiting.player());
        if (joiningMustConfirm) pending.unconfirmed().add(joining.player());

        synchronized (fightSearches) {
            if (!fightSearches.contains(waiting) || isFightStarting(joining.player())) return false;
            if (getPending(waiting.player()) != null || getPending(joining.player()) != null) return false;
            pendingFights.add(pending);
        }

        askToConfirm(pending, waiting.player(), mode);
        if (joiningMustConfirm) {
            askToConfirm(pending, joining.player(), mode);
        } else {
            Chatter.of(joining.player()).system("FIGHT_QUEUE_WAITING", waiting.player());
        }
        VelocityCore.schedule(() -> timeout(pending)).delay(CONFIRM_SECONDS, TimeUnit.SECONDS).schedule();
        return true;
    }

    private static void askToConfirm(PendingFight pending, Player player, GameModeConfig<String, String> mode) {
        FightSearch opponent = pending.opponentOf(player);
        Chatter.of(player).system("FIGHT_QUEUE_CONFIRM", new Message("FIGHT_BROADCAST_HOVER", opponent.player()), acceptEvent(opponent, mode), opponent.player(), mode.GameName, mapMessage(pending.map()), CONFIRM_SECONDS);
        showTitle(player, "FIGHT_QUEUE_FOUND_TITLE", new Message("FIGHT_QUEUE_CONFIRM_SUBTITLE"));
    }

    private static void confirm(PendingFight pending, Player player, GameModeConfig<String, String> mode) {
        Player opponent = pending.opponentOf(player).player();
        if (!opponent.isActive()) {
            cancelPending(opponent);
            return;
        }

        boolean allConfirmed;
        synchronized (fightSearches) {
            // Timed out or cancelled at the same moment, the player is informed there
            if (getPending(player) != pending) return;

            pending.unconfirmed().remove(player);
            allConfirmed = pending.unconfirmed().isEmpty();
            if (allConfirmed) {
                pendingFights.remove(pending);
                fightStarts(player, opponent);
            }
        }

        if (allConfirmed) {
            startFight(pending, mode);
        } else {
            Chatter.of(player).system("FIGHT_QUEUE_WAITING", opponent);
        }
    }

    /**
     * Ends the searches of everyone who did not confirm, the others keep searching.
     */
    private static void timeout(PendingFight pending) {
        synchronized (fightSearches) {
            if (!pendingFights.removeIf(other -> other == pending)) return;
            fightSearches.removeIf(search -> pending.unconfirmed().contains(search.player()));
        }

        for (Player player : List.of(pending.waiting().player(), pending.joining().player())) {
            if (pending.unconfirmed().contains(player)) {
                Chatter.of(player).system("FIGHT_QUEUE_TIMEOUT");
            } else {
                matchFailed(player, pending.opponentOf(player).player());
            }
        }
    }

    private static void cancelPending(Player player, String mode) {
        PendingFight pending = getPending(player);
        if (pending != null && pending.waiting().mode().equals(mode)) cancelPending(player);
    }

    /**
     * Call it after the searches of the player are removed, as the opponent looks for someone else right away.
     */
    private static void cancelPending(Player player) {
        PendingFight pending;
        synchronized (fightSearches) {
            pending = getPending(player);
            if (pending == null) return;
            pendingFights.remove(pending);
        }
        matchFailed(pending.opponentOf(player).player(), player);
    }

    private static void matchFailed(Player player, Player opponent) {
        if (isFightStarting(player)) return;

        Chatter.of(player).system("FIGHT_QUEUE_CANCELLED", opponent);
        for (FightSearch search : fightSearches) {
            GameModeConfig<String, String> mode = getMode(search);
            if (mode != null && search.player().equals(player)) searchOpponent(search, mode, true);
        }
    }

    /**
     * @return null if the player has no match that still needs to be confirmed
     */
    private static PendingFight getPending(Player player) {
        for (PendingFight pending : pendingFights) {
            if (pending.waiting().player().equals(player) || pending.joining().player().equals(player)) return pending;
        }
        return null;
    }

    private static void startFight(PendingFight pending, GameModeConfig<String, String> mode) {
        Player blue = pending.waiting().player();
        Player red = pending.joining().player();
        // The map can be gone since the match
        String map = mode.convertToRealMapName(pending.map());
        if (map == null) map = mode.getRandomMap();

        showTitle(blue, "FIGHT_QUEUE_FOUND_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", red, mode.GameName, map));
        showTitle(red, "FIGHT_QUEUE_FOUND_TITLE", new Message("FIGHT_QUEUE_FOUND_SUBTITLE", blue, mode.GameName, map));

        ChallengeCommand.remove(blue);
        ChallengeCommand.remove(red);
        // Setting both leaders would make it a challenge, which others can only join with an invite
        new ServerStarter().arena(mode, map).blueLeader(blue).send(red).callback(
                arena -> Chatter.broadcast().system("FIGHT_QUEUE_STARTED", new Message("JOIN_ARENA_HOVER"), ClickEvent.runCommand("/arena " + arena.getServer().getName()), mode.GameName, blue, red)
        ).start();
    }

    /**
     * Changing the map during the cooldown only announces the last chosen map once the cooldown is over.
     */
    private static void announce(FightSearch search, GameModeConfig<String, String> mode, List<FightSearch> otherMaps) {
        FightSearch anyMap = new FightSearch(search.player(), search.mode(), null);
        long now = System.currentTimeMillis();
        Announcement last = lastAnnounced.get(anyMap);
        if (last != null && now - last.time() < ANNOUNCE_COOLDOWN) {
            if (delayedAnnouncements.add(anyMap)) {
                VelocityCore.schedule(() -> announceDelayed(anyMap)).delay(last.time() + ANNOUNCE_COOLDOWN - now, TimeUnit.MILLISECONDS).schedule();
            }
            return;
        }
        lastAnnounced.put(anyMap, new Announcement(search.map(), now));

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

    private static void announceDelayed(FightSearch anyMap) {
        delayedAnnouncements.remove(anyMap);
        GameModeConfig<String, String> mode = getMode(anyMap);
        Announcement last = lastAnnounced.get(anyMap);
        // A matched player is announced again if the match fails
        if (mode == null || last == null || getPending(anyMap.player()) != null) return;

        fightSearches.stream()
                .filter(search -> search.player().equals(anyMap.player()) && search.mode().equals(anyMap.mode()) && !Objects.equals(search.map(), last.map()))
                .findFirst()
                .ifPresent(search -> announce(search, mode, findOpponents(search).stream().filter(opponent -> !opponent.mapMatches(search)).toList()));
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
            sender.prefixless("FIGHT_QUEUE_LIST_ENTRY", hover, own ? leaveEvent(mode) : acceptEvent(search, mode), mode.GameName, player, mapMessage(search.map()));
        }
    }

    public static void sendSearches(Chatter chatter) {
        fightSearches.forEach(search -> sendTo(chatter, search));
    }

    private static void sendTo(Chatter chatter, FightSearch search) {
        GameModeConfig<String, String> mode = getMode(search);
        if (mode == null) return;

        chatter.system(mode.Server.Historic ? "HISTORIC_BROADCAST" : "FIGHT_BROADCAST", new Message("FIGHT_BROADCAST_HOVER", search.player()), acceptEvent(search, mode), mode.GameName, search.player(), mapMessage(search.map()));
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

    private static Object mapMessage(String map) {
        return map == null ? "" : new Message("CHALLENGE_CHALLENGED_MAP", map);
    }

    /**
     * Ends all searches of the players whose fight is about to start.
     */
    public static void fightStarts(Player blue, Player red) {
        for (Player player : List.of(blue, red)) {
            lastFightStart.put(player, System.currentTimeMillis());
            fightSearches.removeIf(search -> search.player().equals(player));
        }
        cancelPending(blue);
        cancelPending(red);
    }

    public static void joinedArena(Player player) {
        if (fightSearches.removeIf(search -> search.player().equals(player))) {
            Chatter.of(player).system("FIGHT_QUEUE_LEFT_ARENA");
        }
        cancelPending(player);
    }

    public static void remove(Player player) {
        fightSearches.removeIf(search -> search.player().equals(player));
        lastAnnounced.keySet().removeIf(search -> search.player().equals(player));
        lastFightStart.remove(player);
        cancelPending(player);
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

    private record Announcement(String map, long time) {
    }

    /**
     * A match that starts once nobody is left in unconfirmed. Both players can't be matched with others until then.
     *
     * @param joining not in the queue if the player only accepted the search of the waiting player
     */
    private record PendingFight(FightSearch waiting, FightSearch joining, Set<Player> unconfirmed) {

        private FightSearch opponentOf(Player player) {
            return waiting.player().equals(player) ? joining : waiting;
        }

        private String map() {
            return joining.map() != null ? joining.map() : waiting.map();
        }
    }
}
