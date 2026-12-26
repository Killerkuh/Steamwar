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
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class CrewRecipeTest {

    /** The CrewRecipeTest of the FightSystem checks that it is understood */
    private static final Path EXPECTED = Path.of("../../FightSystem/FightSystem_Core/testsrc/crews/1234");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static final Position DELAY = at("1,1,1");
    private static final Position MODE = at("1,1,2");

    private static Position at(String text) {
        return Position.parse(text);
    }

    private static Shot shot(String... positions) {
        Shot shot = new Shot();
        for (String position : positions) {
            shot.place(at(position));
        }
        return shot;
    }

    private static Map<Position, String> states(String delay) {
        Map<Position, String> states = new LinkedHashMap<>();
        states.put(DELAY, delay);
        states.put(MODE, "mode=subtract");
        return states;
    }

    private static CrewRecipe example() throws IOException {
        return CrewRecipe.read(EXPECTED);
    }

    private static Map<String, String> files(Path directory) throws IOException {
        Map<String, String> contents = new TreeMap<>();
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.filter(Files::isRegularFile).filter(file -> !file.endsWith(".DS_Store")).toList()) {
                contents.put(directory.relativize(file).toString(), Files.readString(file));
            }
        }
        return contents;
    }

    private Path copy() throws IOException {
        Path copy = folder.newFolder().toPath();
        for (Map.Entry<String, String> file : files(EXPECTED).entrySet()) {
            Files.createDirectories(copy.resolve(file.getKey()).getParent());
            Files.writeString(copy.resolve(file.getKey()), file.getValue());
        }
        return copy;
    }

    @Test
    public void createsDirectoryForTheFightSystem() throws IOException {
        Path directory = folder.getRoot().toPath().resolve("1234");
        CrewRecipe recipe = CrewRecipe.create(directory, "Test\nmachine");
        recipe.setRevision(3);
        assertTrue(recipe.toggle("CHEST", at("4,2,9")));
        assertTrue(recipe.toggle("POST", at("4,2,8")));
        assertFalse(recipe.toggle("POST", at("4,2,8")));

        recipe.getSetup().addUse(at("2,2,2"), null);
        recipe.getSetup().addUse(at("3,3,3"), "powered=true");
        recipe.getSetup().setWait(at("3,3,3"), 40);
        recipe.getStarters().addUse(at("8,1,1"), "powered=true");

        Cannon cannon = recipe.newCannon(at("7,1,1"));
        cannon.setTimeout(240);
        Shot far = shot("5,1,1", "5,3,1", "5,1,3", "5,2,1", "5,1,2");
        assertTrue(far.moveToEnd(at("5,2,1")));
        assertTrue(far.moveToEnd(at("5,3,1")));
        assertFalse(far.moveToEnd(at("5,2,1")));
        far.getLast().replace(at("5,3,1"), 12);
        Mode first = cannon.addMode(states("delay=3"), far);
        first.setFlight(List.of(at("5,1,-3"), at("5,0,-9")));
        first.setShotTimeout(80);
        cannon.addMode(states("delay=1"), shot("6,1,1"));
        recipe.getCannons().add(cannon);

        Cannon automatic = recipe.newCannon(null);
        Shot automaticShot = shot("9,1,1", "9,1,2");
        automaticShot.ensureLast(List.of());
        automatic.addMode(Map.of(), automaticShot);
        recipe.getCannons().add(automatic);

        recipe.save();
        assertEquals(files(EXPECTED), files(directory));
    }

    @Test
    public void nothingIsLostWhenRecordingContinues() throws IOException {
        Path directory = copy();
        Path mode = directory.resolve("cannons/Cannon 1/Mode 2");
        Path renamed = directory.resolve("cannons/Cannon 1/Short range");
        Files.delete(mode);
        List<String> byHand = List.of("# Only against shields", "PRIORITY SHOT 7", "PLACE AIR 3,3,3", "CHANGE 1,1,1 delay=1", "CHANGE 1,1,2 mode=subtract", "PLACE TNT 6,1,1", "TRIGGER 7,1,2", "TIMEOUT SHOT 70", "TIMEOUT CANNON NEVER");
        Files.write(renamed, byHand);

        CrewRecipe recipe = CrewRecipe.read(directory);
        Cannon cannon = recipe.cannon(at("7,1,2")).orElseThrow();
        assertEquals("Cannon 1", cannon.getName());
        Mode same = cannon.addMode(states("delay=1"), shot("6,1,1"));
        assertEquals("Short range", same.getName());
        cannon.setTimeout(300);
        recipe.save();
        assertEquals("Nothing has changed there", byHand, Files.readAllLines(renamed));
        assertTrue(Files.readString(directory.resolve("cannons/Cannon 1/Mode 1")).endsWith("TIMEOUT SHOT 80\nTIMEOUT CANNON 300\n"));

        same.setFlight(List.of(at("6,1,-1"), at("6,1,-9")));
        cannon.removeSetting(DELAY);
        recipe.save();
        assertEquals(List.of("# Only against shields", "PRIORITY SHOT 7", "FLIGHT 6,1,-1 6,1,-9", "PLACE AIR 3,3,3", "CHANGE 1,1,2 mode=subtract", "PLACE TNT 6,1,1", "TRIGGER 7,1,2", "TIMEOUT SHOT 70", "TIMEOUT CANNON NEVER"), Files.readAllLines(renamed));
    }

    @Test
    public void poweredTntIsPlacedAfterEverythingElse() {
        Shot shot = shot("9,1,1", "9,1,2", "9,1,3", "9,1,4");
        assertTrue(shot.moveToEnd(at("9,1,4")));
        shot.ensureLast(List.of(at("9,1,1"), at("9,1,2")));
        assertEquals(List.of(Set.of(at("9,1,3")), Set.of(at("9,1,4")), Set.of(at("9,1,1"), at("9,1,2"))), shot.getGroups().stream().map(Shot.Group::tnt).toList());

        // Already is one of the last
        shot.ensureLast(List.of(at("9,1,4")));
        assertEquals(3, shot.getGroups().size());

        Shot ignited = shot("9,1,1", "9,1,2");
        ignited.place(at("9,1,3"), 5);
        assertTrue(ignited.moveToEnd(at("9,1,1")));
        ignited.ensureLast(List.of(ignited.getNewest()));
        assertEquals(Set.of(at("9,1,3")), ignited.getGroups().getLast().tnt());

        Shot unpowered = shot("9,1,1", "9,1,2");
        unpowered.ensureLast(List.of());
        assertEquals(Set.of(at("9,1,2")), unpowered.getGroups().getLast().tnt());
    }

    @Test
    public void automaticCannonsAreClickedAtTheirMarker() throws IOException {
        Path directory = copy();
        CrewRecipe recipe = CrewRecipe.read(directory);
        Cannon cannon = recipe.getCannons().stream().filter(other -> other.getTrigger() == null).findFirst().orElseThrow();
        assertNull(cannon.getMarker());

        cannon.setMarker(at("9,2,1"));
        cannon.setMarker(at("9,3,1"));
        Mode added = cannon.addMode(states("delay=1"), shot("9,1,1"));
        assertEquals(at("9,3,1"), added.getMarker());
        assertNull(added.getTrigger());
        recipe.save();

        CrewRecipe saved = CrewRecipe.read(directory);
        assertEquals(cannon.getName(), saved.cannon(at("9,3,1")).orElseThrow().getName());
        assertTrue(saved.cannon(at("9,2,1")).isEmpty());
        assertFalse(saved.cannon(at("9,3,1")).orElseThrow().isTrigger(at("9,3,1")));

        CrewMarkers markers = new CrewMarkers();
        saved.cannon(at("9,3,1")).orElseThrow().markTrigger(markers);
        assertEquals(Set.of(Kind.MARKER), markers.getPositions().get(at("9,3,1")).keySet());
    }

    @Test
    public void linkedModesShareTheirShotLimits() throws IOException {
        Path directory = copy();
        CrewRecipe recipe = CrewRecipe.read(directory);
        List<Mode> modes = recipe.modes().toList();
        Mode first = modes.get(0);
        Mode second = modes.get(1);
        Mode automatic = modes.get(2);
        first.setLimit("SHOTS HARD", 5);
        first.setLimit("START", 100);
        automatic.setLimit("SHOTS HARD", 3);
        automatic.setLimit("END", 200);

        recipe.toggleLink(first, first);
        assertNull(first.getLink());
        recipe.toggleLink(first, automatic);
        recipe.setShotLimit(first, "SHOTS SOFT", 2);
        assertEquals(List.of(3, 2), Mode.SHOT_LIMITS.stream().map(first::getLimit).toList());
        assertEquals(List.of(3, 2), Mode.SHOT_LIMITS.stream().map(automatic::getLimit).toList());
        assertEquals("Not shared", List.of(100, 0, 0, 200), List.of(first.getLimit("START"), first.getLimit("END"), automatic.getLimit("START"), automatic.getLimit("END")));
        recipe.save();
        CrewRecipe saved = CrewRecipe.read(directory);
        assertEquals(2, saved.getLinked(saved.modes().findFirst().orElseThrow()).size());

        recipe.toggleLink(automatic, second);
        assertEquals("Several modes of a cannon", modes, recipe.getLinked(second));
        assertEquals(3, second.getLimit("SHOTS HARD"));
        recipe.toggleLink(second, first);
        assertEquals(List.of(second, automatic), recipe.getLinked(second));
        recipe.setShotLimit(second, "SHOTS HARD", 0);
        assertEquals(0, automatic.getLimit("SHOTS HARD"));
        assertEquals("Keeps its limits", 3, first.getLimit("SHOTS HARD"));

        recipe.toggleLink(automatic, second);
        assertNull("Nothing left to share with", automatic.getLink());
        recipe.toggleLink(automatic, second);
        recipe.remove(recipe.getCannons().getFirst(), second);
        assertNull(automatic.getLink());
    }

    @Test
    public void disabledRecipesAreRecordedAsUsual() throws IOException {
        Path directory = copy();
        Path setup = directory.resolve("Setup");
        String enabled = Files.readString(setup);
        CrewRecipe recipe = CrewRecipe.read(directory);
        assertFalse(recipe.isDisabled());
        recipe.setDisabled(true);
        recipe.setDisabled(true);
        recipe.save();
        recipe = CrewRecipe.read(directory);
        assertTrue(recipe.isDisabled());
        recipe.setDisabled(false);
        recipe.save();
        assertEquals(enabled, Files.readString(setup));

        recipe.setDisabled(true);
        recipe.setRevision(9);
        recipe.setMaxBots(5);
        recipe.toggle("POST", at("9,9,9"));
        recipe.getSetup().addUse(at("8,8,8"), null);
        recipe.save();
        assertEquals(1, Files.readAllLines(setup).stream().filter(line -> line.equals("DISABLED")).count());
        assertEquals(9, CrewRecipe.read(directory).getRevision());
    }

    @Test
    public void changedOrderReplacesMode() throws IOException {
        CrewRecipe recipe = CrewRecipe.read(copy());
        Cannon cannon = recipe.getCannons().getLast();
        cannon.getModes().getFirst().getFile().set("PRIORITY SHOT", "4");
        cannon.getModes().getFirst().getFile().set("PRIORITY CHECK", "2", "PRIORITY");
        cannon.getModes().getFirst().getFile().set("SHOTS SOFT", "3", "PRIORITY");
        Shot shot = shot("9,1,1", "9,1,2");
        shot.ensureLast(List.of());
        shot.getLast().replace(at("9,1,2"), 8);
        Mode mode = cannon.addMode(Map.of(), shot);
        assertEquals(1, cannon.getModes().size());
        assertEquals(8, mode.getGroups().getLast().delay());
        assertEquals("3", mode.getFile().get("SHOTS SOFT"));
        assertEquals("2", mode.getFile().get("PRIORITY CHECK"));
        assertEquals("4", mode.getFile().get("PRIORITY SHOT"));

        shot.setVolatile(true);
        assertSame(mode, cannon.addMode(Map.of(), shot));
        assertTrue(mode.isVolatile());
        shot.setVolatile(false);
        shot.getLast().replace(at("9,1,2"), 9);
        cannon.addMode(Map.of(), shot);
        assertTrue("Only removed on purpose", mode.isVolatile());
        mode.setVolatile(false);
        assertFalse(mode.isVolatile());
    }

    @Test
    public void onlyTntIsReplacedByAnotherOrder() throws IOException {
        Path directory = copy();
        Path file = directory.resolve("cannons/Cannon 2/Mode 1");
        Files.write(file, List.of("# Shield has to be open", "START 600", "REQUIRE 1,1,1 open=true", "CHANGE 1,1,5 delay=2", "PLACE TNT 9,1,1", "WAIT 0", "PLACE TNT 9,1,2", "",
                "AFTER SHOT", "CHANGE 1,1,5 delay=1", "WAIT 9", "CHANGE 1,1,1 open=false", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"));
        CrewRecipe recipe = CrewRecipe.read(directory);
        Cannon cannon = recipe.getCannons().getLast();
        Mode mode = cannon.getModes().getFirst();
        assertEquals(Map.of(at("1,1,5"), "delay=2"), mode.getStates());

        Shot shot = shot("9,1,1", "9,1,2");
        shot.ensureLast(List.of());
        shot.getLast().replace(at("9,1,2"), 8);
        assertSame(mode, cannon.addMode(mode.getStates(), shot));
        cannon.removeSetting(at("1,1,5"));
        recipe.save();
        assertEquals(List.of("# Shield has to be open", "START 600", "REQUIRE 1,1,1 open=true", "PLACE TNT 9,1,1", "WAIT 8", "PLACE TNT 9,1,2", "",
                "AFTER SHOT", "CHANGE 1,1,5 delay=1", "WAIT 9", "CHANGE 1,1,1 open=false", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"), Files.readAllLines(file));
    }

    @Test
    public void onlyTheLastTriggerFires() throws IOException {
        Path directory = copy();
        Path salvo = directory.resolve("cannons/Cannon 1/Mode 1");
        Files.write(salvo, List.of("TRIGGER 1,1,8", "PLACE TNT 9,1,1", "WAIT 0", "PLACE TNT 9,1,2", "WAIT 4", "TRIGGER 7,1,1", "WAIT 6", "TRIGGER 7,1,2",
                "AFTER SHOT", "TRIGGER 1,1,8", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"));
        Files.write(directory.resolve("cannons/Cannon 2/Mode 1"), List.of("TRIGGER 1,1,8", "PLACE TNT 8,1,1", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"));
        CrewRecipe recipe = CrewRecipe.read(directory);
        Mode mode = recipe.getCannons().getFirst().getModes().getFirst();
        assertEquals(at("7,1,2"), mode.getTrigger());
        assertNull("Fires on its own", recipe.getCannons().getLast().getTrigger());

        mode.getFile().replaceTnt(List.of("PLACE TNT 9,1,1 9,1,2"));
        recipe.save();
        assertEquals(List.of("TRIGGER 1,1,8", "PLACE TNT 9,1,1 9,1,2", "WAIT 4", "TRIGGER 7,1,1", "WAIT 6", "TRIGGER 7,1,2",
                "AFTER SHOT", "TRIGGER 1,1,8", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"), Files.readAllLines(salvo));
    }

    @Test
    public void waitsAreOnlyAddedOnPurpose() throws IOException {
        Cannon cannon = CrewRecipe.read(copy()).getCannons().getFirst();
        Mode mode = cannon.addMode(states("delay=4"), shot("6,1,1"));
        RecipeFile file = mode.getFile();
        mode.setVolatile(true);
        assertEquals(List.of("PRIORITY SHOT 0", "VOLATILE", "", "CHANGE 1,1,1 delay=4", "CHANGE 1,1,2 mode=subtract", "PLACE TNT 6,1,1", "", "WAIT", "TRIGGER 7,1,1", "TIMEOUT SHOT 100", "TIMEOUT CANNON 240"), lines(file));
        assertEquals(Set.of(), file.getMissingWaits());

        Shot again = new Shot();
        assertTrue(again.toggleWait(5));
        assertFalse(again.toggleWait(5));
        assertTrue(again.toggleWait(5));
        again.place(at("6,1,1"));
        assertTrue(again.toggleWait(3));
        assertSame(mode, cannon.addMode(states("delay=4"), again));
        assertEquals(List.of("WAIT 5", "PLACE TNT 6,1,1", "", "WAIT 3", "TRIGGER 7,1,1"), lines(file).subList(5, 10));
        cannon.addMode(states("delay=4"), shot("6,1,1"));
        assertEquals("Not chosen again", "WAIT 3", lines(file).get(8));
        assertEquals(3, file.getWaitBeforeTrigger());
        file.waitBeforeTrigger(9);
        assertEquals("WAIT 9", lines(file).get(8));
        file.waitBeforeTrigger(3);

        assertEquals(List.of(3, 4, 5, 6, 8, 9), List.copyOf(file.getSteps().keySet()));
        file.replaceStep(8, "WAIT 3");
        file.replaceStep(4, "TRIGGER 7,1,1", "WAIT", "TRIGGER 7,1,1");
        assertEquals("Changed by somebody else", "CHANGE 1,1,2 mode=subtract", lines(file).get(4));
        assertEquals(Set.of(8), file.getMissingWaits());
        file.replaceStep(8, "TRIGGER 7,1,1", "WAIT", "TRIGGER 7,1,1");
        assertEquals(Set.of(), file.getMissingWaits());
    }

    private static List<String> lines(RecipeFile file) throws IOException {
        file.save();
        return Files.readAllLines(file.getPath());
    }

    @Test
    public void conditionsAreClicked() throws IOException {
        Path directory = copy();
        Path file = directory.resolve("cannons/Cannon 2/Mode 1");
        List<String> original = List.of("# Automatic", "PRIORITY SHOT 3", "", "PLACE TNT 9,1,1", "WAIT 0", "REQUIRE 1,1,1 open=true", "PLACE TNT 9,1,2", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200");
        Files.write(file, original);
        CrewRecipe recipe = CrewRecipe.read(directory);
        Mode mode = recipe.getCannons().getLast().getModes().getFirst();
        mode.setLimit("START", 600);
        mode.setLimit("END", 900);
        mode.setLimit("END", 1200);
        mode.setLimit("SHOTS HARD", 6);
        mode.setLimit("SHOTS SOFT", 2);
        assertEquals(6, mode.getLimit("SHOTS HARD"));
        assertEquals(List.of("START 600", "END 1200", "SHOTS HARD 6", "SHOTS SOFT 2"), lines(mode.getFile()).subList(2, 6));
        mode.setLimit("SHOTS HARD", 0);
        assertEquals("Only one of them is removed", 2, mode.getLimit("SHOTS SOFT"));
        mode.setLimit("SHOTS SOFT", 0);
        assertEquals(0, mode.getLimit("SHOTS SOFT"));
        mode.setMayMiss(true);
        assertTrue(mode.getFile().toggleCondition(at("1,1,1"), "open=true"));
        assertTrue(mode.getFile().toggleCondition(at("5,1,0"), "AIR"));
        recipe.save();
        assertEquals(List.of("# Automatic", "PRIORITY SHOT 3", "START 600", "END 1200", "MAY MISS", "", "REQUIRE 1,1,1 open=true", "REQUIRE 5,1,0 AIR",
                "PLACE TNT 9,1,1", "WAIT 0", "REQUIRE 1,1,1 open=true", "PLACE TNT 9,1,2", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"), Files.readAllLines(file));
        assertEquals(1200, mode.getLimit("END"));
        assertTrue(mode.mayMiss());

        CrewMarkers markers = new CrewMarkers();
        mode.mark(markers, "Cannon 2");
        assertEquals(Map.of(Kind.REQUIRE, Set.of("AIR")), markers.getPositions().get(at("5,1,0")));

        assertFalse(mode.getFile().toggleCondition(at("1,1,1"), "open=false"));
        assertFalse(mode.getFile().toggleCondition(at("5,1,0"), "AIR"));
        mode.setLimit("START", 0);
        mode.setLimit("END", 0);
        mode.setMayMiss(false);
        recipe.save();
        assertEquals("Written by hand", original, Files.readAllLines(file));
    }

    @Test
    public void checkFollowsTheShot() throws IOException {
        Mode mode = CrewRecipe.read(copy()).getCannons().getFirst().getModes().getFirst();
        assertEquals(-1, mode.getCheckPriority());
        mode.setPriority(20);
        assertEquals(19, mode.getCheckPriority());
        mode.setCheckPriority(-5);
        mode.setPriority(10);
        assertEquals("Chosen on purpose", -5, mode.getCheckPriority());
        assertEquals(List.of("PRIORITY SHOT 10", "PRIORITY CHECK -5"), lines(mode.getFile()).subList(0, 2));
        mode.setCheckPriority(9);
        mode.setPriority(30);
        assertEquals(29, mode.getCheckPriority());
    }

    @Test
    public void removedFilesAreDeleted() throws IOException {
        Path directory = copy();
        CrewRecipe recipe = CrewRecipe.read(directory);
        recipe.remove(recipe.getCannons().getLast());
        recipe.remove(recipe.getCannons().getFirst(), recipe.getCannons().getFirst().getModes().getFirst());
        recipe.save();
        assertEquals(Set.of("Setup", "Starter", "cannons/Cannon 1/Mode 2"), files(directory).keySet());
        assertFalse(Files.exists(directory.resolve("cannons/Cannon 2")));
        assertEquals("Cannon 2", recipe.newCannon(null).getName());
    }

    @Test
    public void triggersAreRepeated() throws IOException {
        CrewRecipe recipe = CrewRecipe.read(copy());
        RecipeFile setup = recipe.getSetup();
        setup.repeatUse(at("3,3,3"), "4,3,1 lit=true");
        setup.setInterval(at("3,3,3"), 30);
        setup.setInterval(at("2,2,2"), 5);
        assertEquals(List.of("TRIGGER 3,3,3 UNTIL 4,3,1 lit=true 30"), setup.repeated().map(words -> String.join(" ", words)).toList());
        assertEquals(OptionalInt.of(30), setup.getInterval(at("3,3,3")));
        assertEquals(OptionalInt.empty(), setup.getInterval(at("2,2,2")));
        assertEquals("Order and wait stay", 40, setup.getWait(at("3,3,3")));

        CrewMarkers markers = new CrewMarkers();
        recipe.mark(markers);
        assertEquals(Set.of("lit=true"), markers.getPositions().get(at("4,3,1")).get(Kind.REQUIRE));
    }

    @Test
    public void everyModeHasItsOwnLamp() throws IOException {
        Path directory = copy();
        CrewRecipe recipe = CrewRecipe.read(directory);
        Cannon cannon = recipe.getCannons().getLast();
        Position button = at("2,1,1");
        Position lampA = at("4,3,1");
        Position lampB = at("4,3,2");
        BiFunction<Position, String, String> original = (position, state) -> "lit=false";
        Mode a = cannon.save(Map.of(button, "UNTIL 4,3,1 lit=true 30"), shot("9,1,1"), original);
        Mode b = cannon.save(Map.of(button, "UNTIL 4,3,2 lit=true 20"), shot("9,1,1"), original);
        assertNotSame("Same TNT, but another lamp", a, b);
        recipe.save();

        Cannon again = CrewRecipe.read(directory).getCannons().getLast();
        assertEquals(List.of("UNTIL 4,3,1 lit=false 30", "UNTIL 4,3,1 lit=true 30", "UNTIL 4,3,2 lit=true 20"), again.getModes().stream().map(mode -> mode.getStates().get(button)).toList());
        assertEquals("Still fires on its own", List.of(), again.getModes().stream().map(Mode::getTrigger).filter(Objects::nonNull).toList());
        for (Position lit : List.of(lampA, lampB)) {
            Map<Position, Cannon.Repeated> now = again.getRepeated((target, state) -> state.equals("lit=" + target.equals(lit)));
            assertEquals("The lit one", lit, now.get(button).target());
        }

        Mode edited = again.getModes().getLast();
        assertEquals(new Cannon.Repeated(lampB, 20), edited.getRepeated().get(button));
        again.save(Map.of(button, "UNTIL 4,3,3 lit=true 5"), new Shot(edited, false), original);
        assertEquals("UNTIL 4,3,3 lit=true 5", edited.getStates().get(button));
        assertEquals("Others keep theirs", "UNTIL 4,3,1 lit=true 30", again.getModes().get(1).getStates().get(button));
    }

    @Test
    public void editedModesAreReplaced() throws IOException {
        Path directory = copy();
        Path file = directory.resolve("cannons/Cannon 1/Mode 1");
        List<String> original = List.of("# By hand", "PRIORITY SHOT 5", "FLIGHT 5,1,-3 5,0,-9", "REQUIRE 3,3,3 AIR", "CHANGE 1,1,1 delay=3", "CHANGE 1,1,2 mode=subtract", "WAIT", "PLACE TNT 5,1,1 5,1,3",
                "WAIT 4", "PLACE TNT 5,2,1 5,2,2", "WAIT 9", "PLACE TNT 5,3,1", "WAIT 7", "TRIGGER 7,1,1", "AFTER SHOT", "TRIGGER 2,2,2", "TIMEOUT SHOT 80", "TIMEOUT CANNON 240");
        Files.write(file, original);
        CrewRecipe recipe = CrewRecipe.read(directory);
        Cannon cannon = recipe.getCannons().getFirst();
        Mode mode = cannon.getModes().getFirst();

        Shot shot = new Shot(mode, false);
        assertEquals(mode.getGroups(), shot.getGroups());
        assertTrue(mode.isMeasured(mode.getStates(), shot));
        assertSame(mode, cannon.save(mode.getStates(), shot, (position, state) -> state));
        assertEquals("Nothing has changed", original, lines(mode.getFile()));

        shot.remove(at("5,2,1"));
        assertEquals("The other one still waits", 4, shot.getGroups().get(1).delay());
        assertFalse(mode.isMeasured(mode.getStates(), shot));
        shot.setBeforeTnt(null);
        shot.setBeforeTrigger(2);
        assertFalse(shot.toggleCondition(at("3,3,3"), "BLOCK"));
        assertTrue(shot.toggleCondition(at("3,3,4"), "BLOCK"));
        Map<Position, String> states = states("delay=4");
        states.put(at("1,1,3"), "powered=true");
        assertSame(mode, cannon.save(states, shot, (position, state) -> "powered=false"));
        assertEquals(List.of("# By hand", "PRIORITY SHOT 5", "FLIGHT 5,1,-3 5,0,-9", "REQUIRE 3,3,4 BLOCK", "CHANGE 1,1,1 delay=4", "CHANGE 1,1,2 mode=subtract", "PLACE TNT 5,1,1 5,1,3",
                "WAIT 4", "PLACE TNT 5,2,2", "WAIT 9", "PLACE TNT 5,3,1", "WAIT 2", "TRIGGER 7,1,1", "AFTER SHOT", "TRIGGER 2,2,2", "TIMEOUT SHOT 80", "TIMEOUT CANNON 240"),
                lines(mode.getFile()).stream().filter(line -> !line.contains("1,1,3 powered")).toList());
        assertEquals("powered=true", mode.getStates().get(at("1,1,3")));
        assertEquals("Others stay as in the schematic", "powered=false", cannon.getModes().getLast().getStates().get(at("1,1,3")));
        assertEquals(2, cannon.getModes().size());
    }

    @Test
    public void longLoreIsSplit() {
        assertEquals(List.of("§7Short"), Lore.split("§7Short"));
        assertEquals(List.of("§e§7Bots take out all TNT before they change", "§7to another mode, §eclick §lto change it", "§e§lagain."),
                Lore.split("§e§7Bots take out all TNT before they change to another mode, §eclick §lto change it again."));
        assertEquals("Words stay whole", List.of("§7" + "x".repeat(50), "§7end"), Lore.split("§7" + "x".repeat(50) + " end"));
        assertEquals(List.of("a", "b"), Lore.split(List.of("a", "b")));
    }

    @Test
    public void newModesCanBeBasedOnOthers() throws IOException {
        Path directory = copy();
        Path file = directory.resolve("cannons/Cannon 1/Mode 1");
        List<String> original = List.of("# By hand", "PRIORITY SHOT 5", "SHOTS HARD 3", "LINK heavy", "FLIGHT 5,1,-3 5,0,-9", "REQUIRE 3,3,3 AIR", "CHANGE 1,1,1 delay=3", "CHANGE 1,1,2 mode=subtract", "WAIT",
                "PLACE TNT 5,1,1 5,1,3", "WAIT 4", "PLACE TNT 5,2,1", "WAIT 7", "TRIGGER 7,1,1", "AFTER SHOT", "TRIGGER 2,2,2", "TIMEOUT SHOT 80", "TIMEOUT CANNON 240");
        Files.write(file, original);
        CrewRecipe recipe = CrewRecipe.read(directory);
        Cannon cannon = recipe.getCannons().getFirst();
        Mode base = cannon.getModes().getFirst();
        int before = cannon.getModes().size();

        assertSame("Nothing is different", base, cannon.save(base.getStates(), new Shot(base, true), (position, state) -> state));
        assertEquals(before, cannon.getModes().size());

        Mode copy = cannon.save(states("delay=4"), new Shot(base, true), (position, state) -> state);
        assertNotSame(base, copy);
        assertEquals(before + 1, cannon.getModes().size());
        assertEquals("The base stays", original, lines(base.getFile()));
        List<String> expected = new ArrayList<>(original);
        expected.removeIf(line -> line.startsWith("FLIGHT"));
        expected.replaceAll(line -> line.replace("delay=3", "delay=4"));
        assertEquals(expected, lines(copy.getFile()));

        recipe.save();
        assertEquals(expected, Files.readAllLines(copy.getFile().getPath()));
    }

    @Test
    public void unusedSettingsAreRemoved() throws IOException {
        Cannon cannon = CrewRecipe.read(copy()).getCannons().getLast();
        Mode mode = cannon.getModes().getFirst();
        Map<Position, String> changed = Map.of(DELAY, "delay=3");
        Shot shot = new Shot(mode, false);
        shot.touch(DELAY, "delay=1");
        cannon.save(changed, shot, (position, state) -> "delay=1");
        assertEquals(changed, mode.getStates());
        Mode other = cannon.save(Map.of(DELAY, "delay=1"), shot("9,1,1"), (position, state) -> "delay=1");
        assertEquals("Another mode needs it", Map.of(DELAY, "delay=1"), other.getStates());

        Shot back = new Shot(mode, false);
        back.touch(DELAY, "delay=3");
        cannon.save(Map.of(DELAY, "delay=1"), back, (position, state) -> "delay=1");
        assertEquals(Set.of(), cannon.getSettings());
        assertTrue(cannon.getModes().stream().allMatch(each -> each.getStates().isEmpty()));
    }

    @Test
    public void repeatedTriggersAreSavedWithTheShot() throws IOException {
        Cannon cannon = CrewRecipe.read(copy()).getCannons().getLast();
        Position button = at("2,1,1");
        Shot shot = shot("9,1,1");
        Mode mode = cannon.save(Map.of(button, "UNTIL 4,3,1 lit=true 30"), shot, (position, state) -> "lit=false");
        assertEquals("UNTIL 4,3,1 lit=true 30", mode.getStates().get(button));
        assertEquals("UNTIL 4,3,1 lit=false 30", cannon.getModes().getFirst().getStates().get(button));

        Shot without = new Shot(mode, false);
        without.removeRepeated(button);
        cannon.save(Map.of(), without, (position, state) -> state);
        assertEquals(Set.of(), cannon.getSettings());
        assertTrue(cannon.getModes().stream().allMatch(each -> each.getStates().isEmpty()));
    }

    @Test
    public void filesAreRenamed() throws IOException {
        Path directory = copy();
        CrewRecipe recipe = CrewRecipe.read(directory);
        Cannon cannon = recipe.getCannons().getFirst();
        Mode mode = cannon.getModes().getFirst();
        List<String> lines = Files.readAllLines(mode.getFile().getPath());
        for (String name : List.of("", ".hidden", "a/b", "..", "End ", "mode 2", "x".repeat(33))) {
            assertFalse(name, recipe.rename(cannon, mode, name));
        }
        assertFalse(recipe.rename(cannon, "cannon 2"));
        assertTrue(recipe.rename(cannon, mode, "Weite Schüsse"));
        assertTrue(recipe.rename(cannon, "Main (top)"));
        assertTrue("Only other letters", recipe.rename(cannon, "main (top)"));
        recipe.save();
        assertEquals(Set.of("Setup", "Starter", "cannons/main (top)/Weite Schüsse", "cannons/main (top)/Mode 2", "cannons/Cannon 2/Mode 1"), files(directory).keySet());
        assertFalse(Files.exists(directory.resolve("cannons/Cannon 1")));
        assertEquals(lines, Files.readAllLines(mode.getFile().getPath()));
        assertEquals("main (top)", CrewRecipe.read(directory).cannon(at("7,1,1")).orElseThrow().getName());
    }

    @Test
    public void waitsNeedNoTime() throws IOException {
        Path directory = copy();
        Files.write(directory.resolve("cannons/Cannon 2/Mode 1"), List.of("PLACE TNT 9,1,1", "WAIT", "PLACE TNT 9,1,2", "WAIT 5", "PLACE TNT 9,1,3", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"));
        Files.writeString(directory.resolve("Setup"), "WAIT\nTRIGGER 1,2,3\n", StandardOpenOption.APPEND);
        CrewRecipe recipe = CrewRecipe.read(directory);
        assertEquals(List.of(0, 0, 5), recipe.getCannons().getLast().getModes().getFirst().getGroups().stream().map(Shot.Group::delay).toList());
        assertEquals(0, recipe.getSetup().getWait(at("1,2,3")));
    }

    @Test
    public void removingTwiceChangesNothing() throws IOException {
        CrewRecipe recipe = CrewRecipe.read(copy());
        Cannon cannon = recipe.getCannons().getLast();
        Mode mode = cannon.getModes().getFirst();
        recipe.remove(cannon, mode);
        recipe.save();
        Mode again = cannon.addMode(Map.of(), shot("9,1,1", "9,1,2"));
        recipe.remove(cannon, mode);
        recipe.save();
        assertEquals("New one with the same name", List.of(again), cannon.getModes());
        assertTrue(Files.exists(again.getFile().getPath()));

        recipe.getSetup().removeUse(at("2,2,2"));
        long lines = recipe.getSetup().commands().count();
        recipe.getSetup().setWait(at("2,2,2"), 5);
        assertEquals(lines, recipe.getSetup().commands().count());
    }

    @Test
    public void waitsAreChanged() throws IOException {
        RecipeFile setup = example().getSetup();
        assertEquals(40, setup.getWait(at("3,3,3")));
        assertEquals(0, setup.getWait(at("2,2,2")));
        setup.setWait(at("3,3,3"), 0);
        setup.setWait(at("2,2,2"), 5);
        assertEquals(List.of("WAIT", "TRIGGER", "CHANGE"), setup.commands().skip(3).map(words -> words[0]).toList());
        setup.removeUse(at("2,2,2"));
        assertEquals(List.of(at("3,3,3")), setup.getUses());
    }

    @Test
    public void linesAreAddedWhereTheyBelong() throws IOException {
        Path directory = copy();
        Files.writeString(directory.resolve("Setup"), "# Shields\nTRIGGER 1,2,3\n", StandardOpenOption.APPEND);
        CrewRecipe recipe = CrewRecipe.read(directory);
        recipe.toggle("POST", at("4,2,8"));
        assertEquals(List.of("REVISION", "BOTS", "CHEST", "POST", "TRIGGER"), recipe.getSetup().commands().limit(5).map(words -> words[0]).toList());

        Mode mode = recipe.getCannons().getLast().getModes().getFirst();
        mode.addState(DELAY, "delay=2");
        assertEquals(List.of("PRIORITY", "CHANGE", "PLACE", "WAIT", "PLACE", "TIMEOUT", "TIMEOUT"), mode.getFile().commands().map(words -> words[0]).toList());
    }

    @Test
    public void mistakesAreFoundWhenOpening() throws IOException {
        Path directory = copy();
        Files.writeString(directory.resolve("cannons/Cannon 1/Mode 1"), "PLACE TNT 1,1\nTIMEOUT SHOT 5\nTIMEOUT CANNON 9");
        assertThrows(IOException.class, () -> CrewRecipe.read(directory));
    }

    @Test
    public void tntIsCombinedToBoxes() {
        List<Position> positions = new ArrayList<>(Position.box(at("1,1,1"), at("3,1,1")));
        positions.addAll(List.of(at("7,-2,0"), at("1,2,1"), at("1,3,1"), at("1,4,1")));
        assertEquals(List.of("1,1,1 1,4,1", "2,1,1 3,1,1", "7,-2,0 7,-2,0"), boxes(positions));

        // A chamber with a missing corner
        List<Position> chamber = new ArrayList<>(Position.box(at("0,0,0"), at("3,2,4")));
        assertEquals(List.of("0,0,0 3,2,4"), boxes(chamber));
        chamber.remove(at("3,2,4"));
        assertEquals(List.of("0,0,0 3,2,3", "0,0,4 2,2,4", "3,0,4 3,1,4"), boxes(chamber));
    }

    @Test
    public void beginsWithTheBestCorner() {
        // From the lowest corner the stem would cut the bar into two pieces
        List<Position> tnt = new ArrayList<>(Position.box(at("3,0,0"), at("3,0,4")));
        tnt.addAll(Position.box(at("0,0,2"), at("2,0,2")));
        assertEquals(2, boxes(tnt).size());
    }

    @Test
    public void savingCombinesOldRows() throws IOException {
        Path directory = copy();
        Path file = directory.resolve("cannons/Cannon 1/Mode 1");
        Files.write(file, List.of("# By hand", "CHANGE 1,1,1 delay=1", "PLACE TNT 5,1,1 5,1,3", "PLACE TNT 6,1,3 6,1,1", "PLACE TNT 5,2,1 6,2,3", "# Later", "PLACE TNT 5,3,1", "WAIT 4",
                "PLACE TNT 5,4,1", "PLACE TNT 5,4,2", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200"));
        List<String> combined = List.of("# By hand", "CHANGE 1,1,1 delay=1", "PLACE TNT 5,1,1 6,2,3", "# Later", "PLACE TNT 5,3,1", "WAIT 4",
                "PLACE TNT 5,4,1 5,4,2", "TIMEOUT SHOT 100", "TIMEOUT CANNON 200");

        CrewRecipe recipe = CrewRecipe.read(directory);
        Set<Position> before = recipe.getCannons().getFirst().getModes().getFirst().getGroups().getFirst().tnt();
        recipe.saveModes();
        assertEquals(combined, Files.readAllLines(file));
        assertEquals(before, CrewRecipe.read(directory).getCannons().getFirst().getModes().getFirst().getGroups().getFirst().tnt());
    }

    @Test
    public void boxesContainExactlyTheTnt() {
        Random random = new Random(1);
        for (int i = 0; i < 200; i++) {
            Set<Position> tnt = new HashSet<>(Position.box(at("0,0,0"), at("4,3,4")));
            tnt.removeIf(position -> random.nextInt(5) == 0);
            List<Position> combined = Position.boxes(tnt).stream().flatMap(box -> Position.box(box[0], box[1]).stream()).toList();
            assertEquals(tnt, new HashSet<>(combined));
            assertEquals("Every TNT only once", tnt.size(), combined.size());
        }
    }

    @Test
    public void tntIsShownAsInTheRecipe() {
        CrewMarkers markers = new CrewMarkers();
        markers.add(List.of(new Shot.Group(0, Set.copyOf(Position.box(at("0,0,0"), at("2,1,1")))), new Shot.Group(4, Set.of(at("3,0,0"), at("3,0,1")))));
        markers.add(Kind.TNT, at("1,1,1"), "Cannon");
        markers.add(Kind.SETTING, at("1,0,0"), "open=true");
        assertEquals(Set.of(new CrewMarkers.Area(at("1,0,0"), at("1,0,0"), Map.of(Kind.SETTING, Set.of("open=true"))),
                new CrewMarkers.Area(at("0,0,0"), at("2,1,1"), Map.of(Kind.TNT, Set.of("Cannon"))),
                new CrewMarkers.Area(at("3,0,0"), at("3,0,1"), Map.of(Kind.LAST, Set.of("1 +4")))), markers.getAreas());
    }

    private static List<String> boxes(Collection<Position> positions) {
        return Position.boxes(positions).stream().map(box -> box[0] + " " + box[1]).toList();
    }

    @Test
    public void laterSettingsAreAddedToAllModes() {
        Cannon cannon = new Cannon(Path.of("Main"), at("7,1,1"), List.of());
        Mode mode = cannon.addMode(Map.of(), shot("5,1,1"));
        cannon.addSetting(DELAY, "delay=2");
        assertEquals(Map.of(DELAY, "delay=2"), mode.getStates());
        cannon.removeSetting(DELAY);
        assertEquals(Map.of(), mode.getStates());
        assertNotSame("Other settings", mode, cannon.addMode(states("delay=2"), shot("5,1,1")));
        assertNotSame("Other TNT", mode, cannon.addMode(Map.of(), shot("5,1,2")));
        assertEquals(3, cannon.getModes().size());
    }

    @Test
    public void flightBeginsAtTheShipAndIsTheMostCentral() {
        List<Position> flight = new ArrayList<>();
        for (int z = 10; z >= -20; z--) {
            flight.add(new Position(5, 5, z));
        }
        List<Position> stray = List.of(at("5,5,0"), at("30,5,-20"));
        List<Position> accelerator = List.of(at("5,5,9"), at("5,5,8"));
        List<Position> left = List.of(at("5,5,0"), at("0,5,-20"));

        assertEquals(List.of(at("5,5,0"), at("5,5,-4"), at("5,5,-8"), at("5,5,-12"), at("5,5,-16"), at("5,5,-20")), Shot.flight(List.of(accelerator, stray, flight, left), position -> position.z() >= 0));
        assertEquals(List.of(), Shot.flight(List.of(accelerator), position -> position.z() >= 0));
    }

    @Test
    public void ignitedTntBelongsToItsCannon() {
        Shot left = shot("1,1,1", "2,1,1", "9,1,1");
        Shot right = shot("8,1,1", "7,1,1");
        right.moveToEnd(at("7,1,1"));
        assertSame(left, Shot.owner(List.of(right, left), at("9,1,1")));
        assertSame("Also the last ones", right, Shot.owner(List.of(left, right), at("7,1,1")));
        assertSame("From a dispenser", left, Shot.owner(List.of(right, left), at("3,1,1")));
        assertSame("The only one", left, Shot.owner(List.of(left), at("7,1,1")));
    }

    @Test
    public void namesAreSortedLikePeopleDo() {
        List<String> sorted = List.of("far", "Mode 1", "mode 2", "Mode 2 (top)", "Mode 10", "Near");
        List<String> names = new ArrayList<>(sorted);
        for (int seed = 0; seed < 10; seed++) {
            Collections.shuffle(names, new Random(seed));
            assertEquals(sorted, names.stream().sorted(CrewRecipe.BY_NAME).toList());
        }
    }

    @Test
    public void clicksAreForeseen() {
        assertEquals("powered=true", CrewBlocks.next("powered=false"));
        assertEquals("delay=1", CrewBlocks.next("delay=4"));
        assertEquals("mode=compare", CrewBlocks.next("mode=subtract"));
        assertEquals("page=1", CrewBlocks.next("page=0"));
    }

    @Test
    public void marksEverything() throws IOException {
        CrewMarkers markers = new CrewMarkers();
        CrewRecipe recipe = example();
        recipe.mark(markers);
        recipe.getCannons().forEach(cannon -> cannon.mark(markers));
        Map<Position, Map<Kind, Set<String>>> positions = markers.getPositions();
        assertEquals(Map.of(Kind.CHEST, Set.of()), positions.get(at("4,2,9")));
        assertEquals(Map.of(Kind.SETUP, Set.of("40")), positions.get(at("3,3,3")));
        assertEquals(Map.of(Kind.STARTER, Set.of("0")), positions.get(at("8,1,1")));
        assertEquals(Map.of(Kind.TRIGGER, Set.of("Cannon 1")), positions.get(at("7,1,1")));
        assertEquals(Map.of(Kind.SETTING, Set.of("Cannon 1: delay=3", "Cannon 1: delay=1")), positions.get(DELAY));
        assertEquals(Map.of(Kind.TNT, Set.of("Cannon 1")), positions.get(at("5,1,1")));
        assertEquals(Map.of(Kind.TNT, Set.of()), positions.get(at("5,1,2")));
        assertEquals(Map.of(Kind.HIT, Set.of("Cannon 1: Mode 1")), positions.get(at("5,0,-9")));
    }

    @Test
    public void marksOrderOfSingleMode() throws IOException {
        CrewMarkers markers = new CrewMarkers();
        Cannon cannon = example().getCannons().getFirst();
        cannon.getModes().getFirst().mark(markers, cannon.getName());
        assertEquals(Map.of(Kind.TNT, Set.of()), markers.getPositions().get(at("5,1,1")));
        assertEquals(Map.of(Kind.LAST, Set.of("1")), markers.getPositions().get(at("5,2,1")));
        assertEquals(Map.of(Kind.LAST, Set.of("2 +12")), markers.getPositions().get(at("5,3,1")));
        assertFalse(markers.getPositions().containsKey(at("6,1,1")));
    }
}
