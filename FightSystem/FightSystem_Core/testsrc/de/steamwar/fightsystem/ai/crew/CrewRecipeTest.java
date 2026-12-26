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

import de.steamwar.fightsystem.ai.crew.Action.Kind;
import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.states.FightState;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class CrewRecipeTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Job mode(String... lines) throws IOException {
        Path directory = folder.newFolder().toPath();
        Files.writeString(directory.resolve("Setup"), "REVISION 1");
        Files.createDirectories(directory.resolve("cannons/Main"));
        Files.write(directory.resolve("cannons/Main/Test"), List.of(lines));
        return CrewRecipe.read(directory).jobs().getFirst();
    }

    private static List<Integer> delays(Job job) {
        return job.steps().stream().map(Job.Step::delayTicks).toList();
    }

    private static List<Integer> sizes(Job job) {
        return job.steps().stream().map(step -> step.actions().size()).toList();
    }

    /**
     * The recorder of the BauSystem creates exactly these files, see its CrewRecipeTest.
     */
    @Test
    public void understandsRecordedRecipe() throws IOException {
        CrewRecipe recipe = CrewRecipe.read(Path.of("testsrc/crews/1234"));
        assertEquals(3, recipe.revision());
        assertEquals(2, recipe.maxBots());
        assertEquals(List.of(new Cell(4, 2, 9)), recipe.chests());
        assertEquals(List.of("Setup", "Starter", "Cannon 1", "Cannon 1", "Cannon 2"), recipe.jobs().stream().map(Job::station).toList());

        Job setup = recipe.jobs().get(0);
        assertEquals(FightState.POST_SCHEM_SETUP, setup.phase());
        assertEquals(List.of(0, 40), delays(setup));
        assertEquals(new Action(Kind.CHANGE, new Cell(3, 3, 3), "powered=true"), setup.steps().getLast().actions().getFirst());

        Job starter = recipe.jobs().get(1);
        assertEquals(FightState.PRE_RUNNING, starter.phase());
        assertEquals(Job.NEVER, starter.cannonTimeout());

        Job far = recipe.jobs().get(2);
        assertEquals("Mode 1", far.name());
        assertEquals(FightState.RUNNING, far.phase());
        assertEquals(80, far.shotTimeout());
        assertEquals(240, far.cannonTimeout());
        assertEquals(List.of(0, 0, 12, 0), delays(far));
        assertEquals("Settings and TNT are done at once", List.of(5, 1, 1, 1), sizes(far));
        assertEquals(List.of(new Cell(5, 1, 1), new Cell(5, 1, 2), new Cell(5, 1, 3), new Cell(5, 2, 1), new Cell(5, 3, 1)), far.cells(Kind.PLACE_TNT));
        assertEquals(List.of(new Cell(5, 1, -3), new Cell(5, 0, -9)), far.flight());
        assertEquals(List.of(new Cell(7, 1, 1)), far.cells(Kind.TRIGGER));

        Job automatic = recipe.jobs().get(4);
        assertEquals(List.of(), automatic.cells(Kind.TRIGGER));
        assertEquals(List.of(1, 1), sizes(automatic));
    }

    @Test
    public void understandsEverythingWrittenByHand() throws IOException {
        Job job = mode("# Main cannon", "PRIORITY SHOT -5", "  PLACE AIR 3,3,3", "PLACE BLOCK 2,2,2", "TRIGGER 4,4,4", "WAIT 0", "WAIT 5", "PLACE  TNT 2,1,2 1,1,2", "TIMEOUT CANNON NEVER", "TIMEOUT SHOT 60");
        assertEquals(-5, job.priority());
        assertEquals(-6, job.checkPriority());
        assertEquals(Job.UNLIMITED, job.hardLimit());
        assertEquals(Job.UNLIMITED, job.softLimit());
        Job limited = mode("SHOTS SOFT 4", "SHOTS HARD 9", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        assertEquals(4, limited.softLimit());
        assertEquals(9, limited.hardLimit());
        assertEquals(-1, limited.checkPriority());
        assertEquals(3, mode("PRIORITY CHECK 3", "PRIORITY SHOT 9", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9").checkPriority());
        assertEquals(Job.NEVER, job.cannonTimeout());
        assertEquals(List.of(0, 5), delays(job));
        assertEquals(List.of(Kind.PLACE_AIR, Kind.PLACE_BLOCK, Kind.TRIGGER), job.steps().getFirst().actions().stream().map(Action::kind).toList());
        assertEquals("Corners may be in any order", List.of(new Cell(1, 1, 2), new Cell(2, 1, 2)), job.cells(Kind.PLACE_TNT));
    }

    @Test
    public void understandsConditions() throws IOException {
        Job job = mode("START 100", "END 900", "MAY MISS", "MARKER 9,9,9", "REQUIRE 1,1,1 AIR", "REQUIRE 1,1,2 open=true", "CHANGE 1,1,3 delay=2", "PLACE TNT 2,2,2", "WAIT 0", "TRIGGER 3,3,3",
                "AFTER SHOT", "CHANGE 1,1,2 open=false", "WAIT 5", "TRIGGER 4,4,4", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        assertEquals(100, job.start());
        assertEquals(900, job.end());
        assertTrue(job.mayMiss());
        assertEquals(List.of(2, 2, 1), sizes(job));
        assertEquals("Not a setting of the mode", 1, job.cells(Kind.CHANGE).size());
        assertEquals(List.of(new Cell(3, 3, 3)), job.cells(Kind.TRIGGER));
        assertEquals(List.of(0, 5), delays(job.cleanup()));
        assertEquals(new Cell(5, 4, 4), job.map(cell -> new Cell(cell.x() + 1, cell.y(), cell.z())).cleanup().cells(Kind.TRIGGER).getFirst());

        assertThrows("Loads after the shot", IllegalArgumentException.class, () -> mode("PLACE TNT 1,1,1", "AFTER SHOT", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Unknown requirement", IllegalArgumentException.class, () -> mode("REQUIRE 1,1,1 STONE", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
    }

    @Test
    public void triggersCanBeRepeated() throws IOException {
        Job job = mode("TRIGGER 2,2,2 UNTIL 4,3,1 lit=true 20", "WAIT 0", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        Action action = job.steps().getFirst().actions().getFirst();
        assertEquals(new Action(Kind.TRIGGER, new Cell(2, 2, 2), null, new Action.Until(new Cell(4, 3, 1), "lit=true", 20)), action);
        Action moved = action.map(cell -> new Cell(cell.x() + 1, cell.y(), cell.z()));
        assertEquals("Both blocks are rotated", List.of(new Cell(3, 2, 2), new Cell(5, 3, 1)), moved.cells().toList());
        Job together = mode("REQUIRE 1,1,1 AIR", "REQUIRE 1,1,2 AIR", "TRIGGER 2,2,2 UNTIL 4,3,1 lit=true 20", "TRIGGER 2,2,3 UNTIL 4,3,2 lit=true 20", "CHANGE 5,5,5 delay=2", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        assertEquals("Only REQUIRE separates", List.of(2, 4), sizes(together));
        assertEquals("Without a time it only separates", List.of(0, 0, 10), delays(mode("PLACE TNT 1,1,1", "WAIT", "PLACE TNT 1,1,2", "WAIT 10", "TRIGGER 1,1,3", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9")));
        assertEquals(3, mode("TRIGGER 2,2,2 2,2,4", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9").cells(Kind.TRIGGER).size());

        for (String wrong : List.of("4,3,1 lit=true", "4,3,1 lit 20", "4,3,1 lit=true -1", "4,3 AIR 20")) {
            assertThrows(wrong, IllegalArgumentException.class, () -> mode("TRIGGER 2,2,2 UNTIL " + wrong, "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        }
    }

    @Test
    public void linkedModesHaveTheSameShotLimits() throws IOException {
        Path directory = folder.newFolder().toPath();
        Files.writeString(directory.resolve("Setup"), "REVISION 1");
        List<String> end = List.of("PLACE TNT 1,1,1", "TIMEOUT SHOT 5");
        Map<String, List<String>> modes = Map.of(
                "A/1", List.of("LINK 1", "SHOTS HARD 5", "START 100", "TIMEOUT CANNON 9"),
                "C/1", List.of("LINK 1", "SHOTS HARD 3", "END 900", "TIMEOUT CANNON 8"),
                "B/1", List.of("LINK 1", "SHOTS SOFT 2", "START 50", "TIMEOUT CANNON 7"),
                "B/2", List.of("LINK 2", "SHOTS HARD 1", "TIMEOUT CANNON 6"),
                "B/3", List.of("TIMEOUT CANNON 5")
        );
        for (Map.Entry<String, List<String>> mode : modes.entrySet()) {
            Path file = directory.resolve("cannons/" + mode.getKey());
            Files.createDirectories(file.getParent());
            List<String> lines = new ArrayList<>(mode.getValue());
            lines.addAll(lines.size() - 1, end);
            Files.write(file, lines);
        }

        List<Job> jobs = CrewRecipe.read(directory).jobs();
        assertEquals(List.of(3, 3, 1, Job.UNLIMITED, 3), jobs.stream().map(Job::hardLimit).toList());
        assertEquals(List.of(2, 2, Job.UNLIMITED, Job.UNLIMITED, 2), jobs.stream().map(Job::softLimit).toList());
        assertEquals("Not shared", List.of(100, 50, 0, 0, 0), jobs.stream().map(Job::start).toList());
        assertEquals("Not shared", List.of(Job.UNLIMITED, Job.UNLIMITED, Job.UNLIMITED, Job.UNLIMITED, 900), jobs.stream().map(Job::end).toList());
        assertEquals("Not shared", List.of(9, 7, 6, 5, 8), jobs.stream().map(Job::cannonTimeout).toList());
        Files.copy(directory.resolve("cannons/A/1"), directory.resolve("cannons/A/2"));
        assertEquals("Several modes of a cannon", 3, CrewRecipe.read(directory).jobs().get(1).hardLimit());
        assertThrows("No name", IllegalArgumentException.class, () -> mode("LINK", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
    }

    @Test
    public void recipesCanBeDisabled() throws IOException {
        Path directory = folder.newFolder().toPath();
        Files.createDirectories(directory.resolve("cannons/Main"));
        Files.write(directory.resolve("cannons/Main/Test"), List.of("PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        Files.write(directory.resolve("Setup"), List.of("DISABLED", "REVISION 1"));
        assertTrue(CrewRecipe.read(directory).disabled());
        Files.write(directory.resolve("Setup"), List.of("# DISABLED", "REVISION 1"));
        assertFalse(CrewRecipe.read(directory).disabled());
    }

    @Test
    public void onlyWaitsSeparate() throws IOException {
        Job together = mode("CHANGE 1,1,2 delay=2", "TRIGGER 1,1,3", "PLACE TNT 2,2,2", "TRIGGER 7,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        assertFalse(together.dangerous());
        assertEquals(List.of(4), sizes(together));
        Job dangerous = mode("CHANGE 1,1,2 delay=2", "TRIGGER 1,1,3 UNTIL 1,1,4 lit=true 5", "PLACE TNT 2,2,2", "PLACE TNT 2,2,3", "VOLATILE", "WAIT", "TRIGGER 7,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        assertTrue(dangerous.dangerous());
        assertEquals("TNT only after the settings", List.of(2, 2, 1), sizes(dangerous));
        Job checked = mode("PLACE TNT 2,2,2", "REQUIRE 1,1,1 AIR", "TRIGGER 7,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        assertEquals("Nothing is done before the requirement is fulfilled", List.of(2, 1), sizes(checked));

        Job salvo = mode("CHANGE 1,1,2 delay=2", "PLACE TNT 2,2,2", "WAIT 0", "TRIGGER 7,1,1", "TRIGGER 8,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9");
        assertEquals(List.of(2, 2), sizes(salvo));
    }

    @Test
    public void mistakesAreFound() {
        String message = assertThrows(IllegalArgumentException.class, () -> mode("PLACE TNT 1,1,1", "", "PALCE TNT 1,1,2", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9")).getMessage();
        assertTrue(message, message.endsWith("cannons/Main/Test:3: PALCE TNT 1,1,2"));
        assertThrows("No position", IllegalArgumentException.class, () -> mode("PLACE TNT", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Wrong position", IllegalArgumentException.class, () -> mode("PLACE TNT 1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Wrong block", IllegalArgumentException.class, () -> mode("PLACE SAND 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("No timeout", IllegalArgumentException.class, () -> mode("PLACE TNT 1,1,1"));
        assertThrows("Only one timeout", IllegalArgumentException.class, () -> mode("PLACE TNT 1,1,1", "TIMEOUT CANNON 5"));
        assertThrows("Which timeout", IllegalArgumentException.class, () -> mode("PLACE TNT 1,1,1", "TIMEOUT 5"));
        assertThrows("No state", IllegalArgumentException.class, () -> mode("CHANGE 1,1,1 delay", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Which priority", IllegalArgumentException.class, () -> mode("PRIORITY 5", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Never shot", IllegalArgumentException.class, () -> mode("SHOTS HARD 0", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("No TNT", IllegalArgumentException.class, () -> mode("TRIGGER 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Is placing air now", IllegalArgumentException.class, () -> mode("BREAK 1,1,1", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Is a trigger now", IllegalArgumentException.class, () -> mode("USE 1,1,1", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
        assertThrows("Belongs to the setup", IllegalArgumentException.class, () -> mode("CHEST 1,1,1", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9"));
    }

    @Test
    public void positionsAreMovedToTheShip() throws IOException {
        Job job = mode("CHANGE 1,2,3 delay=2", "PLACE TNT 1,1,1", "TIMEOUT SHOT 5", "TIMEOUT CANNON 9").map(cell -> cell.pasted(new Cell(10, 0, 10), true));
        Action action = job.steps().getFirst().actions().getFirst();
        assertEquals(new Action(Kind.CHANGE, new Cell(9, 2, 7), "delay=2"), action);
    }
}
