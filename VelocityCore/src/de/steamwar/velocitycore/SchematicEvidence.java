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

import de.steamwar.detection.Cannon;
import de.steamwar.detection.CannonStorage;
import de.steamwar.detection.IndexedCannon;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.sql.*;
import lombok.Getter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a checker has to know about a schematic: why it is locked, the open reports, the violations seen in fights and
 * the elements measured in the self check and in fights.
 */
@Getter
public class SchematicEvidence {

    private static final int REPLAYS_PER_SIGNAL = 3;
    private static final Set<String> LIMITS = Set.of("Cannons", "Projectiles", "MainCannonProjectiles", "AutoCannons", "AutoCannonMinShots", "AutoCannonMinTicks", "Lights");

    private final SchematicNode node;
    /**
     * The newest revision, the owner can not save another one while the schematic waits for a check
     */
    private final int version;
    /**
     * Null if the schematic is not locked
     */
    private final SchematicLock lock;
    private final List<SchematicReport> reports;
    /**
     * The same violation is stored again in every fight, so they are grouped
     */
    private final Map<SchematicViolation.Kind, List<SchematicViolation>> violations;

    public SchematicEvidence(SchematicNode node) {
        this.node = node;
        version = NodeData.getRevisions(node);
        lock = node.isLocked() ? SchematicLock.getLatest(node) : null;

        GameModeConfig<String, String> mode = GameModeConfig.getBySchematicType(node.getSchemtype());
        if (mode != null) SchematicReport.closeOutdated(node, mode);
        reports = SchematicReport.getOpen(node);
        violations = SchematicViolation.get(node, version).stream()
                .collect(Collectors.groupingBy(SchematicViolation::getKind, () -> new EnumMap<>(SchematicViolation.Kind.class), Collectors.toList()));
    }

    public int getPoints() {
        return reports.stream().mapToInt(SchematicReport::getPoints).sum();
    }

    /**
     * @return the fights to look at, newest first
     */
    public SortedSet<Integer> getReplays() {
        SortedSet<Integer> replays = new TreeSet<>(Comparator.reverseOrder());
        Stream.of(
                Stream.ofNullable(lock).map(SchematicLock::getFight),
                reports.stream().map(SchematicReport::getFight),
                violations.values().stream().flatMap(List::stream).map(SchematicViolation::getFight)
        ).flatMap(fights -> fights).filter(Objects::nonNull).forEach(replays::add);
        return replays;
    }

    /**
     * @param rule the key of a limit or the text of a confirmation, see {@link SchematicReport}
     */
    public static Message ruleName(String rule) {
        return LIMITS.contains(rule) ? new Message("CHECK_RULE_" + rule) : new Message("PLAIN_STRING", rule);
    }

    public static Message ruleName(SchematicViolation.Kind kind) {
        return ruleName(switch (kind) {
            case TOO_MANY_CANNONS -> "Cannons";
            case TOO_MANY_AUTO_CANNONS -> "AutoCannons";
            case TOO_MANY_PROJECTILES -> "Projectiles";
            case AUTO_CANNON_TOO_FAST -> "AutoCannonMinTicks";
            case AUTO_CANNON_TOO_FEW_SHOTS -> "AutoCannonMinShots";
            case TOO_MANY_LIGHTS -> "Lights";
        });
    }

    public void show(Chatter checker) {
        if (lock != null) {
            checker.prefixless(lock.getHard() ? "CHECK_LOCK_HARD" : "CHECK_LOCK_SOFT", lock.getCreatedAt(), causeName(lock));
        }
        showReports(checker);
        showViolations(checker);
        showElements(checker);
    }

    private static Message causeName(SchematicLock lock) {
        return switch (lock.getCause()) {
            case REPORTS -> new Message("CHECK_LOCK_REPORTS");
            case VIOLATION -> new Message("CHECK_LOCK_VIOLATION");
            case COMMAND -> new Message("CHECK_LOCK_COMMAND", lock.getUser(), lock.getReason());
        };
    }

    // Without the reporter, the checker can be a friend of the owner
    private void showReports(Chatter checker) {
        if (reports.isEmpty()) return;

        checker.prefixless("CHECK_REPORTS", reports.size(), getPoints());
        for (SchematicReport report : reports) {
            String text = report.getText();
            Component line = checker.parse(text == null ? "CHECK_REPORT" : "CHECK_REPORT_TEXT", ruleName(report.getRule()), text);
            if (report.getVersion() != version) line = line.append(checker.parse("CHECK_REPORT_OLD_VERSION"));
            line = line.append(replayLink(checker, report.getFight(), null));
            checker.sendMessage(line.append(checker.parse("CHECK_REPORT_UNFOUNDED")
                    .hoverEvent(HoverEvent.showText(checker.parse("CHECK_REPORT_UNFOUNDED_HOVER")))
                    .clickEvent(ClickEvent.runCommand("/check unfounded " + report.getId().getValue()))));
        }
    }

    private void showViolations(Chatter checker) {
        if (violations.isEmpty()) return;

        checker.prefixless("CHECK_SIGNALS");
        violations.forEach((kind, sameKind) -> {
            Comparator<SchematicViolation> worst = Comparator.comparingInt(violation -> Math.abs(violation.getMeasured() - violation.getLimit()));
            List<SchematicViolation> worstFirst = sameKind.stream().sorted(worst.reversed()).toList();
            SchematicViolation violation = worstFirst.get(0);

            Component line = checker.parse("CHECK_SIGNAL", ruleName(kind), sameKind.size(), violation.getMeasured(), violation.getLimit());
            for (SchematicViolation shown : worstFirst.subList(0, Math.min(REPLAYS_PER_SIGNAL, worstFirst.size()))) {
                line = line.append(replayLink(checker, shown.getFight(), shown.getReplayTick()));
            }
            checker.sendMessage(line);
        });
    }

    private static Component replayLink(Chatter checker, Integer fight, Integer tick) {
        if (fight == null) return Component.empty();

        Message text = tick == null
                ? new Message("CHECK_REPLAY", fight.toString())
                : new Message("CHECK_REPLAY_TIME", fight.toString(), "%d:%02d".formatted(tick / 20 / 60, tick / 20 % 60));
        // Only suggested, because leaving the server cancels the check
        return checker.parse(text)
                .hoverEvent(HoverEvent.showText(checker.parse("CHECK_REPLAY_HOVER")))
                .clickEvent(ClickEvent.suggestCommand("/replay " + fight + " -a"));
    }

    private void showElements(Chatter checker) {
        Map<SchematicIndex.Element, Long> elements = SchematicIndex.get(node, version).stream()
                .collect(Collectors.groupingBy(SchematicIndex::getElement, () -> new EnumMap<>(SchematicIndex.Element.class), Collectors.counting()));
        if (elements.isEmpty()) return;

        checker.prefixless("CHECK_ELEMENTS");
        elements.forEach((element, count) -> checker.prefixless("CHECK_ELEMENT", new Message("CHECK_ELEMENT_" + element), count));

        for (IndexedCannon indexed : CannonStorage.load(node, version).getCannons()) {
            Cannon cannon = indexed.getCannon();
            checker.prefixless(cannon.getAutomatic() ? "CHECK_CANNON_AUTO" : "CHECK_CANNON_MANUAL",
                    cannon.getProjectiles(), cannon.getLongestBurst(), cannon.getMinShotTicks(), indexed.getSightings(),
                    new Message(indexed.getFixed() ? "CHECK_CANNON_FIXED" : "CHECK_CANNON_UNSURE"));
        }
    }
}
