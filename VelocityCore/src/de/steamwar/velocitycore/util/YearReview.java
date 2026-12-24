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

import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.internal.Statement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Everything a player did on the server in one calendar year.
 */
public record YearReview(int year, List<PlayedSession> sessions, List<PlayedFight> fights, List<Encounter> encounters, SchematicChecks schematicChecks, List<CheckedName> checkedNames, int checksAsChecker, YearReviewActivity activity) {

    private static final Statement SESSIONS = new Statement("SELECT StartTime, UNIX_TIMESTAMP(EndTime) - UNIX_TIMESTAMP(StartTime) AS Seconds FROM Session WHERE UserID = ? AND YEAR(StartTime) = ? ORDER BY StartTime ASC");
    private static final Statement FIGHTS = new Statement("SELECT f.GameMode AS GameMode, f.Win AS Win, f.WinCondition AS WinCondition, f.Duration AS RemainingTime, p.Team AS Team, p.Kit AS Kit, p.Kills AS Kills, p.IsOut AS IsOut, (f.BlueLeader = p.UserID OR f.RedLeader = p.UserID) AS IsLeader, EXISTS (SELECT 1 FROM EventFight e WHERE e.Fight = f.FightID) AS IsEvent FROM FightPlayer p INNER JOIN Fight f ON p.FightID = f.FightID WHERE p.UserID = ? AND YEAR(f.StartTime) = ? ORDER BY f.StartTime ASC");
    private static final Statement ENCOUNTERS = new Statement("SELECT o.UserID AS Other, SUM(o.Team = p.Team) AS Together, SUM(o.Team <> p.Team) AS Against, SUM(o.Team <> p.Team AND f.Win = p.Team) AS Won, SUM(o.Team <> p.Team AND f.Win = o.Team) AS Lost FROM FightPlayer p INNER JOIN Fight f ON p.FightID = f.FightID INNER JOIN FightPlayer o ON o.FightID = p.FightID AND o.UserID <> p.UserID WHERE p.UserID = ? AND YEAR(f.StartTime) = ? GROUP BY o.UserID");
    private static final Statement SCHEMATIC_CHECKS = new Statement("SELECT COUNT(*) AS Checked, SUM(DeclineReason = 'freigegeben') AS Accepted FROM CheckedSchematic WHERE NodeOwner = ? AND YEAR(EndTime) = ? AND DeclineReason <> 'Prüfvorgang abgebrochen'");
    private static final Statement CHECKED_NAMES = new Statement("SELECT NodeName, COUNT(*) AS Checks FROM CheckedSchematic WHERE NodeOwner = ? AND YEAR(EndTime) = ? AND DeclineReason <> 'Prüfvorgang abgebrochen' GROUP BY NodeName ORDER BY Checks DESC LIMIT 1");
    private static final Statement CHECKS_AS_CHECKER = new Statement("SELECT COUNT(*) AS Checks FROM CheckedSchematic WHERE Validator = ? AND YEAR(EndTime) = ? AND DeclineReason <> 'Prüfvorgang abgebrochen'");

    // The win conditions of the FightSystem that start the countdown stored in Fight.Duration
    private static final Set<String> TIMED_WIN_CONDITIONS = Set.of("TIMEOUT", "HEART_RATIO_TIMEOUT", "PERCENT_TIMEOUT", "POINTS");

    public static YearReview load(SteamwarUser user, int year) {
        return new YearReview(
                year,
                list(SESSIONS, user, year, rs -> new PlayedSession(rs.getTimestamp("StartTime").toLocalDateTime(), rs.getLong("Seconds"))),
                list(FIGHTS, user, year, rs -> new PlayedFight(rs.getString("GameMode"), Result.of(rs.getInt("Win"), rs.getInt("Team")), rs.getString("WinCondition"), fightLength(rs.getString("GameMode"), rs.getInt("RemainingTime")), rs.getString("Kit"), rs.getInt("Kills"), !rs.getBoolean("IsOut"), rs.getBoolean("IsLeader"), rs.getBoolean("IsEvent"))),
                list(ENCOUNTERS, user, year, rs -> new Encounter(rs.getInt("Other"), rs.getInt("Together"), rs.getInt("Against"), rs.getInt("Won"), rs.getInt("Lost"))),
                list(SCHEMATIC_CHECKS, user, year, rs -> new SchematicChecks(rs.getInt("Checked"), rs.getInt("Accepted"))).getFirst(),
                list(CHECKED_NAMES, user, year, rs -> new CheckedName(rs.getString("NodeName"), rs.getInt("Checks"))),
                list(CHECKS_AS_CHECKER, user, year, rs -> rs.getInt("Checks")).getFirst(),
                YearReviewActivity.load(user, year)
        );
    }

    /**
     * Fights only store how much time was left, so the length is only known in game modes with a time limit.
     */
    private static OptionalInt fightLength(String gameMode, int remainingTime) {
        GameModeConfig<String, String> config = GameModeConfig.getBySchematicType(SchematicType.fromDB(gameMode));
        if (config == null || config.WinConditions.stream().noneMatch(TIMED_WIN_CONDITIONS::contains)) return OptionalInt.empty();

        int length = config.WinConditionParams.TimeoutTime - remainingTime;
        // The time limit was longer when this fight took place
        if (length < 0) return OptionalInt.empty();
        return OptionalInt.of(length);
    }

    static <T> List<T> list(Statement statement, SteamwarUser user, int year, RowMapper<T> mapper) {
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
     * The percentage of the year the player was online, for the running year only counting the time that has passed.
     */
    public double percentOnline() {
        LocalDateTime start = LocalDate.of(year, 1, 1).atStartOfDay();
        LocalDateTime end = start.plusYears(1);
        LocalDateTime now = LocalDateTime.now();
        return hoursPlayed() * 3600 * 100 / Duration.between(start, now.isBefore(end) ? now : end).getSeconds();
    }

    public long longestSession() {
        return sessions.stream().mapToLong(PlayedSession::seconds).max().orElse(0);
    }

    public long shortestSession() {
        return sessions.stream().mapToLong(PlayedSession::seconds).min().orElse(0);
    }

    public int mostDaysInARow() {
        TreeSet<LocalDate> days = new TreeSet<>();
        for (PlayedSession session : sessions) {
            session.start().toLocalDate().datesUntil(session.end().toLocalDate().plusDays(1)).filter(day -> day.getYear() == year).forEach(days::add);
        }

        int longest = 0;
        int current = 0;
        for (LocalDate day : days) {
            current = days.contains(day.minusDays(1)) ? current + 1 : 1;
            longest = Math.max(longest, current);
        }
        return longest;
    }

    /**
     * The most seconds between two sessions.
     */
    public OptionalLong longestBreak() {
        return IntStream.range(1, sessions.size())
                .mapToLong(i -> Duration.between(sessions.get(i - 1).end(), sessions.get(i).start()).getSeconds())
                .max();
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

    public OptionalInt fastest(Result result) {
        return fightLengths(fight -> fight.result() == result).min();
    }

    /**
     * The seconds spent in fights, as far as their length is known.
     */
    public int timeInFights() {
        return fightLengths(fight -> true).sum();
    }

    private IntStream fightLengths(Predicate<PlayedFight> filter) {
        return fights.stream().filter(filter).map(PlayedFight::length).filter(OptionalInt::isPresent).mapToInt(OptionalInt::getAsInt);
    }

    public Optional<String> favouriteKit() {
        return ranking(fights.stream().filter(fight -> !fight.kit().isBlank()).toList(), PlayedFight::kit, fight -> 1).stream().findFirst().map(Map.Entry::getKey);
    }

    /**
     * The win condition that decided most of the lost fights.
     */
    public Optional<String> mostCommonDefeat() {
        return ranking(fights.stream().filter(fight -> fight.result() == Result.LOSS).toList(), PlayedFight::winCondition, fight -> 1).stream().findFirst().map(Map.Entry::getKey);
    }

    /**
     * The schematic that was checked most often, if it needed more than one attempt.
     */
    public Optional<CheckedName> mostAttempts() {
        return checkedNames.stream().filter(schematic -> schematic.checks() > 1).findFirst();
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

    /**
     * The first title that fits, so the ones many players reach have to stay at the end.
     */
    public Title title() {
        if (longestWinStreak() >= 10) return Title.UNSTOPPABLE;
        if (checksAsChecker >= 50) return Title.INSPECTOR;
        if (schematicChecks.accepted() >= 5) return Title.ENGINEER;
        if (fights.size() >= 100) return Title.GLADIATOR;
        if (mostAttempts().filter(schematic -> schematic.checks() >= 5).isPresent()) return Title.PERFECTIONIST;
        if (fights.size() >= 20 && topTeammates(1).stream().anyMatch(teammate -> teammate.together() * 2 >= fights.size())) return Title.INSEPARABLE;
        if (fights.size() >= 10 && fightsSurvived() * 4 <= fights.size()) return Title.CANNON_FODDER;
        if (activity.undos() >= 500) return Title.INDECISIVE;
        if (activity.visitors().size() >= 20) return Title.INNKEEPER;
        if (activity.buildTime().others() >= 10 * 3600 && activity.buildTime().others() > activity.buildTime().own()) return Title.TOURIST;
        if (activity.chat().ggs() >= 50) return Title.GOOD_SPORT;
        if (activity.chat().messages() >= 2000) return Title.CHATTERBOX;
        if (longestSession() >= 8 * 3600) return Title.MARATHON_RUNNER;
        if (fights.size() >= 10 && fightsLed() * 2 >= fights.size()) return Title.COMMANDER;
        if (sessions.size() >= 10 && nightJoins() * 2 > sessions.size()) return Title.NIGHT_OWL;
        if (hoursPlayed() >= 50) return Title.REGULAR;
        if (longestBreak().orElse(0) >= Duration.ofDays(90).getSeconds()) return Title.COMEBACK;
        return Title.RECRUIT;
    }

    static <T, K extends Comparable<K>> List<Map.Entry<K, Long>> ranking(List<T> elements, Function<T, K> key, ToLongFunction<T> weight) {
        return elements.stream()
                .collect(Collectors.groupingBy(key, TreeMap::new, Collectors.summingLong(weight)))
                .entrySet().stream()
                .sorted(Map.Entry.<K, Long>comparingByValue().reversed())
                .toList();
    }

    public record PlayedSession(LocalDateTime start, long seconds) {

        public LocalDateTime end() {
            return start.plusSeconds(seconds);
        }
    }

    public record PlayedFight(String gameMode, Result result, String winCondition, OptionalInt length, String kit, int kills, boolean survived, boolean leader, boolean event) {
    }

    /**
     * How often another player was met in fights. Won and lost only count the fights against them.
     */
    public record Encounter(int userId, int together, int against, int won, int lost) {
    }

    public record SchematicChecks(int checked, int accepted) {
    }

    public record CheckedName(String name, int checks) {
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
        INSPECTOR,
        ENGINEER,
        GLADIATOR,
        PERFECTIONIST,
        INSEPARABLE,
        CANNON_FODDER,
        INDECISIVE,
        INNKEEPER,
        TOURIST,
        GOOD_SPORT,
        CHATTERBOX,
        MARATHON_RUNNER,
        COMMANDER,
        NIGHT_OWL,
        REGULAR,
        COMEBACK,
        RECRUIT
    }

    interface RowMapper<T> {

        T map(ResultSet rs) throws SQLException;
    }
}
