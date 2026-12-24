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

import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Message;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.velocitycore.inventory.SWInventory;
import de.steamwar.velocitycore.inventory.SWItem;
import de.steamwar.velocitycore.util.YearReview;
import de.steamwar.velocitycore.util.YearReviewActivity;
import de.steamwar.velocitycore.util.YearReviewRankings;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Linked
public class YearReviewCommand extends SWCommand {

    private static final int TOP_ENTRIES = 3;

    private static final int OVERVIEW_COLUMNS = 7;

    private static final int STEP_SIZE = 27;
    private static final int STEP_CENTER = 13;
    private static final int REVEAL_TICKS_PER_COLUMN = 3;
    private static final int REVEAL_TICKS_CENTER = 20;

    // The names the FightSystem stores for its win conditions, everything else is shown as stored
    private static final Set<String> TRANSLATED_DEFEATS = Set.of("AllDead", "LeaderDead", "TechKO", "WaterTechKO", "PumpkinTechKO", "Percent", "PercentTimeout", "HeartTimeout", "Points", "TeamOffline", "AmongUs", "Referee", "operator");

    public YearReviewCommand() {
        super("yearreview", "jahresrueckblick", "rueckblick");
    }

    @Register(description = "YEARREVIEW_USAGE")
    public void currentReview(PlayerChatter sender) {
        review(sender, latestYear());
    }

    @Register(description = "YEARREVIEW_USAGE_YEAR")
    public void review(PlayerChatter sender, @ErrorMessage("YEARREVIEW_INVALID_YEAR") int year) {
        // As text, a number would get a thousands separator
        String yearName = Integer.toString(year);
        if (year > latestYear()) {
            sender.system("YEARREVIEW_NOT_OVER", yearName);
            return;
        }

        YearReview review = YearReview.load(sender.user(), year);
        if (review.isEmpty()) {
            sender.system("YEARREVIEW_EMPTY", yearName);
            return;
        }

        SWItem title = titleItem(sender.user(), review, yearName);
        List<Statistic> statistics = statistics(sender, review);
        if (year < latestYear()) {
            openOverview(sender, yearName, title, statistics);
            return;
        }

        List<SWItem> steps = Stream.concat(statistics.stream().filter(Statistic::filled).map(Statistic::item), Stream.of(title)).toList();
        openStep(sender, yearName, steps, 0, () -> openOverview(sender, yearName, title, statistics));
    }

    private int latestYear() {
        // Only years that are over can be looked back on
        return LocalDate.now().getYear() - 1;
    }

    private List<Statistic> statistics(PlayerChatter sender, YearReview review) {
        YearReviewActivity activity = review.activity();
        YearReviewRankings rankings = YearReviewRankings.get(review.year());
        boolean hasSessions = !review.sessions().isEmpty();
        boolean hasFights = !review.fights().isEmpty();
        List<YearReview.Encounter> teammates = review.topTeammates(TOP_ENTRIES);
        List<YearReview.Encounter> rivals = review.topRivals(TOP_ENTRIES);

        List<Statistic> statistics = new ArrayList<>(List.of(
                new Statistic(playtimeItem(sender, review, rankings), hasSessions),
                new Statistic(sessionsItem(review), hasSessions),
                new Statistic(fightsItem(sender.user(), review, rankings), hasFights),
                new Statistic(fightTimeItem(review), review.timeInFights() > 0),
                new Statistic(killsItem(sender.user(), review, rankings), hasFights),
                new Statistic(gameModesItem(review), hasFights),
                new Statistic(teammatesItem(teammates), !teammates.isEmpty()),
                new Statistic(rivalsItem(rivals), !rivals.isEmpty()),
                new Statistic(schematicsItem(sender.user(), review, rankings), review.schematicChecks().checked() > 0),
                new Statistic(chatItem(activity.chat()), activity.chat().messages() > 0),
                new Statistic(commandsItem(activity), !activity.commands().isEmpty() || activity.guiClicks() > 0),
                new Statistic(buildServersItem(activity), activity.buildTime().own() + activity.buildTime().others() > 0 || !activity.visited().isEmpty()),
                new Statistic(visitorsItem(activity), !activity.visitors().isEmpty())
        ));
        // Not part of the overview of everyone else, most players never check schematics
        if (review.checksAsChecker() > 0) {
            statistics.add(new Statistic(checkerItem(review), true));
        }
        return statistics;
    }

    private void openStep(PlayerChatter sender, String yearName, List<SWItem> steps, int step, Runnable openOverview) {
        SWInventory inventory = new SWInventory(sender, STEP_SIZE, new Message("YEARREVIEW_STEP_TITLE", yearName, step + 1, steps.size()));
        // The color runs from both sides to the center, where the statistic appears last
        for (int position = 0; position < STEP_SIZE; position++) {
            int distance = Math.abs(position % 9 - STEP_CENTER % 9);
            addItem(inventory, position, new SWItem("YELLOW_STAINED_GLASS_PANE", new Message("PLAIN_STRING", " ")), (5 - distance) * REVEAL_TICKS_PER_COLUMN);
        }
        addItem(inventory, STEP_CENTER, steps.get(step), REVEAL_TICKS_CENTER);
        // The buttons are there from the start, so nobody has to wait for the animation
        if (step > 0) {
            inventory.addItem(18, new SWItem("ARROW", new Message("UTIL_LIST_BACK_ARROW_HOVER")), click -> openStep(sender, yearName, steps, step - 1, openOverview));
        }
        if (step + 1 < steps.size()) {
            inventory.addItem(26, new SWItem("ARROW", new Message("UTIL_LIST_NEXT_HOVER")), click -> openStep(sender, yearName, steps, step + 1, openOverview));
        } else {
            inventory.addItem(26, new SWItem("NETHER_STAR", new Message("YEARREVIEW_OVERVIEW")), click -> openOverview.run());
        }
        inventory.open();
    }

    private void openOverview(PlayerChatter sender, String yearName, SWItem title, List<Statistic> statistics) {
        SWInventory inventory = new SWInventory(sender, 45, new Message("YEARREVIEW_TITLE", yearName));
        addItem(inventory, 4, title, 0);
        for (int i = 0; i < statistics.size(); i++) {
            addItem(inventory, 19 + i / OVERVIEW_COLUMNS * 9 + i % OVERVIEW_COLUMNS, statistics.get(i).item(), 0);
        }
        inventory.open();
    }

    private void addItem(SWInventory inventory, int position, SWItem item, int revealDelay) {
        item.setRevealDelay(revealDelay);
        inventory.addItem(position, item, click -> {
        });
    }

    private SWItem titleItem(SteamwarUser user, YearReview review, String yearName) {
        SWItem item = new SWItem("PLAYER_HEAD", new Message("YEARREVIEW_HEAD", user, yearName));
        item.setSkullOwner(user.getUserName());
        return item
                .addLore(new Message("YEARREVIEW_HEAD_TITLE", new Message("YEARREVIEW_TITLE_" + review.title().name())))
                .addLore(new Message("YEARREVIEW_TITLE_" + review.title().name() + "_REASON"));
    }

    private Message withPlacement(Message statistic, YearReviewRankings rankings, YearReviewRankings.Category category, SteamwarUser user) {
        return rankings.placement(category, user)
                .map(placement -> placement.showRank() ? new Message("YEARREVIEW_PLACEMENT_RANK", statistic, placement.rank()) : new Message("YEARREVIEW_PLACEMENT_PERCENT", statistic, placement.percent()))
                .orElse(statistic);
    }

    private SWItem playtimeItem(PlayerChatter sender, YearReview review, YearReviewRankings rankings) {
        SWItem item = new SWItem("CLOCK", new Message("YEARREVIEW_PLAYTIME"))
                .addLore(withPlacement(new Message("YEARREVIEW_PLAYTIME_HOURS", review.hoursPlayed()), rankings, YearReviewRankings.Category.PLAYTIME, sender.user()))
                .addLore(new Message("YEARREVIEW_PLAYTIME_SESSIONS", review.sessions().size()))
                .addLore(new Message("YEARREVIEW_PLAYTIME_PERCENT", review.percentOnline()));
        review.favouriteMonth().ifPresent(month -> item.addLore(new Message("YEARREVIEW_PLAYTIME_MONTH", month.getDisplayName(TextStyle.FULL_STANDALONE, sender.getLocale()))));
        review.favouriteJoinHour().ifPresent(hour -> item.addLore(new Message("YEARREVIEW_PLAYTIME_HOUR", hour)));
        return item;
    }

    private SWItem sessionsItem(YearReview review) {
        SWItem item = new SWItem("CAMPFIRE", new Message("YEARREVIEW_SESSIONS"));
        if (review.sessions().isEmpty()) return item.addLore(new Message("YEARREVIEW_NONE"));

        item
                .addLore(new Message("YEARREVIEW_SESSIONS_LONGEST", duration(review.longestSession())))
                .addLore(new Message("YEARREVIEW_SESSIONS_SHORTEST", duration(review.shortestSession())))
                .addLore(new Message("YEARREVIEW_SESSIONS_DAYS", review.mostDaysInARow()));
        review.longestBreak().ifPresent(seconds -> item.addLore(new Message("YEARREVIEW_SESSIONS_BREAK", duration(seconds))));
        return item;
    }

    private Message duration(long seconds) {
        if (seconds >= 86400) return new Message("YEARREVIEW_DURATION_DAYS", seconds / 86400, seconds % 86400 / 3600);
        if (seconds >= 3600) return new Message("YEARREVIEW_DURATION_HOURS", seconds / 3600, seconds % 3600 / 60);
        if (seconds >= 60) return new Message("YEARREVIEW_DURATION_MINUTES", seconds / 60, seconds % 60);
        return new Message("YEARREVIEW_DURATION_SECONDS", seconds);
    }

    private SWItem fightsItem(SteamwarUser user, YearReview review, YearReviewRankings rankings) {
        SWItem item = new SWItem("DIAMOND_SWORD", withPlacement(new Message("YEARREVIEW_FIGHTS", review.fights().size()), rankings, YearReviewRankings.Category.FIGHTS, user));
        if (review.fights().isEmpty()) return item.addLore(new Message("YEARREVIEW_NONE"));

        item
                .addLore(new Message("YEARREVIEW_FIGHTS_RESULTS", review.count(YearReview.Result.WIN), review.count(YearReview.Result.LOSS), review.count(YearReview.Result.DRAW)))
                .addLore(withPlacement(new Message("YEARREVIEW_FIGHTS_STREAK", review.longestWinStreak()), rankings, YearReviewRankings.Category.WIN_STREAK, user))
                .addLore(new Message("YEARREVIEW_FIGHTS_LED", review.fightsLed()))
                .addLore(new Message("YEARREVIEW_FIGHTS_EVENT", review.eventFights()));
        review.favouriteKit().ifPresent(kit -> item.addLore(new Message("YEARREVIEW_FIGHTS_KIT", kit)));
        review.mostCommonDefeat().ifPresent(defeat -> item.addLore(new Message("YEARREVIEW_FIGHTS_DEFEAT", TRANSLATED_DEFEATS.contains(defeat) ? new Message("YEARREVIEW_DEFEAT_" + defeat.toUpperCase(Locale.ROOT)) : defeat)));
        return item;
    }

    private SWItem fightTimeItem(YearReview review) {
        SWItem item = new SWItem("COMPASS", new Message("YEARREVIEW_FIGHT_TIME"));
        if (review.timeInFights() == 0) return item.addLore(new Message("YEARREVIEW_NONE"));

        item.addLore(new Message("YEARREVIEW_FIGHT_TIME_TOTAL", duration(review.timeInFights())));
        review.fastest(YearReview.Result.WIN).ifPresent(seconds -> item.addLore(new Message("YEARREVIEW_FIGHT_TIME_WIN", duration(seconds))));
        review.fastest(YearReview.Result.LOSS).ifPresent(seconds -> item.addLore(new Message("YEARREVIEW_FIGHT_TIME_LOSS", duration(seconds))));
        return item;
    }

    private SWItem killsItem(SteamwarUser user, YearReview review, YearReviewRankings rankings) {
        SWItem item = new SWItem("TNT", withPlacement(new Message("YEARREVIEW_KILLS", review.kills()), rankings, YearReviewRankings.Category.KILLS, user));
        if (review.fights().isEmpty()) return item.addLore(new Message("YEARREVIEW_NONE"));

        return item
                .addLore(new Message("YEARREVIEW_KILLS_RECORD", review.mostKillsInOneFight()))
                .addLore(new Message("YEARREVIEW_KILLS_SURVIVED", review.fightsSurvived()));
    }

    private SWItem gameModesItem(YearReview review) {
        List<Map.Entry<String, Long>> gameModes = review.gameModes();
        SchematicType favourite = gameModes.isEmpty() ? null : SchematicType.fromDB(gameModes.getFirst().getKey());

        return listItem(new SWItem(favourite != null ? favourite.getMaterial() : "COMPASS", new Message("YEARREVIEW_GAMEMODES")), gameModes.stream().limit(TOP_ENTRIES).map(entry -> {
            SchematicType type = SchematicType.fromDB(entry.getKey());
            return new Message("YEARREVIEW_ENTRY", type != null ? type.name() : entry.getKey(), entry.getValue());
        }));
    }

    private SWItem teammatesItem(List<YearReview.Encounter> teammates) {
        return listItem(playersItem("YEARREVIEW_TEAMMATES", teammates.stream().map(YearReview.Encounter::userId).toList()), teammates.stream().map(encounter -> new Message("YEARREVIEW_ENTRY", SteamwarUser.byId(encounter.userId()), encounter.together())));
    }

    private SWItem rivalsItem(List<YearReview.Encounter> rivals) {
        return listItem(playersItem("YEARREVIEW_RIVALS", rivals.stream().map(YearReview.Encounter::userId).toList()), rivals.stream().map(encounter -> new Message("YEARREVIEW_RIVALS_ENTRY", SteamwarUser.byId(encounter.userId()), encounter.against(), encounter.won(), encounter.lost())));
    }

    private SWItem visitorsItem(YearReviewActivity activity) {
        List<YearReviewActivity.Visits> visitors = activity.visitors().stream().limit(TOP_ENTRIES).toList();
        return listItem(playersItem("YEARREVIEW_VISITORS", visitors.stream().map(YearReviewActivity.Visits::userId).toList()), visitEntries(visitors));
    }

    private SWItem buildServersItem(YearReviewActivity activity) {
        List<YearReviewActivity.Visits> visited = activity.visited().stream().limit(TOP_ENTRIES).toList();
        SteamwarUser.batchCache(visited.stream().map(YearReviewActivity.Visits::userId).collect(Collectors.toSet()));

        SWItem item = new SWItem("BRICKS", new Message("YEARREVIEW_BUILD"))
                .addLore(new Message("YEARREVIEW_BUILD_OWN", duration(activity.buildTime().own())))
                .addLore(new Message("YEARREVIEW_BUILD_OTHERS", duration(activity.buildTime().others())));
        if (!visited.isEmpty()) {
            item.addLore(new Message("YEARREVIEW_BUILD_VISITED"));
            visitEntries(visited).forEach(item::addLore);
        }
        return item;
    }

    private Stream<Message> visitEntries(List<YearReviewActivity.Visits> visits) {
        return visits.stream().map(entry -> new Message("YEARREVIEW_ENTRY", SteamwarUser.byId(entry.userId()), entry.visits()));
    }

    private SWItem playersItem(String title, List<Integer> userIds) {
        SteamwarUser.batchCache(new HashSet<>(userIds));

        SWItem item = new SWItem("PLAYER_HEAD", new Message(title));
        if (!userIds.isEmpty()) item.setSkullOwner(SteamwarUser.byId(userIds.getFirst()).getUserName());
        return item;
    }

    private SWItem listItem(SWItem item, Stream<Message> entries) {
        List<Message> lore = entries.toList();
        item.setLore(lore.isEmpty() ? List.of(new Message("YEARREVIEW_NONE")) : lore);
        return item;
    }

    private SWItem schematicsItem(SteamwarUser user, YearReview review, YearReviewRankings rankings) {
        SWItem item = new SWItem("PAPER", new Message("YEARREVIEW_SCHEMATICS"))
                .addLore(new Message("YEARREVIEW_SCHEMATICS_CHECKED", review.schematicChecks().checked()))
                .addLore(withPlacement(new Message("YEARREVIEW_SCHEMATICS_ACCEPTED", review.schematicChecks().accepted()), rankings, YearReviewRankings.Category.ACCEPTED_SCHEMATICS, user));
        review.mostAttempts().ifPresent(schematic -> item.addLore(new Message("YEARREVIEW_SCHEMATICS_ATTEMPTS", schematic.name(), schematic.checks())));
        return item;
    }

    private SWItem checkerItem(YearReview review) {
        return new SWItem("SPYGLASS", new Message("YEARREVIEW_CHECKER"))
                .addLore(new Message("YEARREVIEW_CHECKER_CHECKED", review.checksAsChecker()));
    }

    private SWItem chatItem(YearReviewActivity.Chat chat) {
        SWItem item = new SWItem("WRITABLE_BOOK", new Message("YEARREVIEW_CHAT"))
                .addLore(new Message("YEARREVIEW_CHAT_MESSAGES", chat.messages()))
                .addLore(new Message("YEARREVIEW_CHAT_GG", chat.ggs()));
        chat.favouriteWord().ifPresent(word -> item.addLore(new Message("YEARREVIEW_CHAT_WORD", word)));
        return item;
    }

    private SWItem commandsItem(YearReviewActivity activity) {
        SWItem item = new SWItem("COMMAND_BLOCK", new Message("YEARREVIEW_COMMANDS"));
        activity.commands().stream().findFirst().ifPresent(command -> item.addLore(new Message("YEARREVIEW_COMMANDS_FAVOURITE", command.command(), command.uses())));
        item.addLore(new Message("YEARREVIEW_COMMANDS_CLICKS", activity.guiClicks()));
        if (activity.undos() > 0) item.addLore(new Message("YEARREVIEW_COMMANDS_UNDO", activity.undos()));
        if (activity.redos() > 0) item.addLore(new Message("YEARREVIEW_COMMANDS_REDO", activity.redos()));
        return item;
    }

    /**
     * @param filled whether there is anything to show, empty statistics only appear in the overview
     */
    private record Statistic(SWItem item, boolean filled) {
    }
}
