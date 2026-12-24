/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.velocitycore.discord.channels;

import de.steamwar.messages.Message;
import de.steamwar.sql.*;
import de.steamwar.velocitycore.SchematicEvidence;
import de.steamwar.velocitycore.commands.CheckCommand;
import net.dv8tion.jda.api.utils.MarkdownSanitizer;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class ChecklistChannel extends DiscordChannel {

    private static final int MAX_REASON_LENGTH = 300;
    private static final int MAX_RULE_LENGTH = 100;
    private static final int MAX_RULES = 8;
    private static final int MAX_REPLAYS = 10;

    private final List<Integer> lastSchematics = new ArrayList<>();

    public ChecklistChannel(String channel) {
        super(channel, 0);
    }

    public void update() {
        List<SchematicNode> schems = CheckCommand.getSchemsToCheck();
        // Locks are announced once on their own
        schems.removeIf(SchematicNode::isLocked);

        lastSchematics.removeIf(id -> schems.stream().noneMatch(schem -> schem.getId() == id));
        schems.removeIf(schem -> lastSchematics.contains(schem.getId()));

        for (SchematicNode schem : schems) {
            String waitTime = "<t:" + (schem.getLastUpdate().getTime() / 1000) + ":R>";
            system("CHECK_LIST_TO_CHECK", waitTime, schem.getSchemtype().getKuerzel(), SteamwarUser.byId(schem.getOwner()).getUserName(), schem.getName(), "");
            lastSchematics.add(schem.getId());
        }
    }

    /**
     * Returns after Discord accepted the message, so that a lock is only marked as announced if it was posted.
     */
    public void announce(SchematicLock lock, SchematicNode node) {
        SchematicEvidence evidence = new SchematicEvidence(node);
        List<Integer> replays = new ArrayList<>(evidence.getReplays());
        if (lock.getFight() != null && !replays.contains(lock.getFight())) replays.add(0, lock.getFight());
        String links = replays.stream().limit(MAX_REPLAYS).map("`/replay %d -a`"::formatted).collect(Collectors.joining(", "));

        SchematicType type = lock.getType();
        String message = parseToPlain(lock.getHard() ? "DC_LOCK_HARD" : "DC_LOCK_SOFT",
                type == null ? "?" : type.name(), escape(node.getName()), escape(SteamwarUser.byId(node.getOwner()).getUserName()), cause(lock, evidence));
        if (!links.isEmpty()) message += "\n" + parseToPlain("DC_LOCK_REPLAYS", links);

        getChannel().sendMessage(new MessageCreateBuilder()
                .setContent(withoutMentions(message))
                .setAllowedMentions(List.of())
                .build()).complete();
    }

    private Message cause(SchematicLock lock, SchematicEvidence evidence) {
        return switch (lock.getCause()) {
            case REPORTS -> new Message("DC_LOCK_REPORTS", evidence.getReports().size(), evidence.getPoints(),
                    rules(evidence.getReports().stream().map(SchematicReport::getRule).distinct().map(SchematicEvidence::ruleName)));
            case VIOLATION -> new Message("DC_LOCK_VIOLATION", rules(evidence.getViolations().keySet().stream().map(SchematicEvidence::ruleName)));
            case COMMAND -> new Message("DC_LOCK_COMMAND", escape(lock.getUser().getUserName()), escape(abbreviate(lock.getReason(), MAX_REASON_LENGTH)));
        };
    }

    private String rules(Stream<Message> rules) {
        return rules.limit(MAX_RULES).map(rule -> escape(abbreviate(parseToPlain(rule), MAX_RULE_LENGTH))).collect(Collectors.joining(", "));
    }

    private static String abbreviate(String text, int maxLength) {
        return text.length() > maxLength ? text.substring(0, maxLength) + "..." : text;
    }

    private static String escape(String text) {
        return MarkdownSanitizer.escape(text);
    }
}
