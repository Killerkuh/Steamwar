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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The values of all players in one calendar year, to tell how a player compares to the others.
 */
public record YearReviewRankings(Instant loaded, Map<Category, Map<Integer, Long>> values) {

    private static final Statement PLAYTIME = new Statement("SELECT UserID, SUM(UNIX_TIMESTAMP(EndTime) - UNIX_TIMESTAMP(StartTime)) AS Seconds FROM Session WHERE YEAR(StartTime) = ? GROUP BY UserID");
    private static final Statement FIGHTS = new Statement("SELECT p.UserID AS UserID, p.Kills AS Kills, f.Win = p.Team AS Won FROM FightPlayer p INNER JOIN Fight f ON p.FightID = f.FightID WHERE YEAR(f.StartTime) = ? ORDER BY f.StartTime ASC");
    private static final Statement ACCEPTED_SCHEMATICS = new Statement("SELECT NodeOwner, COUNT(*) AS Accepted FROM CheckedSchematic WHERE YEAR(EndTime) = ? AND DeclineReason = 'freigegeben' GROUP BY NodeOwner");

    // The queries read the whole year of every player, so the result is shared between all reviews
    private static final Duration CACHE_TIME = Duration.ofHours(1);
    // Most reviews are opened in January. Reloaded daily, because sessions still running at New Year are only saved when they end
    private static final Duration CACHE_TIME_JANUARY = Duration.ofDays(1);
    private static final Map<Integer, YearReviewRankings> CACHE = new ConcurrentHashMap<>();

    private static final int MAX_PERCENT = 10;
    private static final int MAX_RANK = 10;

    public static YearReviewRankings get(int year) {
        Duration cacheTime = LocalDate.now().getMonth() == Month.JANUARY ? CACHE_TIME_JANUARY : CACHE_TIME;
        Instant oldest = Instant.now().minus(cacheTime);
        CACHE.values().removeIf(cached -> cached.loaded().isBefore(oldest));

        YearReviewRankings rankings = CACHE.get(year);
        if (rankings == null) {
            rankings = load(year);
            CACHE.put(year, rankings);
        }
        return rankings;
    }

    private static YearReviewRankings load(int year) {
        Map<Category, Map<Integer, Long>> values = new EnumMap<>(Category.class);
        for (Category category : Category.values()) {
            values.put(category, new HashMap<>());
        }

        PLAYTIME.select(rs -> {
            while (rs.next()) {
                values.get(Category.PLAYTIME).put(rs.getInt("UserID"), rs.getLong("Seconds"));
            }
            return null;
        }, year);
        FIGHTS.select(rs -> {
            Map<Integer, Long> streaks = new HashMap<>();
            while (rs.next()) {
                int userId = rs.getInt("UserID");
                values.get(Category.FIGHTS).merge(userId, 1L, Long::sum);
                values.get(Category.KILLS).merge(userId, rs.getLong("Kills"), Long::sum);

                long streak = rs.getBoolean("Won") ? streaks.getOrDefault(userId, 0L) + 1 : 0;
                streaks.put(userId, streak);
                values.get(Category.WIN_STREAK).merge(userId, streak, Long::max);
            }
            return null;
        }, year);
        ACCEPTED_SCHEMATICS.select(rs -> {
            while (rs.next()) {
                values.get(Category.ACCEPTED_SCHEMATICS).put(rs.getInt("NodeOwner"), rs.getLong("Accepted"));
            }
            return null;
        }, year);
        return new YearReviewRankings(Instant.now(), values);
    }

    /**
     * The placement of the player among everyone with at least one point in the category, empty if it is nothing special.
     */
    public Optional<Placement> placement(Category category, SteamwarUser user) {
        Map<Integer, Long> players = values.get(category);
        long own = players.getOrDefault(user.getId(), 0L);
        if (own <= 0) return Optional.empty();

        long participants = players.values().stream().filter(value -> value > 0).count();
        long better = players.values().stream().filter(value -> value > own).count();
        // Includes players with the same value, otherwise a value almost everyone has could be in the top
        long atLeastAsGood = players.values().stream().filter(value -> value >= own).count();
        if (atLeastAsGood > 1 && atLeastAsGood * 100 > participants * MAX_PERCENT) return Optional.empty();

        int percent = (int) Math.ceilDiv(atLeastAsGood * 100, participants);
        return Optional.of(new Placement((int) better + 1, percent));
    }

    public enum Category {
        PLAYTIME,
        FIGHTS,
        WIN_STREAK,
        KILLS,
        ACCEPTED_SCHEMATICS
    }

    /**
     * @param percent the share of players that are at least as good, rounded up
     */
    public record Placement(int rank, int percent) {

        /**
         * Whether the rank says more than the percentage.
         */
        public boolean showRank() {
            return rank <= MAX_RANK;
        }
    }
}
