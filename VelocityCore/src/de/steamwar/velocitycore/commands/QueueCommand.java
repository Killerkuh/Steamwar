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

package de.steamwar.velocitycore.commands;

import com.velocitypowered.api.proxy.Player;
import de.steamwar.command.SWCommand;
import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.ChatterGroup;
import de.steamwar.messages.Message;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.persistent.Arenaserver;
import de.steamwar.persistent.Subserver;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.IgnoreSystem;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.title.Title;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Lets players look for an opponent without waiting in an arena.
 * A new searcher challenges everyone already searching for the same gamemode, the first one to accept gets the fight.
 */
@Linked
@EventMode(false)
public class QueueCommand extends SWCommand {

    private static final long REJOIN_COOLDOWN = TimeUnit.SECONDS.toMillis(30);

    private static final CopyOnWriteArrayList<Search> searches = new CopyOnWriteArrayList<>();
    private static final Map<Search, Long> lastJoined = new ConcurrentHashMap<>();

    public QueueCommand() {
        super("queue");
    }

    @Register(description = "QUEUE_LIST_USAGE")
    public void list(PlayerChatter sender) {
        List<Search> available = availableSearches();
        sender.system(available.isEmpty() ? "QUEUE_LIST_EMPTY" : "QUEUE_LIST_HEAD");
        for (Search search : available) {
            String playerName = search.player().getUsername();
            if (search.player().equals(sender.getPlayer())) {
                sender.prefixless("QUEUE_LIST_ENTRY", new Message("QUEUE_LEAVE_HOVER"), ClickEvent.runCommand("/queue " + search.chatName()), search.gameName(), playerName);
            } else {
                sender.prefixless("QUEUE_LIST_ENTRY", new Message("FIGHT_BROADCAST_HOVER", playerName), search.challengeEvent(), search.gameName(), playerName);
            }
        }

        sender.system("QUEUE_LIST_MODES");
        FightCommand.getModes(sender, "/queue ", false);
    }

    @Register(description = "QUEUE_USAGE")
    public void toggle(@Validator("arenaPlayer") PlayerChatter sender, @Mapper("nonHistoricArenaMode") GameModeConfig<String, String> mode) {
        Player player = sender.getPlayer();
        Search search = new Search(player, mode.getChatName(), mode.GameName);
        if (searches.remove(search)) {
            // Otherwise accepting an earlier challenge would still start a fight
            ChallengeCommand.remove(player);
            sender.system("QUEUE_LEFT", mode.GameName);
            return;
        }

        if (inArena(player)) {
            sender.system("FIGHT_IN_ARENA");
            return;
        }

        // Every join notifies other players
        long now = System.currentTimeMillis();
        if (now - lastJoined.getOrDefault(search, 0L) < REJOIN_COOLDOWN) {
            sender.system("QUEUE_COOLDOWN");
            return;
        }
        lastJoined.put(search, now);

        searches.addIfAbsent(search);
        sender.system("QUEUE_JOINED", new Message("QUEUE_LEAVE_HOVER"), ClickEvent.runCommand("/queue " + mode.getChatName()), mode.GameName);

        suggestArena(sender, mode);
        if (challengeSearching(sender, search, mode)) return;

        search.sendTo(new ChatterGroup(Chatter.allPlayers().filter(other -> !other.equals(player)).map(Chatter::of)));
    }

    private static void suggestArena(PlayerChatter sender, GameModeConfig<String, String> mode) {
        Arenaserver arena = FightCommand.findMergable(mode);
        if (arena == null) return;

        arena.getRegisteredServer().getPlayersConnected().stream().findFirst().ifPresent(opponent ->
                sender.system("FIGHT_BROADCAST", new Message("FIGHT_BROADCAST_HOVER", opponent.getUsername()), ClickEvent.runCommand("/arena " + arena.getServer().getName()), mode.GameName, opponent.getUsername())
        );
    }

    /**
     * @return if a fight starts, because one of the searching players had already challenged the sender
     */
    private static boolean challengeSearching(PlayerChatter sender, Search search, GameModeConfig<String, String> mode) {
        Player player = sender.getPlayer();
        for (Search other : availableSearches()) {
            Player opponent = other.player();
            if (opponent.equals(player) || !other.chatName().equals(search.chatName())) continue;
            if (IgnoreSystem.isIgnored(opponent.getUniqueId(), player.getUniqueId()) || IgnoreSystem.isIgnored(player.getUniqueId(), opponent.getUniqueId())) continue;

            if (ChallengeCommand.challengeOrAccept(sender, opponent, mode, mode.getRandomMap())) return true;

            Chatter chatter = Chatter.of(opponent);
            opponent.showTitle(Title.title(chatter.parse("QUEUE_FOUND_TITLE"), chatter.parse("QUEUE_FOUND_SUBTITLE", player, mode.GameName)));
        }
        return false;
    }

    private static List<Search> availableSearches() {
        return searches.stream().filter(search -> !inArena(search.player())).toList();
    }

    private static boolean inArena(Player player) {
        return Subserver.isArena(Subserver.getSubserver(player));
    }

    public static void sendSearches(Chatter chatter) {
        availableSearches().forEach(search -> search.sendTo(chatter));
    }

    public static void stopSearching(Player player) {
        if (searches.removeIf(search -> search.player().equals(player))) {
            ChallengeCommand.remove(player);
            Chatter.of(player).system("QUEUE_LEFT_ARENA");
        }
    }

    public static void remove(Player player) {
        searches.removeIf(search -> search.player().equals(player));
        lastJoined.keySet().removeIf(search -> search.player().equals(player));
    }

    private record Search(Player player, String chatName, String gameName) {

        private ClickEvent challengeEvent() {
            return ClickEvent.runCommand("/challenge " + player.getUsername() + " " + chatName);
        }

        private void sendTo(Chatter chatter) {
            chatter.system("QUEUE_BROADCAST", new Message("FIGHT_BROADCAST_HOVER", player.getUsername()), challengeEvent(), player.getUsername(), gameName);
        }
    }
}
