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

package de.steamwar.bausystem.features.crew;

import de.steamwar.bausystem.features.crew.CrewMarkers.Kind;
import lombok.Getter;

import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One way to shoot with a {@link Cannon}, named after its file.
 */
@Getter
class Mode {

    private static final String SHOT_TIMEOUT = "TIMEOUT SHOT";
    private static final String CANNON_TIMEOUT = "TIMEOUT CANNON";
    /** Begins the state of blocks which are clicked until another one is as wanted */
    static final String UNTIL = "UNTIL ";
    private static final String SHOT_PRIORITY = "PRIORITY SHOT";
    private static final String CHECK_PRIORITY = "PRIORITY CHECK";
    private static final String MAY_MISS = "MAY MISS";
    private static final String MARKER = "MARKER";
    private static final String LINK = "LINK";
    /** Shared by linked modes */
    static final List<String> SHOT_LIMITS = List.of("SHOTS HARD", "SHOTS SOFT");
    /** Lines about the mode itself, which are written above what is done */
    private static final String[] GENERAL = {"PRIORITY", "SHOTS", "START", "END", "MAY", "FLIGHT", "VOLATILE", MARKER, LINK};
    private static final String NEVER = "NEVER";
    /** Until it is measured */
    private static final int DEFAULT_SHOT_TIMEOUT = 100;

    private final RecipeFile file;

    Mode(RecipeFile file) {
        this.file = file;
    }

    /**
     * @param trigger null if the cannon fires on its own
     */
    static List<String> write(Map<Position, String> states, Shot shot, Position trigger, int cannonTimeout) {
        List<String> lines = new ArrayList<>(List.of("PRIORITY SHOT 0", ""));
        states.forEach((position, state) -> lines.add(writeState(position, state)));
        if (shot.getBeforeTnt() != null) lines.add(RecipeFile.wait(shot.getBeforeTnt()));
        lines.addAll(writeTnt(shot));
        lines.add("");
        if (trigger != null) {
            lines.add(RecipeFile.wait(shot.getBeforeTrigger() == null ? 0 : shot.getBeforeTrigger()));
            lines.add("TRIGGER " + trigger);
        }
        lines.add(SHOT_TIMEOUT + " " + DEFAULT_SHOT_TIMEOUT);
        lines.add(CANNON_TIMEOUT + " " + cannonTimeout);
        return lines;
    }

    private static String writeState(Position position, String state) {
        return (state.startsWith(UNTIL) ? "TRIGGER " : "CHANGE ") + position + " " + state;
    }

    static List<String> writeTnt(Shot shot) {
        List<String> lines = new ArrayList<>();
        for (Shot.Group group : shot.getGroups()) {
            if (!lines.isEmpty()) lines.add(RecipeFile.wait(group.delay()));
            lines.addAll(RecipeFile.placeTnt(group.tnt()));
        }
        return lines;
    }

    /**
     * Changes only what is different in the shot, so everything written by hand stays.
     */
    void update(Map<Position, String> states, Shot shot) {
        Map<Position, String> current = getStates();
        current.keySet().stream().filter(position -> !states.containsKey(position)).forEach(this::removeState);
        states.forEach((position, state) -> {
            if (!state.equals(current.get(position)) && !file.replaceSetting(position, writeState(position, state))) addState(position, state);
        });
        if (!getGroups().equals(shot.getGroups())) file.replaceTnt(writeTnt(shot));
        if (!Objects.equals(shot.getBeforeTnt(), file.getWaitBeforeTnt())) file.waitBeforeTnt(shot.getBeforeTnt());
        if (getTrigger() != null && shot.getBeforeTrigger() != null && shot.getBeforeTrigger() != file.getWaitBeforeTrigger()) file.waitBeforeTrigger(shot.getBeforeTrigger());
        file.conditions().map(words -> Position.parse(words[1])).filter(position -> !shot.getConditions().containsKey(position)).toList()
                .forEach(position -> file.toggleCondition(position, null));
        addConditions(shot.getConditions());
        setVolatile(shot.isVolatile());
    }

    /**
     * Adds the conditions which are missing, or have another state.
     */
    void addConditions(Map<Position, String> conditions) {
        Map<Position, String> current = new HashMap<>();
        file.conditions().forEach(words -> current.put(Position.parse(words[1]), words[2]));
        conditions.forEach((position, state) -> {
            if (state.equals(current.get(position))) return;
            if (current.containsKey(position)) file.toggleCondition(position, null);
            file.toggleCondition(position, state);
        });
    }

    /**
     * @return the same mode in another file, only without its flight
     */
    Mode copyTo(Path path) {
        Mode copy = new Mode(file.copyTo(path));
        copy.file.remove("FLIGHT");
        return copy;
    }

    /**
     * @return whether the shot flies like the one already recorded
     */
    boolean isMeasured(Map<Position, String> states, Shot shot) {
        return !getFlight().isEmpty() && getStates().equals(states) && getGroups().equals(shot.getGroups());
    }

    String getName() {
        return file.getPath().getFileName().toString();
    }

    /**
     * @return also with the cannon
     */
    String getFullName() {
        return file.getPath().getParent().getFileName() + ": " + getName();
    }

    /**
     * @return the block clicked at the end, null if the cannon fires on its own
     */
    Position getTrigger() {
        return file.untilShot().reduce((previous, next) -> next)
                .filter(words -> words[0].equals("TRIGGER"))
                .map(words -> Position.parse(words[1]))
                .orElse(null);
    }

    /**
     * @return ticks until the cannon can be loaded again, empty if it is abandoned afterwards
     */
    OptionalInt getCannonTimeout() {
        String timeout = file.get(CANNON_TIMEOUT);
        return timeout == null || timeout.equals(NEVER) ? OptionalInt.empty() : OptionalInt.of(Integer.parseInt(timeout));
    }

    void setCannonTimeout(int ticks) {
        if (getCannonTimeout().isPresent()) file.set(CANNON_TIMEOUT, String.valueOf(ticks));
    }

    /**
     * @param ticks until the TNT should have left the cannon
     */
    void setShotTimeout(int ticks) {
        file.set(SHOT_TIMEOUT, String.valueOf(ticks), "PLACE", "TRIGGER");
    }

    /**
     * @return whether the cannon may explode if its mode is changed while it is loaded
     */
    boolean isVolatile() {
        return file.commands("VOLATILE").findAny().isPresent();
    }

    void setVolatile(boolean isVolatile) {
        if (isVolatile == isVolatile()) return;
        if (isVolatile) {
            file.addBelow("VOLATILE", GENERAL);
        } else {
            file.remove("VOLATILE");
        }
    }

    int getPriority() {
        String priority = file.get(SHOT_PRIORITY);
        return priority == null ? 0 : Integer.parseInt(priority);
    }

    void setPriority(int priority) {
        file.set(SHOT_PRIORITY, String.valueOf(priority));
    }

    /**
     * @return how important it is to look whether the TNT has left, by default a bit less than the shot itself
     */
    int getCheckPriority() {
        String priority = file.get(CHECK_PRIORITY);
        return priority == null ? getPriority() - 1 : Integer.parseInt(priority);
    }

    void setCheckPriority(int priority) {
        if (priority == getPriority() - 1) {
            // Continues to follow the other one
            file.remove(CHECK_PRIORITY);
        } else {
            file.set(CHECK_PRIORITY, String.valueOf(priority), "PRIORITY");
        }
    }

    /**
     * @return the block to click in the recorder for a cannon without a trigger, null if there is none
     */
    Position getMarker() {
        String marker = file.get(MARKER);
        return marker == null ? null : Position.parse(marker);
    }

    void setMarker(Position marker) {
        file.set(MARKER, marker.toString(), GENERAL);
    }

    boolean mayMiss() {
        return file.commands(MAY_MISS).findAny().isPresent();
    }

    void setMayMiss(boolean mayMiss) {
        if (mayMiss == mayMiss()) return;
        if (mayMiss) {
            file.addBelow(MAY_MISS, GENERAL);
        } else {
            file.remove(MAY_MISS);
        }
    }

    /**
     * @param command START or END in ticks since the beginning of the fight, SHOTS HARD or SHOTS SOFT
     * @return 0 if there is no limit
     */
    int getLimit(String command) {
        String ticks = file.get(command);
        return ticks == null ? 0 : Integer.parseInt(ticks);
    }

    /**
     * @return the same for all modes which share their shot limits, null if there are no others
     */
    String getLink() {
        return file.get(LINK);
    }

    void setLink(String link) {
        if (link == null) {
            file.remove(LINK);
        } else {
            file.set(LINK, link, GENERAL);
        }
    }

    void setLimit(String command, int limit) {
        if (limit == 0) {
            file.remove(command);
        } else {
            file.set(command, String.valueOf(limit), GENERAL);
        }
    }

    /**
     * @return the settings, for repeated clicks everything behind the position like {@code UNTIL 4,3,1 lit=true 20}
     */
    Map<Position, String> getStates() {
        Map<Position, String> states = new LinkedHashMap<>();
        file.untilShot().filter(words -> words[0].equals("CHANGE") || RecipeFile.isRepeated(words))
                .forEach(words -> states.put(Position.parse(words[1]), String.join(" ", List.of(words).subList(2, words.length))));
        return states;
    }

    /**
     * @return the settings which are clicked until another block is as wanted
     */
    Map<Position, Cannon.Repeated> getRepeated() {
        Map<Position, Cannon.Repeated> repeated = new HashMap<>();
        getStates().forEach((position, state) -> {
            if (state.startsWith(UNTIL)) repeated.put(position, Cannon.Repeated.parse(state));
        });
        return repeated;
    }

    void addState(Position position, String state) {
        if (getStates().containsKey(position)) return;
        file.addAbove(writeState(position, state), "CHANGE", "PLACE", "WAIT", "TRIGGER", "TIMEOUT");
    }

    void removeState(Position position) {
        file.remove("CHANGE", position);
        file.removeRepeated(position);
    }

    List<Position> getFlight() {
        return file.commands("FLIGHT").flatMap(words -> Stream.of(words).skip(1)).map(Position::parse).toList();
    }

    void setFlight(List<Position> flight) {
        file.set("FLIGHT", flight.stream().map(Position::toString).collect(Collectors.joining(" ")), "PRIORITY");
    }

    /**
     * @return the TNT which can be placed at once, separated by waits
     */
    List<Shot.Group> getGroups() {
        List<Shot.Group> groups = new ArrayList<>();
        Set<Position> tnt = new LinkedHashSet<>();
        int wait = 0;
        for (String[] words : file.untilShot().toList()) {
            if (words[0].equals("PLACE") && words[1].equals("TNT")) {
                tnt.addAll(Position.box(Position.parse(words[2]), Position.parse(words[words.length - 1])));
            } else if (words[0].equals("WAIT")) {
                if (!tnt.isEmpty()) {
                    groups.add(new Shot.Group(wait, tnt));
                    tnt = new LinkedHashSet<>();
                    wait = 0;
                }
                wait += groups.isEmpty() ? 0 : RecipeFile.ticks(words);
            }
        }
        if (!tnt.isEmpty()) groups.add(new Shot.Group(wait, tnt));
        return groups;
    }

    void mark(CrewMarkers markers, String cannon) {
        markConditions(markers);
        getStates().forEach((position, state) -> markers.add(Kind.SETTING, position, state));
        markers.add(getGroups());
        markHit(markers, cannon);
    }

    void markConditions(CrewMarkers markers) {
        file.markRepeated(markers);
        file.conditions().forEach(words -> markers.add(Kind.REQUIRE, Position.parse(words[1]), words[2]));
    }

    void markHit(CrewMarkers markers, String cannon) {
        if (!getFlight().isEmpty()) markers.add(Kind.HIT, getFlight().getLast(), cannon + ": " + getName());
    }
}
