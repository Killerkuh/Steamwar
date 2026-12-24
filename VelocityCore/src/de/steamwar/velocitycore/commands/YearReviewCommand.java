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

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Linked
public class YearReviewCommand extends SWCommand {

    private static final int TOP_ENTRIES = 3;

    private static final int STEP_SIZE = 27;
    private static final int STEP_CENTER = 13;
    private static final int REVEAL_TICKS_PER_COLUMN = 3;
    private static final int REVEAL_TICKS_CENTER = 20;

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
        // In January the finished year is the interesting one
        return LocalDate.now().minusMonths(1).getYear();
    }

    private List<Statistic> statistics(PlayerChatter sender, YearReview review) {
        boolean hasFights = !review.fights().isEmpty();
        return List.of(
                new Statistic(playtimeItem(sender, review), !review.sessions().isEmpty()),
                new Statistic(fightsItem(review), hasFights),
                new Statistic(killsItem(review), hasFights),
                new Statistic(gameModesItem(review), hasFights),
                new Statistic(teammatesItem(review), !review.topTeammates(TOP_ENTRIES).isEmpty()),
                new Statistic(rivalsItem(review), !review.topRivals(TOP_ENTRIES).isEmpty()),
                new Statistic(schematicsItem(review), review.schematicChecks().checked() > 0)
        );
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
        SWInventory inventory = new SWInventory(sender, 36, new Message("YEARREVIEW_TITLE", yearName));
        addItem(inventory, 4, title, 0);
        for (int i = 0; i < statistics.size(); i++) {
            addItem(inventory, 19 + i, statistics.get(i).item(), 0);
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

    private SWItem playtimeItem(PlayerChatter sender, YearReview review) {
        SWItem item = new SWItem("CLOCK", new Message("YEARREVIEW_PLAYTIME"))
                .addLore(new Message("YEARREVIEW_PLAYTIME_HOURS", review.hoursPlayed()))
                .addLore(new Message("YEARREVIEW_PLAYTIME_SESSIONS", review.sessions().size()));
        review.favouriteMonth().ifPresent(month -> item.addLore(new Message("YEARREVIEW_PLAYTIME_MONTH", month.getDisplayName(TextStyle.FULL_STANDALONE, sender.getLocale()))));
        review.favouriteJoinHour().ifPresent(hour -> item.addLore(new Message("YEARREVIEW_PLAYTIME_HOUR", hour)));
        return item;
    }

    private SWItem fightsItem(YearReview review) {
        SWItem item = new SWItem("DIAMOND_SWORD", new Message("YEARREVIEW_FIGHTS", review.fights().size()));
        if (review.fights().isEmpty()) return item.addLore(new Message("YEARREVIEW_NONE"));

        return item
                .addLore(new Message("YEARREVIEW_FIGHTS_RESULTS", review.count(YearReview.Result.WIN), review.count(YearReview.Result.LOSS), review.count(YearReview.Result.DRAW)))
                .addLore(new Message("YEARREVIEW_FIGHTS_STREAK", review.longestWinStreak()))
                .addLore(new Message("YEARREVIEW_FIGHTS_LED", review.fightsLed()))
                .addLore(new Message("YEARREVIEW_FIGHTS_EVENT", review.eventFights()));
    }

    private SWItem killsItem(YearReview review) {
        SWItem item = new SWItem("TNT", new Message("YEARREVIEW_KILLS", review.kills()));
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

    private SWItem teammatesItem(YearReview review) {
        List<YearReview.Encounter> teammates = review.topTeammates(TOP_ENTRIES);
        return listItem(encounterItem("YEARREVIEW_TEAMMATES", teammates), teammates.stream().map(encounter -> new Message("YEARREVIEW_ENTRY", SteamwarUser.byId(encounter.userId()), encounter.together())));
    }

    private SWItem rivalsItem(YearReview review) {
        List<YearReview.Encounter> rivals = review.topRivals(TOP_ENTRIES);
        return listItem(encounterItem("YEARREVIEW_RIVALS", rivals), rivals.stream().map(encounter -> new Message("YEARREVIEW_RIVALS_ENTRY", SteamwarUser.byId(encounter.userId()), encounter.against(), encounter.won(), encounter.lost())));
    }

    private SWItem encounterItem(String title, List<YearReview.Encounter> encounters) {
        SteamwarUser.batchCache(encounters.stream().map(YearReview.Encounter::userId).collect(Collectors.toSet()));

        SWItem item = new SWItem("PLAYER_HEAD", new Message(title));
        if (!encounters.isEmpty()) item.setSkullOwner(SteamwarUser.byId(encounters.getFirst().userId()).getUserName());
        return item;
    }

    private SWItem listItem(SWItem item, Stream<Message> entries) {
        List<Message> lore = entries.toList();
        item.setLore(lore.isEmpty() ? List.of(new Message("YEARREVIEW_NONE")) : lore);
        return item;
    }

    private SWItem schematicsItem(YearReview review) {
        return new SWItem("PAPER", new Message("YEARREVIEW_SCHEMATICS"))
                .addLore(new Message("YEARREVIEW_SCHEMATICS_CHECKED", review.schematicChecks().checked()))
                .addLore(new Message("YEARREVIEW_SCHEMATICS_ACCEPTED", review.schematicChecks().accepted()));
    }

    /**
     * @param filled whether there is anything to show, empty statistics only appear in the overview
     */
    private record Statistic(SWItem item, boolean filled) {
    }
}
