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

package de.steamwar.fightsystem.ai.crew;

import de.steamwar.fightsystem.ai.nav.Cell;
import lombok.Getter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * A file of a {@link CrewRecipe} with one command per line. Everything between two {@code WAIT}s is done in any order, {@code REQUIRE} also has one below it, and the settings of {@code VOLATILE} modes.
 */
class RecipeFile {

    static final Set<String> SETUP = Set.of("DISABLED", "REVISION", "BOTS", "CHEST", "POST", "TRIGGER", "CHANGE", "WAIT");
    static final Set<String> STARTER = Set.of("TRIGGER", "CHANGE", "WAIT");
    static final Set<String> MODE = Set.of(
            "PRIORITY SHOT", "PRIORITY CHECK", "SHOTS HARD", "SHOTS SOFT", "START", "END", "MAY MISS", "FLIGHT", "VOLATILE", "MARKER", "LINK",
            "REQUIRE", "TRIGGER", "CHANGE", "PLACE TNT", "PLACE BLOCK", "PLACE AIR", "WAIT", "AFTER SHOT", "TIMEOUT SHOT", "TIMEOUT CANNON"
    );
    /** Also possible for blocks which cannot be clicked */
    private static final String VISIBLE_STATES = "AIR|BLOCK|\\w+=\\w+";
    private static final Set<String> AFTER_SHOT = Set.of("TRIGGER", "CHANGE", "PLACE BLOCK", "PLACE AIR", "WAIT");

    @Getter
    private int revision = 0;
    @Getter
    private int maxBots = 1;
    @Getter
    private final List<Cell> chests = new ArrayList<>();
    @Getter
    private final List<Cell> posts = new ArrayList<>();

    /** The default of the check priority is one less than the other one */
    private final Job.JobBuilder job = Job.builder().checkPriority(-1);
    private final Set<String> used = new HashSet<>();
    private final List<Job.Step> shot = new ArrayList<>();
    private final List<Job.Step> afterShot = new ArrayList<>();
    private List<Job.Step> steps = shot;
    private int delay = 0;
    private boolean isVolatile;
    private List<Action> group = new ArrayList<>();

    /**
     * @param allowed the commands which make sense there
     * @throws IllegalArgumentException naming the wrong line
     */
    static RecipeFile read(Path path, Set<String> allowed) throws IOException {
        RecipeFile file = new RecipeFile();
        List<String> lines = Files.readAllLines(path);
        file.isVolatile = lines.stream().anyMatch(line -> line.trim().equals("VOLATILE"));
        for (int i = 0; i < lines.size(); i++) {
            String line = String.join(" ", lines.get(i).trim().split("\\s+"));
            if (line.isEmpty() || line.startsWith("#")) continue;

            try {
                String command = allowed.stream()
                        .filter(known -> (line + " ").startsWith(known + " "))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Expected one of " + allowed));
                file.run(command, line.substring(command.length()).trim().split(" "));
            } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                throw new IllegalArgumentException(path + ":" + (i + 1) + ": " + line, e);
            }
        }
        file.finishGroup();
        return file;
    }

    /**
     * @return null if there is nothing to do
     */
    Job job(String station, String name) {
        return shot.isEmpty() ? null : job.station(station).name(name).steps(shot).afterShot(afterShot).build();
    }

    boolean uses(String command) {
        return used.contains(command);
    }

    private void run(String command, String[] args) {
        checkOrder(command);
        // Nothing else is done before the requirements are fulfilled
        if (!command.equals("REQUIRE") && !group.isEmpty() && group.getLast().kind() == Action.Kind.REQUIRE) finishGroup();

        // Changing them next to TNT may set it off
        if (isVolatile && command.equals("PLACE TNT") && group.stream().anyMatch(action -> action.kind() == Action.Kind.CHANGE || action.until() != null)) finishGroup();

        used.add(command);
        switch (command) {
            case "DISABLED" -> {
                // Only asked for with uses
            }
            case "REVISION" -> revision = number(args[0], 0);
            case "BOTS" -> maxBots = number(args[0], 0);
            case "CHEST" -> chests.add(Cell.parse(args[0]));
            case "POST" -> posts.add(Cell.parse(args[0]));
            case "PRIORITY SHOT" -> {
                int priority = Integer.parseInt(args[0]);
                job.priority(priority);
                if (!uses("PRIORITY CHECK")) job.checkPriority(priority - 1);
            }
            case "PRIORITY CHECK" -> job.checkPriority(Integer.parseInt(args[0]));
            case "SHOTS HARD" -> job.hardLimit(number(args[0], 1));
            case "SHOTS SOFT" -> job.softLimit(number(args[0], 1));
            case "LINK" -> {
                if (args.length != 1 || args[0].isEmpty()) throw new IllegalArgumentException("Expected one word");
                job.link(args[0]);
            }
            case "START" -> job.start(number(args[0], 0));
            case "END" -> job.end(number(args[0], 0));
            case "MAY MISS" -> job.mayMiss(true);
            case "FLIGHT" -> job.flight(Stream.of(args).map(Cell::parse).toList());
            // Only for people working on the recipe
            case "MARKER" -> Cell.parse(args[0]);
            case "VOLATILE" -> job.dangerous(true);
            case "WAIT" -> {
                finishGroup();
                delay += args[0].isEmpty() ? 0 : number(args[0], 0);
            }
            case "AFTER SHOT" -> {
                finishGroup();
                delay = 0;
                steps = afterShot;
            }
            case "TIMEOUT SHOT" -> job.shotTimeout(number(args[0], 0));
            case "TIMEOUT CANNON" -> job.cannonTimeout(args[0].equals("NEVER") ? Job.NEVER : number(args[0], 0));
            case "REQUIRE" -> group.add(withState(Action.Kind.REQUIRE, args, VISIBLE_STATES));
            case "CHANGE" -> group.add(withState(Action.Kind.CHANGE, args, "\\w+=\\w+"));
            case "TRIGGER" -> group.addAll(triggers(args));
            default -> {
                Action.Kind kind = Action.Kind.valueOf(command.replace(' ', '_'));
                Cell.box(args[0], args[args.length - 1]).forEach(cell -> group.add(new Action(kind, cell)));
            }
        }
    }

    private void checkOrder(String command) {
        if (command.startsWith("TIMEOUT")) return;

        if (uses("TIMEOUT SHOT") || uses("TIMEOUT CANNON")) throw new IllegalArgumentException("Only another TIMEOUT may come after TIMEOUT");
        if (uses("AFTER SHOT") && !AFTER_SHOT.contains(command)) throw new IllegalArgumentException("Only " + AFTER_SHOT + " may come after AFTER SHOT");
    }

    private static List<Action> triggers(String[] args) {
        if (args.length < 3) return Cell.box(args[0], args[args.length - 1]).stream().map(cell -> new Action(Action.Kind.TRIGGER, cell)).toList();

        if (args.length != 5 || !args[1].equals("UNTIL") || !args[3].matches(VISIBLE_STATES)) throw new IllegalArgumentException("Expected UNTIL x,y,z state ticks");
        return List.of(new Action(Action.Kind.TRIGGER, Cell.parse(args[0]), null, new Action.Until(Cell.parse(args[2]), args[3], number(args[4], 0))));
    }

    private static Action withState(Action.Kind kind, String[] args, String states) {
        if (!args[1].matches(states)) throw new IllegalArgumentException("Expected a state like " + states);
        return new Action(kind, Cell.parse(args[0]), args[1]);
    }

    private static int number(String text, int minimum) {
        int number = Integer.parseInt(text);
        if (number < minimum) throw new IllegalArgumentException("Expected at least " + minimum);
        return number;
    }

    private void finishGroup() {
        if (group.isEmpty()) return;
        steps.add(new Job.Step(delay, List.copyOf(group)));
        group = new ArrayList<>();
        delay = 0;
    }
}
