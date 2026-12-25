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

package de.steamwar.lobby.map;

import de.steamwar.lobby.LobbySystem;
import de.steamwar.sql.Event;
import de.steamwar.sql.EventFight;
import de.steamwar.sql.EventGroup;
import de.steamwar.sql.EventRelation;
import de.steamwar.sql.Team;
import org.bukkit.Bukkit;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * One tournament tree for every elimination stage of the running event, empty without an event.
 */
class BracketSlides {

    private static final long REFRESH_TICKS = 30 * 20L;

    private volatile List<Slide> slides = List.of();

    BracketSlides() {
        Bukkit.getScheduler().runTaskTimerAsynchronously(LobbySystem.getInstance(), this::refresh, 0, REFRESH_TICKS);
    }

    List<Slide> get() {
        return slides;
    }

    private void refresh() {
        Event event = Event.get();
        slides = event != null ? draw(event) : List.of();
    }

    private static List<Slide> draw(Event event) {
        List<EventGroup> groups = EventGroup.get(event);
        if (groups.stream().noneMatch(group -> group.getType() == EventGroup.EventGroupType.ELIMINATION_STAGE)) return List.of();

        Set<Integer> undecidedGroups = groups.stream()
                .filter(group -> group.getFights().isEmpty() || !group.getFights().stream().allMatch(EventFight::hasFinished))
                .map(EventGroup::getId)
                .collect(Collectors.toSet());
        Map<Integer, EventFight> fights = EventFight.getEvent(event.getEventID()).stream()
                .collect(Collectors.toMap(EventFight::getFightID, fight -> fight));
        Map<Integer, List<EventRelation>> relations = EventRelation.get(event).stream()
                .sorted(Comparator.comparing(EventRelation::getFightTeam))
                .collect(Collectors.groupingBy(EventRelation::getFightId));

        String undecided = LobbySystem.getMessage().parse("BANNER_BRACKET_UNDECIDED", Bukkit.getConsoleSender());
        List<Slide> drawn = new ArrayList<>();
        for (EventGroup group : groups) {
            if (group.getType() != EventGroup.EventGroupType.ELIMINATION_STAGE || group.getFights().isEmpty()) continue;

            List<Bracket.Match> matches = group.getFights().stream()
                    .sorted(Comparator.reverseOrder())
                    .map(fight -> match(fight, relations.getOrDefault(fight.getFightID(), List.of()), fights, undecidedGroups, undecided))
                    .toList();
            drawn.add(new Slide("bracket" + group.getId(), new Bracket(matches).draw(event.getEventName(), group.getName())));
        }
        return drawn;
    }

    private static Bracket.Match match(EventFight fight, List<EventRelation> relations, Map<Integer, EventFight> fights, Set<Integer> undecidedGroups, String undecided) {
        Bracket.Side blue = side(fight.getTeamBlue());
        Bracket.Side red = side(fight.getTeamRed());
        List<Integer> sources = new ArrayList<>();
        for (EventRelation relation : relations) {
            boolean fromFight = relation.getFromType() == EventRelation.FromType.FIGHT;
            if (fromFight && relation.getFromPlace() == 0) sources.add(relation.getFromId());

            // Until then the fight contains a placeholder team
            if (fromFight ? hasWinner(fights.get(relation.getFromId())) : !undecidedGroups.contains(relation.getFromId())) continue;
            if (relation.getFightTeam() == EventRelation.FightTeam.BLUE) {
                blue = new Bracket.Side(undecided, undecided);
            } else {
                red = new Bracket.Side(undecided, undecided);
            }
        }

        boolean running = !fight.hasFinished() && fight.getStartTime().before(Timestamp.from(Instant.now()));
        return new Bracket.Match(fight.getFightID(), blue, red, hasWinner(fight) ? fight.getErgebnis() : 0, running, sources);
    }

    private static boolean hasWinner(EventFight fight) {
        return fight != null && (fight.getErgebnis() == 1 || fight.getErgebnis() == 2);
    }

    private static Bracket.Side side(int teamId) {
        Team team = Team.byId(teamId);
        String color = "§" + team.getTeamColor();
        return new Bracket.Side(color + team.getTeamName(), color + team.getTeamKuerzel());
    }
}
