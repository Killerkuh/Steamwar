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

package de.steamwar.velocitycore.util;

import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.internal.Statement;

import java.sql.Timestamp;
import java.util.*;
import java.util.regex.Pattern;

/**
 * What the audit log knows about a player's calendar year. Messages sent with /msg and /tc only count as commands, their text is never read.
 */
public record YearReviewActivity(Chat chat, List<CommandUse> commands, int guiClicks, BuildTime buildTime, List<Visits> visited, List<Visits> visitors) {

    private static final Statement CHAT = new Statement("SELECT ActionText FROM AuditLog WHERE Actor = ? AND ActionType = 'CHAT' AND YEAR(Time) = ?");
    private static final Statement COMMANDS = new Statement("SELECT LOWER(SUBSTRING_INDEX(ActionText, ' ', 1)) AS Command, COUNT(*) AS Uses FROM AuditLog WHERE Actor = ? AND ActionType IN ('COMMAND', 'SENSITIVE_COMMAND') AND YEAR(Time) = ? GROUP BY Command ORDER BY Uses DESC");
    private static final Statement GUI_CLICKS = new Statement("SELECT COUNT(*) AS Clicks FROM AuditLog WHERE Actor = ? AND ActionType = 'GUI_CLICK' AND YEAR(Time) = ?");
    // Only build servers have an owner
    private static final Statement BUILD_SERVERS = new Statement("SELECT Time, ServerName, ServerOwner, ActionType FROM AuditLog WHERE Actor = ? AND ActionType IN ('JOIN', 'LEAVE') AND ServerOwner IS NOT NULL AND YEAR(Time) = ? ORDER BY Time ASC, AuditLogId ASC");
    private static final Statement VISITORS = new Statement("SELECT Actor, COUNT(*) AS Visits FROM AuditLog WHERE ServerOwner = ? AND Actor <> ServerOwner AND ActionType = 'JOIN' AND YEAR(Time) = ? GROUP BY Actor ORDER BY Visits DESC");

    static YearReviewActivity load(SteamwarUser user, int year) {
        List<BuildServerEvent> events = YearReview.list(BUILD_SERVERS, user, year, rs -> new BuildServerEvent(rs.getTimestamp("Time"), rs.getString("ServerName"), rs.getInt("ServerOwner"), rs.getString("ActionType").equals("JOIN")));
        return new YearReviewActivity(
                Chat.of(YearReview.list(CHAT, user, year, rs -> rs.getString("ActionText"))),
                YearReview.list(COMMANDS, user, year, rs -> new CommandUse(rs.getString("Command"), rs.getInt("Uses"))),
                YearReview.list(GUI_CLICKS, user, year, rs -> rs.getInt("Clicks")).getFirst(),
                BuildTime.of(events, user.getId()),
                YearReview.ranking(events.stream().filter(event -> event.join() && event.owner() != user.getId()).toList(), BuildServerEvent::owner, event -> 1).stream().map(entry -> new Visits(entry.getKey(), entry.getValue().intValue())).toList(),
                YearReview.list(VISITORS, user, year, rs -> new Visits(rs.getInt("Actor"), rs.getInt("Visits")))
        );
    }

    public int undos() {
        return uses("//undo", "/undo");
    }

    public int redos() {
        return uses("//redo", "/redo");
    }

    private int uses(String... names) {
        return commands.stream().filter(command -> List.of(names).contains(command.command())).mapToInt(CommandUse::uses).sum();
    }

    public record CommandUse(String command, int uses) {
    }

    public record Visits(int userId, int visits) {
    }

    /**
     * @param ggs          messages containing the word gg
     * @param favouriteWord the most used word with at least {@link #MIN_WORD_LENGTH} letters, shorter ones are mostly filler words
     */
    public record Chat(int messages, int ggs, Optional<String> favouriteWord) {

        private static final int MIN_WORD_LENGTH = 4;
        private static final Pattern IGNORED = Pattern.compile("\\S+://\\S+|[&§][0-9a-fk-orA-FK-OR]");
        private static final Pattern WORD_SEPARATOR = Pattern.compile("[^\\p{L}]+");

        static Chat of(List<String> messages) {
            int ggs = 0;
            Map<String, Integer> words = new TreeMap<>();
            for (String message : messages) {
                List<String> messageWords = List.of(WORD_SEPARATOR.split(IGNORED.matcher(message).replaceAll(" ").toLowerCase(Locale.ROOT)));
                if (messageWords.contains("gg")) ggs++;
                messageWords.stream().filter(word -> word.length() >= MIN_WORD_LENGTH).forEach(word -> words.merge(word, 1, Integer::sum));
            }
            return new Chat(messages.size(), ggs, words.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey));
        }
    }

    /**
     * The seconds spent on the own build server and on those of others.
     */
    public record BuildTime(long own, long others) {

        static BuildTime of(List<BuildServerEvent> events, int userId) {
            long own = 0;
            long others = 0;
            // By server, because the next server can be joined before the last one is left
            Map<String, Timestamp> joined = new HashMap<>();
            for (BuildServerEvent event : events) {
                if (event.join()) {
                    joined.put(event.server(), event.time());
                    continue;
                }

                Timestamp join = joined.remove(event.server());
                if (join == null) continue;

                long seconds = (event.time().getTime() - join.getTime()) / 1000;
                if (event.owner() == userId) {
                    own += seconds;
                } else {
                    others += seconds;
                }
            }
            return new BuildTime(own, others);
        }
    }

    record BuildServerEvent(Timestamp time, String server, int owner, boolean join) {
    }
}
