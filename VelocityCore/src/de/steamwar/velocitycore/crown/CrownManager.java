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

package de.steamwar.velocitycore.crown;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedTimer;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.network.packets.common.FightInfoPacket;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.internal.Statement;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.chat.ChatManager;
import de.steamwar.velocitycore.listeners.BasicListener;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.title.Title;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps track of the crown of every game mode. The crowns are derived from the saved fights only, so their history
 * reaches back to the first fight ever saved and survives restarts.
 */
@Linked
@EventMode(false)
public class CrownManager extends BasicListener {

    private static final Statement NEW_FIGHTS = new Statement("SELECT FightID, GameMode, StartTime, BlueLeader, RedLeader, Win FROM Fight WHERE FightID > ? ORDER BY FightID");

    // Fights are saved when they end, a fight started before the deadline must still be able to save the crown
    private static final Duration FIGHT_GRACE = Duration.ofHours(2);
    private static final Duration DEADLINE_WARNING = Duration.ofDays(7);
    private static final Set<String> INGAME_STATES = Set.of("PRE_RUNNING", "RUNNING");

    private static final Map<String, CrownLine> lines = new ConcurrentHashMap<>();
    private static volatile Map<Integer, List<String>> holders = Map.of();

    private final AtomicBoolean updating = new AtomicBoolean();
    private int lastFight = 0;
    private boolean loaded = false;

    /**
     * @return the names of the game modes the user holds the crown of
     */
    public static List<String> crownsOf(int userId) {
        return holders.getOrDefault(userId, List.of());
    }

    /**
     * @return the crown shown behind the name in the tablist, empty for players without a crown
     */
    public static String tablistSuffix(int userId) {
        return holders.containsKey(userId) ? " §6♛" : "";
    }

    /**
     * @return the crown of the game mode, null if there was no fight in it yet
     */
    public static CrownLine getLine(GameModeConfig<String, String> mode) {
        return lines.get(mode.Schematic.Type.toDB());
    }

    /**
     * @return all currently playable game modes with a crown, sorted by name
     */
    public static List<GameModeConfig<String, String>> getModes() {
        Map<String, GameModeConfig<String, String>> modes = new HashMap<>();
        for (GameModeConfig<String, String> mode : ArenaMode.getAllModes()) {
            if (!mode.isActive() || mode.Server.Historic || !mode.Schematic.loaded || mode.Schematic.Type == SchematicType.Normal) continue;
            if (getLine(mode) == null) continue;

            modes.putIfAbsent(mode.Schematic.Type.toDB(), mode);
        }
        return modes.values().stream().sorted(Comparator.comparing(mode -> mode.GameName)).toList();
    }

    private static GameModeConfig<String, String> getMode(String schemType) {
        return getModes().stream().filter(mode -> mode.Schematic.Type.toDB().equals(schemType)).findFirst().orElse(null);
    }

    public static Message duration(Duration duration) {
        if (duration.toDays() > 0) return new Message("CROWN_DAYS", duration.toDays());
        if (duration.toHours() > 0) return new Message("CROWN_HOURS", duration.toHours());
        return new Message("CROWN_MINUTES", duration.toMinutes());
    }

    @LinkedTimer(delay = 0, period = 5, unit = LinkedTimer.Unit.SECONDS)
    private void update() {
        if (!updating.compareAndSet(false, true)) return;

        try {
            for (SavedFight saved : loadNewFights()) {
                lastFight = saved.fight().id();
                // The public user leads teams without a player, for example those of the AI
                if (saved.fight().blueLeader() <= 0 || saved.fight().redLeader() <= 0) continue;

                CrownLine.Change change = lines.computeIfAbsent(saved.schemType(), type -> new CrownLine()).apply(saved.fight());
                if (loaded && change != null) {
                    announce(getMode(saved.schemType()), change);
                }
            }

            expire();
            publishHolders();
            loaded = true;
        } finally {
            updating.set(false);
        }
    }

    private List<SavedFight> loadNewFights() {
        return NEW_FIGHTS.select(rs -> {
            List<SavedFight> fights = new ArrayList<>();
            while (rs.next()) {
                int blueLeader = rs.getInt("BlueLeader");
                int redLeader = rs.getInt("RedLeader");
                int winner = switch (rs.getInt("Win")) {
                    case 1 -> blueLeader;
                    case 2 -> redLeader;
                    default -> 0;
                };
                fights.add(new SavedFight(rs.getString("GameMode").toLowerCase(), new CrownFight(rs.getInt("FightID"), rs.getTimestamp("StartTime").toInstant(), blueLeader, redLeader, winner)));
            }
            return fights;
        }, lastFight);
    }

    private void expire() {
        Instant now = Instant.now().minus(FIGHT_GRACE);
        lines.forEach((schemType, line) -> {
            Reign expired = line.expire(now);
            if (expired == null || !loaded) return;

            GameModeConfig<String, String> mode = getMode(schemType);
            if (mode == null) return;

            String holder = SteamwarUser.byId(expired.holder()).getUserName();
            Chatter.broadcast().system("CROWN_EXPIRED", new Message("CROWN_HOVER_FIGHT"), ClickEvent.suggestCommand("/fight " + mode.getChatName()), holder, mode.GameName);
        });
    }

    private void publishHolders() {
        Map<Integer, List<String>> current = new HashMap<>();
        for (GameModeConfig<String, String> mode : getModes()) {
            Reign reign = getLine(mode).current();
            if (reign != null) {
                current.computeIfAbsent(reign.holder(), id -> new ArrayList<>()).add(mode.GameName);
            }
        }
        holders = current;
    }

    private void announce(GameModeConfig<String, String> mode, CrownLine.Change change) {
        if (mode == null) return;

        Reign reign = change.reign();
        SteamwarUser holder = SteamwarUser.byId(reign.holder());
        ClickEvent showCrown = ClickEvent.runCommand("/crown " + mode.getChatName());

        switch (change.type()) {
            case DEFENDED -> Chatter.broadcast().system("CROWN_DEFENDED", new Message("CROWN_HOVER_INFO"), showCrown, holder.getUserName(), mode.GameName, reign.defences());
            case CLAIMED -> {
                Chatter.broadcast().system("CROWN_CLAIMED", new Message("CROWN_HOVER_INFO"), showCrown, holder.getUserName(), mode.GameName);
                showTitle(holder, mode);
            }
            case TAKEN -> {
                Reign previous = change.previous();
                SteamwarUser dethroned = SteamwarUser.byId(previous.holder());
                Duration length = previous.duration(Instant.now());

                // One message per player, as parsing replaces the nested message with its translation
                Chatter.allStream().forEach(chatter -> chatter.system("CROWN_TAKEN", new Message("CROWN_HOVER_INFO"), showCrown,
                        holder.getUserName(), dethroned.getUserName(), mode.GameName, duration(length), new Message("CROWN_DEFENCES", previous.defences())));
                showTitle(holder, mode);
                Chatter.of(dethroned).system("CROWN_LOST", new Message("CROWN_HOVER_REMATCH"), ClickEvent.suggestCommand("/challenge " + holder.getUserName() + " " + mode.getChatName()), mode.GameName, holder.getUserName());
            }
        }
    }

    /**
     * Shows the new holder to everyone who saw the fight.
     */
    private void showTitle(SteamwarUser holder, GameModeConfig<String, String> mode) {
        Player player = VelocityCore.getProxy().getPlayer(holder.getUUID()).orElse(null);
        if (player == null) return;

        RegisteredServer server = player.getCurrentServer().map(ServerConnection::getServer).orElse(null);
        Collection<Player> viewers = server != null && ChatManager.isArena(server) ? server.getPlayersConnected() : List.of(player);
        for (Player viewer : viewers) {
            Chatter chatter = Chatter.of(viewer);
            viewer.showTitle(Title.title(chatter.parse("CROWN_TITLE", holder.getUserName()), chatter.parse("CROWN_SUBTITLE", mode.GameName)));
        }
    }

    /**
     * Announces fights for a crown to the whole network as soon as they start.
     */
    public static void updateFightInfo(RegisteredServer server, FightInfoPacket previous, FightInfoPacket packet) {
        if (previous == null || INGAME_STATES.contains(previous.getFightState()) || !INGAME_STATES.contains(packet.getFightState())) return;

        int blue = packet.getBlueLeader();
        int red = packet.getRedLeader();
        if (blue <= 0 || red <= 0) return;

        GameModeConfig<String, String> mode = getMode(packet.getGameMode());
        if (mode == null) return;

        Instant now = Instant.now();
        CrownLine line = getLine(mode);
        Reign reign = line.current();
        ClickEvent watch = ClickEvent.runCommand("/arena " + server.getServerInfo().getName());

        if (reign == null || now.isAfter(reign.deadline())) {
            Chatter.broadcast().system("CROWN_FIGHT_VACANT", new Message("CROWN_HOVER_WATCH"), watch, mode.GameName, SteamwarUser.byId(blue).getUserName(), SteamwarUser.byId(red).getUserName());
            return;
        }

        int holder = reign.holder();
        if (holder != blue && holder != red) return;

        int challenger = holder == blue ? red : blue;
        if (line.hasDefendedAgainst(challenger, now)) return;

        Chatter.broadcast().system("CROWN_FIGHT", new Message("CROWN_HOVER_WATCH"), watch, mode.GameName, SteamwarUser.byId(holder).getUserName(), SteamwarUser.byId(challenger).getUserName());
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        int userId = SteamwarUser.get(event.getPlayer().getUniqueId()).getId();
        if (crownsOf(userId).isEmpty()) return;

        Instant now = Instant.now();
        for (GameModeConfig<String, String> mode : getModes()) {
            Reign reign = getLine(mode).current();
            if (reign == null || reign.holder() != userId) continue;

            Duration left = Duration.between(now, reign.deadline());
            if (left.isNegative() || left.compareTo(DEADLINE_WARNING) > 0) continue;

            Chatter.of(event.getPlayer()).system("CROWN_DEADLINE", new Message("CROWN_HOVER_FIGHT"), ClickEvent.suggestCommand("/fight " + mode.getChatName()), mode.GameName, duration(left));
        }
    }

    private record SavedFight(String schemType, CrownFight fight) {
    }
}
