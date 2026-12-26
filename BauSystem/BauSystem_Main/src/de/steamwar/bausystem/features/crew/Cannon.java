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
import lombok.Setter;

import java.nio.file.Path;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.stream.IntStream;

/**
 * A cannon and all the shots it can do, named after its directory.
 */
@Getter
class Cannon {

    private static final int DEFAULT_TIMEOUT = 200;

    /**
     * A block clicked until the target is as wanted, which can be another one in every mode.
     */
    record Repeated(Position target, int ticks) {

        /**
         * @param setting the whole setting of a mode
         */
        static Repeated parse(String setting) {
            String[] words = setting.split(" ");
            return new Repeated(Position.parse(words[1]), Integer.parseInt(words[3]));
        }

        /**
         * @return the whole setting for a state of the target
         */
        String until(String state) {
            return Mode.UNTIL + target + " " + state + " " + ticks;
        }
    }

    private Path directory;
    /** Null if the cannon fires on its own */
    private final Position trigger;
    /** Where to click on a cannon without a trigger, null if there is no such block. Bots do not use it */
    private Position marker;
    private int timeout;
    /** Blocks which differ between the modes */
    private final Set<Position> settings = new LinkedHashSet<>();
    private final List<Mode> modes;
    /** The one currently recorded, null if there is none */
    @Setter
    private Shot shot;

    /**
     * @param trigger for the next modes, existing ones may have another one
     */
    Cannon(Path directory, Position trigger, List<Mode> modes) {
        this.directory = directory;
        this.trigger = trigger;
        this.modes = new ArrayList<>(modes);
        this.timeout = modes.stream().map(Mode::getCannonTimeout).flatMapToInt(OptionalInt::stream).findFirst().orElse(DEFAULT_TIMEOUT);
        this.marker = modes.stream().map(Mode::getMarker).filter(Objects::nonNull).findFirst().orElse(null);
        modes.forEach(mode -> settings.addAll(mode.getStates().keySet()));
    }

    /**
     * Finds out for every block which is clicked repeatedly how it is most likely meant for a new mode. Usually every mode has its
     * own lamp, so the one which is lit now is better than another one which is not.
     *
     * @param isNow whether a block has a state at the moment
     */
    Map<Position, Repeated> getRepeated(BiPredicate<Position, String> isNow) {
        Map<Position, Repeated> repeated = new HashMap<>();
        Map<Position, Integer> ranks = new HashMap<>();
        modes.forEach(mode -> mode.getStates().forEach((position, setting) -> {
            if (!setting.startsWith(Mode.UNTIL)) return;

            Repeated candidate = Repeated.parse(setting);
            String state = setting.split(" ")[2];
            int rank = !isNow.test(candidate.target(), state) ? 0 : state.endsWith("=true") ? 2 : 1;
            if (rank <= ranks.getOrDefault(position, -1)) return;
            ranks.put(position, rank);
            repeated.put(position, candidate);
        }));
        return repeated;
    }

    String getName() {
        return directory.getFileName().toString();
    }

    boolean isTrigger(Position position) {
        return position.equals(trigger) || modes.stream().anyMatch(mode -> position.equals(mode.getTrigger()));
    }

    /**
     * @return whether a click on the block means the cannon
     */
    boolean isClickedAt(Position position) {
        return position.equals(marker) || isTrigger(position);
    }

    void setMarker(Position position) {
        marker = position;
        modes.forEach(mode -> mode.setMarker(position));
    }

    void setTimeout(int ticks) {
        timeout = ticks;
        modes.forEach(mode -> mode.setCannonTimeout(ticks));
    }

    /**
     * @param original state in the untouched schematic, all existing modes were recorded with it
     */
    void addSetting(Position position, String original) {
        settings.add(position);
        modes.forEach(mode -> mode.addState(position, original));
    }

    void removeSetting(Position position) {
        settings.remove(position);
        modes.forEach(mode -> mode.removeState(position));
    }

    void moveTo(Path directory) {
        this.directory = directory;
        modes.forEach(mode -> mode.getFile().moveTo(directory.resolve(mode.getName())));
    }

    /**
     * Saves the shot as the edited mode or as a new one, with everything added and removed in the meantime.
     *
     * @param states of all settings for this shot
     * @param original gets the state in the untouched schematic by the position and current state
     */
    Mode save(Map<Position, String> states, Shot shot, BiFunction<Position, String, String> original) {
        shot.getRemoved().forEach(this::removeSetting);
        states.forEach((position, state) -> {
            if (!settings.contains(position)) addSetting(position, original(position, state, original));
        });

        Mode saved = shot.getEdited();
        // Somebody else may have removed it
        if (modes.contains(saved) && !shot.isCopy()) {
            saved.update(states, shot);
        } else {
            saved = addMode(states, shot);
        }

        shot.getBefore().keySet().stream()
                .filter(position -> states.containsKey(position) && settings.contains(position) && !isTrigger(position))
                .filter(position -> isUnused(position, original(position, states.get(position), original)))
                .forEach(this::removeSetting);
        return saved;
    }

    private static String original(Position position, String state, BiFunction<Position, String, String> original) {
        if (!state.startsWith(Mode.UNTIL)) return original.apply(position, state);

        Repeated repeated = Repeated.parse(state);
        return repeated.until(original.apply(repeated.target(), state.split(" ")[2]));
    }

    /**
     * @return whether no mode ever changes the block
     */
    private boolean isUnused(Position position, String original) {
        return !original.startsWith(Mode.UNTIL) && modes.stream().allMatch(mode -> original.equals(mode.getStates().get(position)) && Collections.frequency(mode.getFile().getUses(), position) == 1);
    }

    /**
     * @return the new mode, or the existing one with the same settings and TNT
     */
    Mode addMode(Map<Position, String> states, Shot shot) {
        for (Mode mode : modes) {
            if (!mode.getStates().equals(states) || !tnt(mode.getGroups()).equals(tnt(shot.getGroups()))) continue;

            if (!mode.getGroups().equals(shot.getGroups())) mode.getFile().replaceTnt(Mode.writeTnt(shot));
            if (shot.isVolatile()) mode.setVolatile(true);
            if (shot.getBeforeTnt() != null) mode.getFile().waitBeforeTnt(shot.getBeforeTnt());
            if (shot.getBeforeTrigger() != null && mode.getTrigger() != null) mode.getFile().waitBeforeTrigger(shot.getBeforeTrigger());
            mode.addConditions(shot.getConditions());
            return mode;
        }

        if (shot.isCopy() && modes.contains(shot.getEdited())) {
            Mode copy = shot.getEdited().copyTo(directory.resolve(unusedName()));
            copy.update(states, shot);
            modes.add(copy);
            return copy;
        }

        Mode added = new Mode(new RecipeFile(directory.resolve(unusedName()), List.of()));
        added.getFile().replaceAll(Mode.write(states, shot, trigger, timeout));
        if (marker != null) added.setMarker(marker);
        added.setVolatile(shot.isVolatile());
        added.addConditions(shot.getConditions());
        modes.add(added);
        return added;
    }

    private static List<Set<Position>> tnt(List<Shot.Group> groups) {
        return groups.stream().map(Shot.Group::tnt).toList();
    }

    private String unusedName() {
        return IntStream.iterate(1, number -> number + 1)
                .mapToObj(number -> "Mode " + number)
                .filter(unused -> modes.stream().noneMatch(mode -> mode.getName().equalsIgnoreCase(unused)))
                .findFirst()
                .orElseThrow();
    }

    void mark(CrewMarkers markers) {
        markTrigger(markers);
        modes.forEach(mode -> mode.getStates().forEach((position, state) -> markers.add(Kind.SETTING, position, getName() + ": " + state)));
        markTnt(markers);
    }

    void markTrigger(CrewMarkers markers) {
        if (trigger != null) markers.add(Kind.TRIGGER, trigger, getName());
        if (marker != null) markers.add(Kind.MARKER, marker, getName());
        modes.stream().map(Mode::getTrigger).filter(Objects::nonNull).forEach(position -> markers.add(Kind.TRIGGER, position, getName()));
    }

    /**
     * Marks the conditions, TNT and hits of all modes.
     */
    void markTnt(CrewMarkers markers) {
        Set<Position> tnt = new LinkedHashSet<>();
        for (Mode mode : modes) {
            mode.markConditions(markers);
            mode.getGroups().forEach(group -> tnt.addAll(group.tnt()));
            mode.markHit(markers, getName());
        }
        tnt.forEach(position -> markers.add(Kind.TNT, position));
        // One label is enough to recognize the cannon
        tnt.stream().findFirst().ifPresent(position -> markers.add(Kind.TNT, position, getName()));
    }
}
