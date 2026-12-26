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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A file of a recipe with one command per line. Only the affected lines are changed, everything written by hand stays.
 * The commands are described at the RecipeFile of the FightSystem.
 */
class RecipeFile {

    private static final Set<String> USES = Set.of("TRIGGER", "CHANGE");
    /** Everything a mode does begins with one of these */
    private static final Set<String> CHANGES = Set.of("CHANGE", "PLACE", "WAIT", "TRIGGER", "AFTER", "TIMEOUT");
    private static final Set<String> STEPS = Set.of("REQUIRE", "CHANGE", "PLACE", "WAIT", "TRIGGER");
    /** How long most machines need to react */
    static final int DEFAULT_INTERVAL = 20;
    private static final String AFTER_SHOT = "AFTER SHOT";

    @Getter
    private Path path;
    private final List<String> lines;
    private boolean changed = false;

    RecipeFile(Path path, List<String> lines) {
        this.path = path;
        this.lines = new ArrayList<>(lines);
    }

    /**
     * @return an empty file if it does not exist yet
     */
    static RecipeFile read(Path path) throws IOException {
        return new RecipeFile(path, Files.exists(path) ? Files.readAllLines(path) : List.of());
    }

    void save() throws IOException {
        if (!changed) return;
        Files.createDirectories(path.getParent());
        Files.write(path, lines);
        changed = false;
    }

    /**
     * Has the file written to another path with the next save, the old one is not deleted.
     */
    void moveTo(Path path) {
        this.path = path;
        changed = true;
    }

    RecipeFile copyTo(Path path) {
        RecipeFile copy = new RecipeFile(path, lines);
        copy.changed = true;
        return copy;
    }

    void replaceAll(List<String> replacement) {
        lines.clear();
        lines.addAll(replacement);
        changed = true;
    }

    /**
     * @return the words of the line, comments and empty lines have a meaningless first one
     */
    private static String[] words(String line) {
        return line.trim().split("\\s+");
    }

    private static boolean isCommand(String[] words) {
        return !words[0].isEmpty() && !words[0].startsWith("#");
    }

    /**
     * @return the words of all lines, the first one is the command
     */
    Stream<String[]> commands() {
        return lines.stream().map(RecipeFile::words).filter(RecipeFile::isCommand);
    }

    Stream<String[]> commands(String command) {
        return commands().filter(words -> is(words, command));
    }

    /**
     * @param command can have several words, like {@code TIMEOUT SHOT}
     */
    private static boolean is(String[] words, String command) {
        return (String.join(" ", words) + " ").startsWith(command + " ");
    }

    /**
     * @return the first word after the command or null if the command is missing
     */
    String get(String command) {
        return commands(command).findFirst().map(words -> words[command.split(" ").length]).orElse(null);
    }

    private int find(Predicate<String[]> predicate) {
        for (int i = 0; i < lines.size(); i++) {
            if (predicate.test(words(lines.get(i)))) return i;
        }
        return -1;
    }

    /**
     * Changes the value of a command, or adds it below the last of the given ones.
     */
    void set(String command, String value, String... above) {
        int index = find(words -> is(words, command));
        if (index == -1) {
            addBelow(command + " " + value, above);
        } else if (!lines.get(index).trim().equals(command + " " + value)) {
            lines.set(index, command + " " + value);
            changed = true;
        }
    }

    /**
     * Adds the line below the last one with one of the commands, or at the beginning.
     */
    void addBelow(String line, String... commands) {
        int index = lines.size() - 1;
        while (index >= 0 && !List.of(commands).contains(words(lines.get(index))[0])) {
            index--;
        }
        lines.add(index + 1, line);
        changed = true;
    }

    /**
     * Adds the line above the first one with one of the commands, or at the end.
     */
    void addAbove(String line, String... commands) {
        int index = find(words -> List.of(commands).contains(words[0]));
        lines.add(index == -1 ? lines.size() : index, line);
        changed = true;
    }

    void remove(String command) {
        changed |= lines.removeIf(line -> is(words(line), command));
    }

    /**
     * @return the commands of the shot itself
     */
    Stream<String[]> untilShot() {
        return commands().takeWhile(words -> !isAfterShot(words));
    }

    private static boolean isAfterShot(String[] words) {
        return is(words, AFTER_SHOT) || is(words, "TIMEOUT");
    }

    private int shotEnd() {
        int end = find(RecipeFile::isAfterShot);
        return end == -1 ? lines.size() : end;
    }

    /**
     * Replaces how the cannon is loaded with TNT, everything else stays.
     */
    void replaceTnt(List<String> replacement) {
        int first = find(words -> is(words, "PLACE TNT"));
        int last = shotEnd() - 1;
        while (!is(words(lines.get(last)), "PLACE TNT")) {
            last--;
        }
        lines.subList(first, last + 1).removeIf(line -> is(words(line), "PLACE TNT") || is(words(line), "WAIT"));
        lines.addAll(first, replacement);
        changed = true;
    }

    static List<String> placeTnt(Collection<Position> tnt) {
        return Position.boxes(tnt).stream()
                .map(box -> "PLACE TNT " + box[0] + (box[0].equals(box[1]) ? "" : " " + box[1]))
                .toList();
    }

    /**
     * Combines TNT to boxes which is placed directly after each other, so that everything in between stays.
     */
    void combineTnt() {
        for (int first = 0; first < lines.size(); first++) {
            Set<Position> tnt = new LinkedHashSet<>();
            int end = first;
            for (; end < lines.size() && is(words(lines.get(end)), "PLACE TNT"); end++) {
                String[] words = words(lines.get(end));
                tnt.addAll(Position.box(Position.parse(words[2]), Position.parse(words[words.length - 1])));
            }
            if (tnt.isEmpty()) continue;

            List<String> current = lines.subList(first, end);
            List<String> combined = placeTnt(tnt);
            if (!current.stream().map(String::trim).toList().equals(combined)) {
                current.clear();
                lines.addAll(first, combined);
                changed = true;
            }
            first += combined.size() - 1;
        }
    }

    boolean remove(String command, Position position) {
        boolean removed = lines.subList(0, shotEnd()).removeIf(line -> isAt(words(line), command, position));
        changed |= removed;
        return removed;
    }

    /**
     * @return the requirements above everything which changes something, they decide whether the mode can be used
     */
    Stream<String[]> conditions() {
        return commands().takeWhile(words -> !CHANGES.contains(words[0])).filter(words -> words[0].equals("REQUIRE"));
    }

    /**
     * Adds a condition, or removes the one at the position.
     *
     * @return whether there is one now
     */
    boolean toggleCondition(Position position, String state) {
        boolean exists = conditions().anyMatch(words -> isAt(words, "REQUIRE", position));
        if (exists) {
            // Further down it has another meaning, but the conditions are always first
            lines.remove(find(words -> isAt(words, "REQUIRE", position)));
        } else {
            addAbove("REQUIRE " + position + " " + state, CHANGES.toArray(String[]::new));
        }
        changed = true;
        return !exists;
    }

    private static boolean isAt(String[] words, String command, Position position) {
        return words[0].equals(command) && Position.parse(words[1]).equals(position);
    }

    /**
     * @param state to change the block to, null to click it once
     */
    void addUse(Position position, String state) {
        if (!lines.isEmpty() && !USES.contains(words(lines.getLast())[0])) lines.add("");
        lines.add(state == null ? "TRIGGER " + position : "CHANGE " + position + " " + state);
        changed = true;
    }

    List<Position> getUses() {
        return commands().filter(words -> USES.contains(words[0])).map(words -> Position.parse(words[1])).toList();
    }

    void removeUse(Position position) {
        USES.forEach(command -> remove(command, position));
    }

    static boolean isRepeated(String[] words) {
        return words[0].equals("TRIGGER") && words.length > 2 && words[2].equals("UNTIL");
    }

    /**
     * @return everything clicked until another block has a state
     */
    Stream<String[]> repeated() {
        return commands().filter(RecipeFile::isRepeated);
    }

    /**
     * Clicks the block until another one is as wanted, instead of using it once.
     *
     * @param target position and state of the other block
     */
    void repeatUse(Position position, String target) {
        int index = findUse(position);
        // Somebody else may have removed it
        if (index == -1) return;

        lines.set(index, "TRIGGER " + position + " UNTIL " + target + " " + DEFAULT_INTERVAL);
        changed = true;
    }

    void removeRepeated(Position position) {
        changed |= lines.subList(0, shotEnd()).removeIf(line -> isRepeated(words(line)) && isAt(words(line), "TRIGGER", position));
    }

    /**
     * @param ticks to wait after every click
     */
    void setInterval(Position position, int ticks) {
        int index = find(words -> isRepeated(words) && isAt(words, "TRIGGER", position));
        if (index == -1) return;

        String line = lines.get(index).trim();
        lines.set(index, line.substring(0, line.lastIndexOf(' ') + 1) + ticks);
        changed = true;
    }

    /**
     * @return ticks to wait after every click, empty if the block is not clicked repeatedly
     */
    OptionalInt getInterval(Position position) {
        return repeated().filter(words -> isAt(words, "TRIGGER", position)).mapToInt(words -> Integer.parseInt(words[5])).findFirst();
    }

    /**
     * Marks the blocks which decide how often something is clicked.
     */
    void markRepeated(CrewMarkers markers) {
        repeated().forEach(words -> markers.add(Kind.REQUIRE, Position.parse(words[3]), words[4]));
    }

    private int findUse(Position position) {
        return find(words -> USES.contains(words[0]) && Position.parse(words[1]).equals(position));
    }

    /**
     * @return index of the wait directly above the line or -1
     */
    private int findWait(int line) {
        int index = line - 1;
        while (index >= 0 && !isCommand(words(lines.get(index)))) {
            index--;
        }
        return index >= 0 && words(lines.get(index))[0].equals("WAIT") ? index : -1;
    }

    static String wait(int ticks) {
        return ticks == 0 ? "WAIT" : "WAIT " + ticks;
    }

    private void setWaitAbove(int line, int ticks) {
        int index = findWait(line);
        if (index == -1) {
            lines.add(line, wait(ticks));
        } else {
            lines.set(index, wait(ticks));
        }
        changed = true;
    }

    /**
     * @param ticks null for no wait
     */
    void waitBeforeTnt(Integer ticks) {
        int tnt = find(words -> is(words, "PLACE TNT"));
        if (ticks != null) {
            setWaitAbove(tnt, ticks);
        } else if (findWait(tnt) != -1) {
            lines.remove(findWait(tnt));
            changed = true;
        }
    }

    /**
     * @return null if there is no wait
     */
    Integer getWaitBeforeTnt() {
        int index = findWait(find(words -> is(words, "PLACE TNT")));
        return index == -1 ? null : ticks(words(lines.get(index)));
    }

    /**
     * Replaces how the block is set for the shot.
     *
     * @return false if it is not set yet
     */
    boolean replaceSetting(Position position, String line) {
        for (int i = shotEnd() - 1; i >= 0; i--) {
            String[] words = words(lines.get(i));
            if (!isAt(words, "CHANGE", position) && !(isRepeated(words) && isAt(words, "TRIGGER", position))) continue;

            lines.set(i, line);
            changed = true;
            return true;
        }
        return false;
    }

    /**
     * Only for modes with a trigger, like the next one.
     */
    void waitBeforeTrigger(int ticks) {
        setWaitAbove(findTrigger(), ticks);
    }

    int getWaitBeforeTrigger() {
        int index = findWait(findTrigger());
        return index == -1 ? 0 : ticks(words(lines.get(index)));
    }

    private int findTrigger() {
        int index = shotEnd() - 1;
        while (!words(lines.get(index))[0].equals("TRIGGER")) {
            index--;
        }
        return index;
    }

    /**
     * @return all lines where something is done by their index
     */
    SortedMap<Integer, String> getSteps() {
        SortedMap<Integer, String> steps = new TreeMap<>();
        for (int i = 0; i < lines.size(); i++) {
            if (STEPS.contains(words(lines.get(i))[0])) steps.put(i, lines.get(i).trim());
        }
        return steps;
    }

    /**
     * @param expected nothing is done if somebody else changed the line in the meantime
     */
    void replaceStep(int index, String expected, String... replacement) {
        if (index >= lines.size() || !lines.get(index).trim().equals(expected)) return;

        lines.remove(index);
        lines.addAll(index, List.of(replacement));
        changed = true;
    }

    /**
     * @return indices of the triggers which could fire while somebody is still loading, because there is no wait above
     */
    Set<Integer> getMissingWaits() {
        Set<Integer> missing = new HashSet<>();
        boolean loading = false;
        for (int i = 0; i < shotEnd(); i++) {
            String[] words = words(lines.get(i));
            if (words[0].equals("WAIT") || words[0].equals("REQUIRE")) {
                loading = false;
            } else if (is(words, "PLACE TNT")) {
                loading = true;
            } else if (words[0].equals("TRIGGER") && !isRepeated(words) && loading) {
                missing.add(i);
            }
        }
        return missing;
    }

    /**
     * @param wait can be without a time
     */
    static int ticks(String[] wait) {
        return wait.length == 1 ? 0 : Integer.parseInt(wait[1]);
    }

    int getWait(Position position) {
        int index = findWait(findUse(position));
        return index == -1 ? 0 : ticks(words(lines.get(index)));
    }

    void setWait(Position position, int ticks) {
        // Somebody else may have removed it
        if (findUse(position) == -1) return;

        int index = findWait(findUse(position));
        if (index != -1) lines.remove(index);
        if (ticks > 0) lines.add(index == -1 ? findUse(position) : index, wait(ticks));
        changed = true;
    }
}
