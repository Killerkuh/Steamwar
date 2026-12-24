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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.*;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

/**
 * Everything a player did on the server in one calendar year.
 */
public record YearReview(int year, List<PlayedSession> sessions, List<PlayedFight> fights, List<Encounter> encounters, SchematicChecks schematicChecks) {

    private static final Statement SESSIONS = new Statement("SELECT StartTime, UNIX_TIMESTAMP(EndTime) - UNIX_TIMESTAMP(StartTime) AS Seconds FROM Session WHERE UserID = ? AND YEAR(StartTime) = ?");
    private static final Statement FIGHTS = new Statement("SELECT f.GameMode AS GameMode, f.Win AS Win, p.Team AS Team, p.Kills AS Kills, p.IsOut AS IsOut, (f.BlueLeader = p.UserID OR f.RedLeader = p.UserID) AS IsLeader, EXISTS (SELECT 1 FROM EventFight e WHERE e.Fight = f.FightID) AS IsEvent FROM FightPlayer p INNER JOIN Fight f ON p.FightID = f.FightID WHERE p.UserID = ? AND YEAR(f.StartTime) = ? ORDER BY f.StartTime ASC");
    private static final Statement ENCOUNTERS = new Statement("SELECT o.UserID AS Other, SUM(o.Team = p.Team) AS Together, SUM(o.Team <> p.Team) AS Against, SUM(o.Team <> p.Team AND f.Win = p.Team) AS Won, SUM(o.Team <> p.Team AND f.Win = o.Team) AS Lost FROM FightPlayer p INNER JOIN Fight f ON p.FightID = f.FightID INNER JOIN FightPlayer o ON o.FightID = p.FightID AND o.UserID <> p.UserID WHERE p.UserID = ? AND YEAR(f.StartTime) = ? GROUP BY o.UserID");
    private static final Statement SCHEMATIC_CHECKS = new Statement("SELECT COUNT(*) AS Checked, SUM(DeclineReason = 'freigegeben') AS Accepted FROM CheckedSchematic WHERE NodeOwner = ? AND YEAR(EndTime) = ? AND DeclineReason <> 'Prüfvorgang abgebrochen'");

    public static YearReview load(SteamwarUser user, int year) {
        return new YearReview(
                year,
                list(SESSIONS, user, year, rs -> new PlayedSession(rs.getTimestamp("StartTime").toLocalDateTime(), rs.getLong("Seconds"))),
                list(FIGHTS, user, year, rs -> new PlayedFight(rs.getString("GameMode"), Result.of(rs.getInt("Win"), rs.getInt("Team")), rs.getInt("Kills"), !rs.getBoolean("IsOut"), rs.getBoolean("IsLeader"), rs.getBoolean("IsEvent"))),
                list(ENCOUNTERS, user, year, rs -> new Encounter(rs.getInt("Other"), rs.getInt("Together"), rs.getInt("Against"), rs.getInt("Won"), rs.getInt("Lost"))),
                list(SCHEMATIC_CHECKS, user, year, rs -> new SchematicChecks(rs.getInt("Checked"), rs.getInt("Accepted"))).getFirst()
        );
    }

    private static <T> List<T> list(Statement statement, SteamwarUser user, int year, RowMapper<T> mapper) {
        return statement.select(rs -> {
            List<T> rows = new ArrayList<>();
            while (rs.next()) {
                rows.add(mapper.map(rs));
            }
            return rows;
        }, user, year);
    }

    public boolean isEmpty() {
        return sessions.isEmpty() && fights.isEmpty() && schematicChecks.checked() == 0;
    }

    public double hoursPlayed() {
        return sessions.stream().mapToLong(PlayedSession::seconds).sum() / 3600d;
    }

    /**
     * The month with the most playtime.
     */
    public Optional<Month> favouriteMonth() {
        return ranking(sessions, session -> session.start().getMonth(), PlayedSession::seconds).stream().findFirst().map(Map.Entry::getKey);
    }

    /**
     * The hour of the day (0-23) in which the player joined most often.
     */
    public Optional<Integer> favouriteJoinHour() {
        return ranking(sessions, session -> session.start().getHour(), session -> 1).stream().findFirst().map(Map.Entry::getKey);
    }

    /**
     * How often the player joined between 0:00 and 5:00.
     */
    public long nightJoins() {
        return sessions.stream().filter(session -> session.start().getHour() < 5).count();
    }

    public long count(Result result) {
        return fights.stream().filter(fight -> fight.result() == result).count();
    }

    public long eventFights() {
        return fights.stream().filter(PlayedFight::event).count();
    }

    public long fightsLed() {
        return fights.stream().filter(PlayedFight::leader).count();
    }

    public long fightsSurvived() {
        return fights.stream().filter(PlayedFight::survived).count();
    }

    public int kills() {
        return fights.stream().mapToInt(PlayedFight::kills).sum();
    }

    public int mostKillsInOneFight() {
        return fights.stream().mapToInt(PlayedFight::kills).max().orElse(0);
    }

    public int longestWinStreak() {
        int longest = 0;
        int current = 0;
        for (PlayedFight fight : fights) {
            current = fight.result() == Result.WIN ? current + 1 : 0;
            longest = Math.max(longest, current);
        }
        return longest;
    }

    /**
     * The played game modes with their number of fights, most played first.
     */
    public List<Map.Entry<String, Long>> gameModes() {
        return ranking(fights, PlayedFight::gameMode, fight -> 1);
    }

    public List<Encounter> topTeammates(int limit) {
        return encounters.stream()
                .filter(encounter -> encounter.together() > 0)
                .sorted(Comparator.comparingInt(Encounter::together).reversed())
                .limit(limit)
                .toList();
    }

    public List<Encounter> topRivals(int limit) {
        return encounters.stream()
                .filter(encounter -> encounter.against() > 0)
                .sorted(Comparator.comparingInt(Encounter::against).reversed())
                .limit(limit)
                .toList();
    }

    public Title title() {
        if (longestWinStreak() >= 10) return Title.UNSTOPPABLE;
        if (schematicChecks.accepted() >= 5) return Title.ENGINEER;
        if (fights.size() >= 100) return Title.GLADIATOR;
        if (fights.size() >= 10 && fightsLed() * 2 >= fights.size()) return Title.COMMANDER;
        if (sessions.size() >= 10 && nightJoins() * 2 > sessions.size()) return Title.NIGHT_OWL;
        if (hoursPlayed() >= 50) return Title.REGULAR;
        return Title.RECRUIT;
    }

    private static <T, K extends Comparable<K>> List<Map.Entry<K, Long>> ranking(List<T> elements, Function<T, K> key, ToLongFunction<T> weight) {
        return elements.stream()
                .collect(Collectors.groupingBy(key, TreeMap::new, Collectors.summingLong(weight)))
                .entrySet().stream()
                .sorted(Map.Entry.<K, Long>comparingByValue().reversed())
                .toList();
    }

    public record PlayedSession(LocalDateTime start, long seconds) {
    }

    public record PlayedFight(String gameMode, Result result, int kills, boolean survived, boolean leader, boolean event) {
    }

    /**
     * How often another player was met in fights. Won and lost only count the fights against them.
     */
    public record Encounter(int userId, int together, int against, int won, int lost) {
    }

    public record SchematicChecks(int checked, int accepted) {
    }

    public enum Result {
        WIN,
        LOSS,
        DRAW;

        private static Result of(int winningTeam, int team) {
            if (winningTeam == 0) return DRAW;
            return winningTeam == team ? WIN : LOSS;
        }
    }

    public enum Title {
        UNSTOPPABLE,
        ENGINEER,
        GLADIATOR,
        COMMANDER,
        NIGHT_OWL,
        REGULAR,
        RECRUIT
    }

    private interface RowMapper<T> {

        T map(ResultSet rs) throws SQLException;
    }
}
