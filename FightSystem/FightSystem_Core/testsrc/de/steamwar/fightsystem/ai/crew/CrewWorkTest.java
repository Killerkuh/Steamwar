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
import de.steamwar.fightsystem.ai.nav.Stand;
import de.steamwar.fightsystem.states.FightState;
import org.junit.Test;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class CrewWorkTest {

    private static final Cell HERE = new Cell(0, 0, 0);
    private static final Cell TRIGGER = new Cell(9, 9, 9);
    private static final Cell A = new Cell(1, 0, 0);
    private static final Cell B = new Cell(2, 0, 0);
    private static final Cell C = new Cell(3, 0, 0);

    private static final Job.Step FIRE = interact("9,9,9");

    private static List<Cell> cells(String positions) {
        return Stream.of(positions.split(" ")).map(Cell::parse).toList();
    }

    private static Job.Step step(Kind kind, String positions) {
        return Job.Step.of(kind, cells(positions));
    }

    private static Job.Step placeTnt(String positions) {
        return step(Kind.PLACE_TNT, positions);
    }

    private static Job.Step interact(String positions) {
        return step(Kind.TRIGGER, positions);
    }

    private static Job.Step set(String position, String state) {
        return new Job.Step(0, List.of(new Action(Kind.CHANGE, Cell.parse(position), state)));
    }

    private static Job.Step after(int ticks, Job.Step step) {
        return new Job.Step(ticks, step.actions());
    }

    private static Job job(Job.Step... steps) {
        return Job.builder().station("Main").name("Test").priority(1).shotTimeout(50).cannonTimeout(100).steps(List.of(steps)).build();
    }

    private static Job flying(String tnt, List<Cell> flight) {
        return shot(tnt).toBuilder().flight(flight).build();
    }

    private static Job shot(String tnt) {
        return job(placeTnt(tnt), FIRE);
    }

    private static Job shot(String tnt, int priority, int timeout) {
        return shot(tnt).toBuilder().priority(priority).checkPriority(priority - 1).cannonTimeout(timeout).build();
    }

    /** Another setting for every mode */
    private static Job mode(int delay, boolean dangerous, String tnt) {
        return job(set("5,5,5", "delay=" + delay), placeTnt(tnt), FIRE).toBuilder().name("Mode " + delay).dangerous(dangerous).build();
    }

    /** Loads the first position and fails at the second one */
    private static StationRun stuck(Job job, Job... others) {
        StationRun run = station(Stream.concat(Stream.of(job), Stream.of(others)).toArray(Job[]::new));
        work(run, 0, Kind.CHANGE, new Cell(5, 5, 5), Action.Outcome.DONE);
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        for (int i = 0; i < 3; i++) work(run, 0, Kind.PLACE_TNT, B, Action.Outcome.FAILED);
        return run;
    }

    private static Job lowPriority(Job job) {
        return job.toBuilder().priority(0).build();
    }

    private static StationRun station(Job... jobs) {
        return station(1, job -> true, jobs);
    }

    private static StationRun station(int seed, Predicate<Job> useful, Job... jobs) {
        StationRun station = new StationRun(List.of(jobs), new Random(seed), useful, new ShotLimits());
        station.start(0);
        return station;
    }

    private static Task claim(StationRun station, long now, boolean hasTnt) {
        return station.claim(now, new Object(), HERE, hasTnt, job -> LoadOrder.ANY);
    }

    private static Task next(StationRun station, long now, Kind kind, Cell cell) {
        Task task = claim(station, now, true);
        assertNotNull("No task at " + now, task);
        assertEquals(kind, task.kind());
        assertEquals(cell, task.cell());
        return task;
    }

    private static void work(StationRun station, long now, Kind kind, Cell cell, Action.Outcome outcome) {
        station.report(next(station, now, kind, cell), outcome, now);
    }

    /** Looks at a position and finds no TNT anymore */
    private static void left(StationRun station, long now, Cell cell) {
        work(station, now, Kind.CHECK, cell, Action.Outcome.UNNECESSARY);
    }

    @Test
    public void shootsInOrder() {
        StationRun run = station(job(set("5,5,5", "delay=3"), placeTnt("1,0,0 2,0,0"), after(10, placeTnt("3,0,0")), FIRE));
        work(run, 0, Kind.CHANGE, new Cell(5, 5, 5), Action.Outcome.UNNECESSARY);
        Task first = next(run, 1, Kind.PLACE_TNT, A);
        Task second = next(run, 1, Kind.PLACE_TNT, B);
        Task third = next(run, 1, Kind.PLACE_TNT, C);
        assertNull("Fourth bot has nothing to do", claim(run, 1, true));
        run.report(first, Action.Outcome.DONE, 5);
        assertTrue("Next step before the first is complete", run.isAhead(third));
        run.report(second, Action.Outcome.DONE, 6);
        assertFalse(run.isAhead(third));
        assertEquals(List.of(), run.dangerZone());
        assertFalse("Delay ignored", run.isDue(15));
        assertTrue(run.isDue(16));
        run.report(third, Action.Outcome.DONE, 16);
        assertEquals(List.of(A, B, C), run.dangerZone());
        work(run, 20, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        assertNull("Shot timeout ignored", claim(run, 69, true));
        left(run, 70, A);
        left(run, 70, B);
        left(run, 70, C);
        assertNull("Cannon timeout ignored", claim(run, 119, true));
        next(run, 120, Kind.CHANGE, new Cell(5, 5, 5));
    }

    /** Every block is a layer of its own, beginning with the first one */
    private static LoadOrder oneAfterAnother(String positions) {
        LoadOrder order = new LoadOrder(cell -> cell.equals(A), null, Set.of());
        List<Cell> cells = cells(positions);
        for (int i = 0; i < cells.size(); i++) order.put(cells.get(i), cells.size() - i);
        return order;
    }

    @Test
    public void botsLoadLayersTogether() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0"));
        LoadOrder order = oneAfterAnother("1,0,0 2,0,0 3,0,0");
        Task first = run.claim(0, new Object(), HERE, true, job -> order);
        assertEquals(A, first.cell());
        assertFalse(run.isAhead(first));
        assertNull("Has no TNT for it", run.claim(0, new Object(), HERE, false, job -> order));
        Task second = run.claim(0, new Object(), HERE, true, job -> order);
        assertEquals("Held by the one before", B, second.cell());
        assertTrue(run.isAhead(second));
        assertEquals(Set.of(A), run.getPlacedMeanwhile(second));
        assertFalse(run.isSomethingLeftBefore(second, true));

        run.report(first, Action.Outcome.FAILED, 1);
        assertTrue("Somebody has to do it", run.isSomethingLeftBefore(second, true));
        assertFalse(run.isSomethingLeftBefore(second, false));
        run.putBack(second);
        first = run.claim(1, new Object(), HERE, true, job -> order);
        assertEquals(A, first.cell());
        second = run.claim(1, new Object(), HERE, true, job -> order);
        run.report(first, Action.Outcome.DONE, 2);
        assertFalse("Its turn", run.isAhead(second));
        assertEquals(C, run.claim(2, new Object(), HERE, true, job -> order).cell());
    }

    @Test
    public void nobodyStandsWhereOthersPlaceSomething() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0"));
        Task first = next(run, 0, Kind.PLACE_TNT, A);
        Task second = next(run, 0, Kind.PLACE_TNT, B);
        assertEquals("The last one is not claimed yet", Set.of(B), run.getPlacedMeanwhile(first));
        assertEquals(Set.of(A), run.getPlacedMeanwhile(second));
        run.report(first, Action.Outcome.DONE, 1);
        assertEquals(Set.of(), run.getPlacedMeanwhile(second));
        assertFalse(run.isTriedAgain(second));
        run.report(second, Action.Outcome.FAILED, 1);
        assertTrue(run.isTriedAgain(second));
    }

    @Test
    public void nobodyGetsReadyNextToTheLastBlocks() {
        StationRun run = station(job(placeTnt("1,0,0"), after(10, placeTnt("2,0,0 3,0,0"))));
        LoadOrder order = oneAfterAnother("1,0,0 2,0,0 3,0,0");
        Task first = run.claim(0, new Object(), HERE, true, job -> order);
        assertNull("The last step could fire it", run.claim(0, new Object(), HERE, true, job -> order));
        run.report(first, Action.Outcome.DONE, 1);
        assertEquals(B, run.claim(11, new Object(), HERE, true, job -> order).cell());
        assertNull(run.claim(11, new Object(), HERE, true, job -> order));
    }

    @Test
    public void botsGetReadyForTheNextStep() {
        StationRun run = station(job(set("5,5,5", "delay=3"), placeTnt("1,0,0 2,0,0"), FIRE));
        Task setting = next(run, 0, Kind.CHANGE, new Cell(5, 5, 5));
        Task ready = next(run, 0, Kind.PLACE_TNT, A);
        Task other = next(run, 0, Kind.PLACE_TNT, B);
        assertNull(claim(run, 0, true));
        assertTrue(run.isWanted(ready) && run.isAhead(ready));
        run.release(other);
        run.report(setting, Action.Outcome.DONE, 1);
        assertTrue(run.isWanted(ready));
        assertFalse(run.isAhead(ready));
        assertFalse(run.isWanted(other));
        work(run, 1, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        assertNull("Nobody gets ready for the trigger", claim(run, 1, true));
        run.report(ready, Action.Outcome.DONE, 2);
        next(run, 2, Kind.TRIGGER, TRIGGER);
    }

    @Test
    public void nobodyGetsReadyIfTheModeIsGivenUp() {
        StationRun run = station(job(set("5,5,5", "delay=3"), placeTnt("1,0,0"), FIRE));
        for (int i = 0; i < 3; i++) {
            Task setting = next(run, 0, Kind.CHANGE, new Cell(5, 5, 5));
            Task ready = next(run, 0, Kind.PLACE_TNT, A);
            run.report(setting, Action.Outcome.FAILED, 0);
            if (i == 2) {
                assertFalse(run.isWanted(ready));
            } else {
                assertTrue(run.isSomethingLeftBefore(ready, true));
                run.putBack(ready);
            }
        }
        assertTrue(run.isFinished());
    }

    @Test
    public void usesOtherShotWhenOneFails() {
        StationRun run = station(shot("1,0,0"), shot("2,0,0"));
        Task first = claim(run, 0, true);
        Cell other = first.cell().equals(A) ? B : A;
        run.report(first, Action.Outcome.FAILED, 0);
        for (int i = 1; i < 3; i++) work(run, i, Kind.PLACE_TNT, first.cell(), Action.Outcome.FAILED);
        work(run, 5, Kind.PLACE_TNT, other, Action.Outcome.DONE);
        work(run, 6, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        left(run, 200, other);
        next(run, 200, Kind.PLACE_TNT, other);
    }

    @Test
    public void givesUpWhenNothingWorks() {
        StationRun run = station(shot("1,0,0"));
        for (int i = 0; i < 3; i++) work(run, i, Kind.PLACE_TNT, A, Action.Outcome.FAILED);
        assertNull(claim(run, 10, true));
        assertTrue(run.isFinished());
    }

    @Test
    public void misfireIsTriedAgainAtOnce() {
        for (Job job : List.of(shot("1,0,0"), job(placeTnt("1,0,0")))) {
            StationRun run = station(job);
            work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            if (job.cells(Kind.TRIGGER).contains(TRIGGER)) work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            assertNull(claim(run, 49, true));
            work(run, 50, Kind.CHECK, A, Action.Outcome.DONE);
            work(run, 51, Kind.PLACE_TNT, A, Action.Outcome.UNNECESSARY);
            if (job.cells(Kind.TRIGGER).contains(TRIGGER)) work(run, 51, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            assertFalse(run.isFinished());
            work(run, 101, Kind.CHECK, A, Action.Outcome.DONE);
            assertTrue(run.isFinished());
            next(run, 102, Kind.UNLOAD, A);
        }
    }

    @Test
    public void onlyMisfiresInARowCount() {
        StationRun run = station(shot("1,0,0", 1, 50));
        for (int now = 0; now < 1000; now += 100) {
            work(run, now, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            work(run, now, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            work(run, now + 50, Kind.CHECK, A, Action.Outcome.DONE);
            work(run, now + 50, Kind.PLACE_TNT, A, Action.Outcome.UNNECESSARY);
            work(run, now + 50, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            left(run, now + 100, A);
        }
        assertFalse(run.isFinished());
    }

    @Test
    public void shotsAreCheckedWhenNothingIsMoreImportant() {
        StationRun main = station(shot("1,0,0", 10, 100));
        StationRun same = station(shot("2,0,0", 10, 100));
        StationRun less = station(shot("3,0,0", 5, 100));
        work(main, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(main, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        Gunners<String> gunners = new Gunners<>(List.of(less, main, same), new Random(1));
        assertEquals(List.of(same, main, less), gunners.order("bot", 50, cell -> 0));
        assertEquals(9, main.next(99).orElseThrow().priority());
        assertEquals("Needed for the next shot", 10, main.next(100).orElseThrow().priority());
    }

    @Test
    public void otherModeIsUsedAfterEnoughShots() {
        StationRun run = station(shot("1,0,0", 10, 100).toBuilder().hardLimit(2).build(), shot("2,0,0", 5, 100).toBuilder().hardLimit(1).build());
        for (int now = 0; now < 200; now += 100) {
            work(run, now, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            work(run, now, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            left(run, now + 50, A);
        }
        work(run, 200, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        work(run, 200, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        assertFalse(run.isFinished());
        left(run, 250, B);
        assertTrue(run.isFinished());
        assertNull(claim(run, 5000, true));
    }

    private static void shoot(StationRun run, long now, Cell tnt) {
        work(run, now, Kind.PLACE_TNT, tnt, Action.Outcome.DONE);
        work(run, now, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        left(run, now + 50, tnt);
    }

    @Test
    public void modeIsChangedAfterSoftLimit() {
        StationRun run = station(shot("1,0,0", 10, 100).toBuilder().softLimit(3).build(), shot("2,0,0", 5, 100));
        int now = 0;
        for (Cell tnt : List.of(A, A, A, B, A, A, A, B, A)) {
            shoot(run, now, tnt);
            now += 100;
        }
        assertFalse(run.isFinished());
    }

    /** Every job is another cannon with an additional mode, all share the same limits */
    private static List<StationRun> linked(UnaryOperator<Job> limit, String... tnt) {
        ShotLimits limits = new ShotLimits();
        List<StationRun> stations = new ArrayList<>();
        for (String position : tnt) {
            Job shared = limit.apply(shot(position, 10, 100)).toBuilder().station(position).link("1").build();
            Job other = shot("3,0,0", 5, 100).toBuilder().station(position).name("Other").build();
            stations.add(new StationRun(List.of(shared, other), new Random(1), job -> true, limits));
        }
        limits.watch(stations);
        stations.forEach(station -> station.start(0));
        return stations;
    }

    @Test
    public void linkedModesShareTheHardLimit() {
        List<StationRun> stations = linked(job -> job.toBuilder().hardLimit(2).build(), "1,0,0", "2,0,0");
        shoot(stations.getFirst(), 0, A);
        shoot(stations.getLast(), 0, B);
        shoot(stations.getFirst(), 100, C);
        shoot(stations.getLast(), 100, C);
        assertFalse(stations.getFirst().isFinished());
    }

    @Test
    public void lastLinkedShotIsOnlyLoadedOnce() {
        List<StationRun> stations = linked(job -> job.toBuilder().hardLimit(1).build(), "1,0,0", "2,0,0");
        StationRun first = stations.getFirst();
        StationRun second = stations.getLast();
        work(first, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        assertEquals("Already loaded by the other cannon", 5, second.next(0).orElseThrow().priority());
        work(first, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        assertEquals("Not checked yet", 5, second.next(0).orElseThrow().priority());

        // Did not work, so the shot is not used up
        work(first, 50, Kind.CHECK, A, Action.Outcome.DONE);
        assertEquals(10, second.next(50).orElseThrow().priority());
        shoot(second, 50, B);
        assertEquals("The other cannon was faster", Kind.UNLOAD, claim(first, 100, true).kind());
    }

    @Test
    public void linkedModesShareTheSoftLimit() {
        List<StationRun> stations = linked(job -> job.toBuilder().softLimit(2).build(), "1,0,0", "2,0,0");
        shoot(stations.getFirst(), 0, A);
        shoot(stations.getLast(), 0, B);
        shoot(stations.getLast(), 100, C);
        shoot(stations.getFirst(), 200, A);
    }

    @Test
    public void linkedModesOfTheSameCannonAreOne() {
        Job far = shot("1,0,0", 10, 100).toBuilder().link("1").softLimit(1).build();
        StationRun run = station(far, shot("2,0,0", 9, 100).toBuilder().link("1").softLimit(1).build(), shot("3,0,0", 5, 100));
        shoot(run, 0, A);
        shoot(run, 100, C);
        shoot(run, 200, A);
    }

    @Test
    public void remainingWorkIsKnown() {
        StationRun run = station(job(set("5,5,5", "delay=3"), placeTnt("1,0,0 2,0,0"), after(10, placeTnt("3,0,0")), FIRE));
        assertEquals("Nobody has begun", 0, run.getRemaining());
        Task change = next(run, 0, Kind.CHANGE, new Cell(5, 5, 5));
        assertEquals(5, run.getRemaining());
        run.report(change, Action.Outcome.DONE, 0);
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        assertEquals(3, run.getRemaining());
        next(run, 0, Kind.PLACE_TNT, B);
        assertEquals("Somebody is still doing it", 3, run.getRemaining());
    }

    @Test
    public void tasksAreOnlyHandedOverOnce() {
        StationRun run = station(shot("1,0,0"));
        Task far = next(run, 0, Kind.PLACE_TNT, A);
        assertTrue(run.isFresh(far));
        run.release(far);
        assertFalse(run.isWanted(far));
        Task near = next(run, 0, Kind.PLACE_TNT, A);
        assertFalse(run.isFresh(near));
        run.report(near, Action.Outcome.DONE, 0);
        assertTrue(run.isFresh(next(run, 0, Kind.TRIGGER, TRIGGER)));
    }

    @Test
    public void unreachedCannonsAreNotGivenUp() {
        StationRun cannon = station(shot("1,0,0 2,0,0"));
        Gunners<String> gunners = new Gunners<>(List.of(cannon), new Random(1));
        Task first = claim(cannon, 0, true);
        gunners.assign("near", cannon);
        gunners.arrived("near");
        gunners.assign("far", cannon);
        assertTrue(gunners.isPresent("near"));
        assertFalse(gunners.isPresent("far"));

        Task second = claim(cannon, 0, true);
        cannon.release(second);
        assertFalse("Somebody else continues", gunners.leave("far"));
        cannon.report(first, Action.Outcome.DONE, 0);
        assertTrue(gunners.leave("near"));
        cannon.abandon();
        assertFalse(cannon.inProgress());
        assertFalse(cannon.isFinished());
        assertEquals("What is loaded stays", Set.of(first.cell()), cannon.getLoaded());
        work(cannon, 0, Kind.PLACE_TNT, first.cell(), Action.Outcome.UNNECESSARY);
        next(cannon, 0, Kind.PLACE_TNT, second.cell());
    }

    @Test
    public void hardLimitsMakeAFixedOrder() {
        Job near = shot("2,0,0", 20, 100).toBuilder().hardLimit(2).build();
        StationRun run = station(shot("1,0,0", 10, 100), near, shot("1,0,0", 30, 100).toBuilder().name("Far first").hardLimit(3).build());
        int now = 0;
        for (Cell tnt : List.of(A, A, A, B, B, A, A, A, A)) {
            shoot(run, now, tnt);
            now += 100;
        }
    }

    @Test
    public void softLimitIsIgnoredWithoutAnotherMode() {
        StationRun run = station(shot("1,0,0").toBuilder().softLimit(1).build());
        for (int now = 0; now < 500; now += 100) shoot(run, now, A);

        Job far = shot("1,0,0").toBuilder().softLimit(1).build();
        run = station(1, job -> job.equals(far), far, shot("2,0,0"));
        for (int now = 0; now < 500; now += 100) shoot(run, now, A);
    }

    @Test
    public void misfiresAndPlayersDoNotUseUpShots() {
        StationRun run = station(shot("1,0,0").toBuilder().hardLimit(1).build());
        run.loadedByPlayer(A, 0);
        run.ignited(A, 0);
        assertNull("Belongs to the player", claim(run, 599, true));
        work(run, 600, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 600, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        work(run, 650, Kind.CHECK, A, Action.Outcome.DONE);
        next(run, 650, Kind.PLACE_TNT, A);
        assertFalse(run.isFinished());
    }

    private static Job.Step require(String position, String state) {
        return new Job.Step(0, List.of(new Action(Kind.REQUIRE, Cell.parse(position), state)));
    }

    @Test
    public void modesAreOnlyUsedInTheirTime() {
        StationRun run = station(shot("1,0,0", 5, 100).toBuilder().start(100).build(), shot("2,0,0", 1, 100).toBuilder().end(99).build());
        shoot(run, 0, B);
        shoot(run, 100, A);
        run = station(shot("1,0,0").toBuilder().end(50).build());
        shoot(run, 50, A);
        assertNull(claim(run, 5000, true));
    }

    @Test
    public void loadedCannonIsUnloadedWhenItsTimeIsOver() {
        StationRun run = stuck(mode(1, false, "1,0,0 2,0,0"), mode(2, false, "1,0,0").toBuilder().start(100).end(200).build());
        assertNull("Still needed later", claim(run, 50, true));
        next(run, 201, Kind.UNLOAD, A);
    }

    @Test
    public void requirementIsCheckedBeforeAnythingElse() {
        Job other = lowPriority(job(require("4,4,4", "open=true"), placeTnt("3,0,0"), FIRE));
        StationRun run = stuck(mode(1, false, "1,0,0 2,0,0"), other);
        work(run, 1, Kind.REQUIRE, new Cell(4, 4, 4), Action.Outcome.UNNECESSARY);
        next(run, 1, Kind.UNLOAD, A);
    }

    @Test
    public void otherModeIsUsedUntilRequirementIsFulfilled() {
        Cell shield = new Cell(4, 4, 4);
        StationRun run = station(job(require("4,4,4", "open=true"), placeTnt("1,0,0"), FIRE).toBuilder().priority(5).build(), shot("2,0,0"));
        work(run, 0, Kind.REQUIRE, shield, Action.Outcome.FAILED);
        shoot(run, 0, B);
        shoot(run, 100, B);
        work(run, 200, Kind.REQUIRE, shield, Action.Outcome.UNNECESSARY);
        shoot(run, 200, A);
    }

    @Test
    public void tntStaysWhileRequirementIsNotFulfilled() {
        StationRun run = station(job(placeTnt("1,0,0"), require("4,4,4", "AIR"), FIRE));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 0, Kind.REQUIRE, new Cell(4, 4, 4), Action.Outcome.FAILED);
        assertNull("Neither unloaded nor fired", claim(run, 39, true));
        work(run, 40, Kind.PLACE_TNT, A, Action.Outcome.UNNECESSARY);
        next(run, 40, Kind.REQUIRE, new Cell(4, 4, 4));
    }

    @Test
    public void salvoIsFiredInOrder() {
        Cell first = new Cell(5, 5, 5);
        StationRun run = station(job(placeTnt("1,0,0 2,0,0"), interact("5,5,5"), FIRE));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 0, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        assertEquals("Also dangerous for people next to it", List.of(A, B), run.dangerZone());
        Task use = next(run, 0, Kind.TRIGGER, first);
        assertNull("The second cannon waits for the first one", claim(run, 0, true));
        run.report(use, Action.Outcome.DONE, 0);
        assertNotEquals(first, claim(run, 0, true).cell());
    }

    @Test
    public void cleansUpAfterTheShot() {
        Job job = shot("1,0,0", 1, 100).toBuilder().afterShot(List.of(set("4,4,4", "open=false"), after(80, interact("5,5,5")))).build();
        for (int timeout : new int[]{100, Job.NEVER}) {
            StationRun run = station(job.toBuilder().cannonTimeout(timeout).build());
            shoot(run, 0, A);
            for (int i = 0; i < 3; i++) work(run, 50, Kind.CHANGE, new Cell(4, 4, 4), Action.Outcome.FAILED);
            Task last = next(run, 100, Kind.TRIGGER, new Cell(5, 5, 5));
            assertFalse(run.isDue(129));
            run.report(last, Action.Outcome.DONE, 130);
            if (timeout == Job.NEVER) {
                assertNull(claim(run, 5000, true));
            } else {
                next(run, 130, Kind.PLACE_TNT, A);
            }
        }
    }

    @Test
    public void unreachableTntIsNoMisfire() {
        StationRun run = station(shot("1,0,0"));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        for (int i = 0; i < 3; i++) work(run, 50, Kind.CHECK, A, Action.Outcome.FAILED);
        assertNull(claim(run, 99, true));
        next(run, 100, Kind.PLACE_TNT, A);
    }

    @Test
    public void misfireIsRepeatedBeforeAbandoning() {
        StationRun run = station(shot("1,0,0", 1, Job.NEVER));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        work(run, 50, Kind.CHECK, A, Action.Outcome.DONE);
        next(run, 50, Kind.PLACE_TNT, A);
    }

    @Test
    public void playersReplaceTheCheck() {
        for (boolean loads : new boolean[]{true, false}) {
            StationRun run = station(shot("1,0,0"));
            work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            Task check = next(run, 50, Kind.CHECK, A);
            if (loads) {
                run.loadedByPlayer(A, 60);
            } else {
                run.unloadedByPlayer(A);
            }
            assertFalse(run.isWanted(check));
            assertNull(claim(run, 99, true));
            next(run, 700, Kind.PLACE_TNT, A);
        }
    }

    @Test
    public void fewestChangesAreDone() {
        for (int seed = 0; seed < 10; seed++) {
            StationRun run = station(seed, job -> true, mode(1, false, "1,0,0 2,0,0"), mode(2, false, "3,0,0"));
            work(run, 0, Kind.CHANGE, new Cell(5, 5, 5), Action.Outcome.DONE);
            work(run, 0, Kind.PLACE_TNT, C, Action.Outcome.DONE);
            work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        }

        // Both need one TNT, but the setting of the first shot is still there
        for (int seed = 0; seed < 10; seed++) {
            StationRun run = station(seed, job -> true, mode(1, false, "1,0,0"), mode(2, false, "1,0,0"));
            Task first = next(run, 0, Kind.CHANGE, new Cell(5, 5, 5));
            run.report(first, Action.Outcome.DONE, 0);
            work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            left(run, 50, A);
            assertEquals(first.action(), next(run, 100, Kind.CHANGE, new Cell(5, 5, 5)).action());
        }
    }

    @Test
    public void priorityIsMoreImportantThanChanges() {
        StationRun run = station(lowPriority(mode(1, false, "1,0,0")), mode(2, false, "1,0,0 2,0,0 3,0,0"));
        assertEquals("delay=2", claim(run, 0, true).action().state());
    }

    @Test
    public void workOfDeadBotIsTakenOver() {
        StationRun run = station(shot("1,0,0"));
        Task lost = next(run, 0, Kind.PLACE_TNT, A);
        run.release(lost);
        work(run, 1, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        run.report(lost, Action.Outcome.FAILED, 2);
        next(run, 3, Kind.TRIGGER, TRIGGER);
    }

    @Test
    public void helpOfPlayersIsNoMisfire() {
        StationRun run = station(shot("1,0,0 2,0,0"));
        Task task = next(run, 0, Kind.PLACE_TNT, A);
        run.loadedByPlayer(A, 1);
        run.loadedByPlayer(B, 1);
        run.report(task, Action.Outcome.UNNECESSARY, 2);
        work(run, 3, Kind.PLACE_TNT, B, Action.Outcome.UNNECESSARY);
        work(run, 4, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        left(run, 54, A);
        left(run, 54, B);
        next(run, 104, Kind.PLACE_TNT, A);
    }

    @Test
    public void cannonLoadedByPlayerIsLeftAlone() {
        StationRun run = station(shot("1,0,0"));
        run.loadedByPlayer(C, 0);
        run.loadedByPlayer(A, 0);
        assertNull(claim(run, 599, true));
        next(run, 600, Kind.PLACE_TNT, A);
    }

    @Test
    public void startsOverWhenPlayerTriggers() {
        StationRun run = station(shot("1,0,0 2,0,0"));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        Task stale = next(run, 1, Kind.PLACE_TNT, B);
        assertTrue(run.isWanted(stale));
        run.ignited(A, 2);
        assertFalse(run.isWanted(stale));
        assertNull(claim(run, 101, true));
        next(run, 102, Kind.PLACE_TNT, A);
    }

    @Test
    public void nobodyHasToLookAfterSeeingTheShot() {
        Job job = shot("1,0,0 2,0,0").toBuilder().hardLimit(1).afterShot(List.of(interact("5,5,5"))).build();
        for (boolean late : new boolean[]{true, false}) {
            StationRun run = station(job);
            work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            work(run, 0, Kind.PLACE_TNT, B, Action.Outcome.DONE);
            Task trigger = next(run, 0, Kind.TRIGGER, TRIGGER);
            // Can already happen while the bot is still clicking
            if (!late) run.ignited(A, 0);
            run.report(trigger, Action.Outcome.DONE, 0);
            if (late) run.ignited(B, 4);
            assertNull("TNT is still in the cannon", claim(run, 49, true));
            work(run, 50, Kind.TRIGGER, new Cell(5, 5, 5), Action.Outcome.DONE);
            assertTrue("Shot was not counted", run.isFinished());
        }
    }

    @Test
    public void loadingEndsWhenCannonFiresOnItsOwn() {
        for (boolean placing : new boolean[]{true, false}) {
            StationRun run = station(job(placeTnt("1,0,0"), placeTnt("2,0,0 3,0,0")).toBuilder().hardLimit(1).build());
            work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            Task igniting = claim(run, 0, true);
            if (placing) run.ignited(igniting.cell(), 0);
            run.report(igniting, Action.Outcome.DONE, 0);
            if (!placing) run.ignited(A, 0);
            assertNull(claim(run, 49, true));
            assertTrue(run.getLoaded().isEmpty());
            assertTrue("Shot was not counted", run.isFinished());
        }
    }

    @Test
    public void loadingContinuesAfterOwnTrigger() {
        StationRun run = station(job(placeTnt("1,0,0"), FIRE, after(3, placeTnt("2,0,0")), placeTnt("3,0,0")));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        run.ignited(A, 2);
        work(run, 3, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        work(run, 3, Kind.PLACE_TNT, C, Action.Outcome.DONE);
        next(run, 53, Kind.CHECK, B);
    }

    @Test
    public void waitsForBotWithTnt() {
        StationRun run = station(shot("1,0,0"));
        assertNull(claim(run, 0, false));
        assertTrue(run.needsTnt());
        next(run, 1, Kind.PLACE_TNT, A);
    }

    @Test
    public void botsAreInTimeAfterLongDelays() {
        StationRun run = station(job(after(200, placeTnt("1,0,0")), FIRE));
        assertNull("Bot is blocked too early", claim(run, 0, true));
        assertNull(claim(run, 139, true));
        Task task = next(run, 140, Kind.PLACE_TNT, A);
        assertFalse(run.isDue(199));
        assertTrue(run.isDue(200));
    }

    @Test
    public void setupGoesOnWithoutBrokenBlocks() {
        StationRun run = station(job(interact("1,0,0"), interact("2,0,0")).toBuilder().phase(FightState.POST_SCHEM_SETUP).cannonTimeout(Job.NEVER).build());
        for (int i = 0; i < 3; i++) work(run, i, Kind.TRIGGER, A, Action.Outcome.FAILED);
        assertFalse(run.isFinished());
        work(run, 5, Kind.TRIGGER, B, Action.Outcome.DONE);
        assertTrue(run.isFinished());
    }

    @Test
    public void everybodyLeavesBeforeTheLastBlock() {
        StationRun run = station(job(placeTnt("1,0,0"), placeTnt("2,0,0"), after(12, placeTnt("3,0,0"))));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        assertEquals(List.of(), run.dangerZone());
        work(run, 1, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        assertEquals(List.of(A, B, C), run.dangerZone());
        work(run, 13, Kind.PLACE_TNT, C, Action.Outcome.DONE);
        assertEquals(List.of(), run.dangerZone());
    }

    @Test
    public void higherPriorityIsShotFirst() {
        StationRun run = station(shot("1,0,0", 5, 100), shot("2,0,0", 10, 100));
        for (int now = 0; now < 500; now += 100) {
            work(run, now, Kind.PLACE_TNT, B, Action.Outcome.DONE);
            work(run, now, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            left(run, now + 50, B);
        }
        for (int i = 0; i < 3; i++) work(run, 500, Kind.PLACE_TNT, B, Action.Outcome.FAILED);
        next(run, 501, Kind.PLACE_TNT, A);
    }

    @Test
    public void cannonIsAbandonedInAllModes() {
        StationRun run = station(shot("1,0,0", 5, 100), shot("2,0,0", 10, Job.NEVER));
        work(run, 0, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        left(run, 50, B);
        assertNull(claim(run, 5000, true));
        assertTrue(run.isFinished());

        run = station(shot("2,0,0", 10, Job.NEVER));
        run.loadedByPlayer(B, 0);
        run.ignited(B, 0);
        assertNull("Players can do that as well", claim(run, 5000, true));
    }

    @Test
    public void nothingIsDoneBeforeTheFight() {
        StationRun run = new StationRun(List.of(shot("1,0,0")), new Random(1), job -> true, new ShotLimits());
        assertNull(claim(run, 5, true));
        run.start(10);
        run.start(20);
        next(run, 10, Kind.PLACE_TNT, A);
    }

    @Test
    public void shotsMissingTheEnemyAreAvoided() {
        Job high = flying("1,0,0", cells("0,0,0 0,40,80"));
        Job low = flying("2,0,0", cells("0,0,0 0,10,80"));
        assertTrue("Flight between the recorded positions ignored", low.crosses(cell -> cell.z() == 40 && cell.y() == 5));
        assertFalse(high.crosses(cell -> cell.z() == 40 && cell.y() == 5));
        for (int seed = 0; seed < 10; seed++) {
            next(station(seed, job -> job == low, high, low), 0, Kind.PLACE_TNT, B);
        }
        assertNull("Nothing to gain", claim(station(1, job -> false, high), 0, true));
    }

    @Test
    public void onlyUnneededTntIsRemoved() {
        StationRun run = stuck(mode(1, false, "1,0,0 2,0,0"), lowPriority(mode(2, false, "3,0,0")));
        work(run, 1, Kind.UNLOAD, A, Action.Outcome.DONE);
        next(run, 1, Kind.CHANGE, new Cell(5, 5, 5));

        run = stuck(mode(1, false, "1,0,0 2,0,0"), lowPriority(mode(2, false, "3,0,0")), lowPriority(mode(3, false, "1,0,0 3,0,0")));
        work(run, 1, Kind.CHANGE, new Cell(5, 5, 5), Action.Outcome.DONE);
        work(run, 1, Kind.PLACE_TNT, C, Action.Outcome.DONE);
        work(run, 1, Kind.PLACE_TNT, A, Action.Outcome.UNNECESSARY);
        work(run, 1, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
    }

    @Test
    public void inoperableCannonIsUnloaded() {
        StationRun run = stuck(mode(1, false, "1,0,0 2,0,0"));
        assertTrue(run.isFinished());
        work(run, 1, Kind.UNLOAD, A, Action.Outcome.DONE);
        assertNull(claim(run, 2, true));

        run = stuck(mode(1, false, "1,0,0 2,0,0"));
        for (int i = 0; i < 3; i++) work(run, 1, Kind.UNLOAD, A, Action.Outcome.FAILED);
        assertNull("Tried forever", claim(run, 2, true));
    }

    @Test
    public void volatileCannonIsUnloadedBeforeChangingIt() {
        for (boolean first : new boolean[]{true, false}) {
            StationRun run = stuck(mode(1, first, "1,0,0 2,0,0"), lowPriority(mode(2, !first, "1,0,0 3,0,0")));
            work(run, 1, Kind.UNLOAD, A, Action.Outcome.DONE);
            work(run, 1, Kind.CHANGE, new Cell(5, 5, 5), Action.Outcome.DONE);
            next(run, 1, Kind.PLACE_TNT, C);
        }

        StationRun run = stuck(mode(1, true, "1,0,0 2,0,0"), lowPriority(mode(1, true, "1,0,0 3,0,0")));
        assertEquals("Nothing is changed", Kind.CHANGE, claim(run, 1, true).kind());
    }

    @Test
    public void volatileCannonIsLeftAloneIfItCannotBeUnloaded() {
        StationRun run = stuck(mode(1, true, "1,0,0 2,0,0"), lowPriority(mode(2, false, "3,0,0")));
        for (int i = 0; i < 3; i++) work(run, 1, Kind.UNLOAD, A, Action.Outcome.FAILED);
        assertNull(claim(run, 1000, true));
        run.unloadedByPlayer(A);
        next(run, 1000, Kind.CHANGE, new Cell(5, 5, 5));
    }

    @Test
    public void volatileCannonLoadedByPlayerKeepsItsMode() {
        StationRun run = station(mode(1, true, "1,0,0"), mode(2, false, "3,0,0"));
        run.loadedByPlayer(A, 0);
        Task task = claim(run, 600, true);
        assertEquals("delay=1", task.action().state());
    }

    @Test
    public void lastBotFinishesBeforeMoreUrgentCannon() {
        StationRun main = station(shot("3,0,0", 10, 100));
        StationRun other = station(shot("1,0,0 2,0,0"));
        main.loadedByPlayer(C, 0);
        main.ignited(C, 0);
        Gunners<String> gunners = new Gunners<>(List.of(main, other), new Random(1));
        assertSame(other, begin(gunners, "first"));
        assertSame(other, begin(gunners, "second"));
        assertSame("The other one is still on its way", other, gunners.order("first", 700, cell -> 0).getFirst());
        gunners.arrived("second");
        assertSame("One of two bots can leave", main, gunners.order("first", 700, cell -> 0).getFirst());
        gunners.assign("first", main);
        assertNotNull(claim(main, 700, true));
        assertSame("Cannon left loaded", other, gunners.order("second", 700, cell -> 0).getFirst());
    }

    @Test
    public void whoeverCameLaterLeavesForTheMoreUrgentCannon() {
        StationRun main = station(shot("3,0,0", 10, 100));
        StationRun other = station(shot("1,0,0 2,0,0"));
        main.loadedByPlayer(C, 0);
        main.ignited(C, 0);
        Gunners<String> gunners = new Gunners<>(List.of(main, other), new Random(1));
        begin(gunners, "first");
        gunners.arrived("first");
        begin(gunners, "second");
        gunners.arrived("second");
        assertSame("Was there before", other, gunners.order("first", 700, cell -> 0).getFirst());
        assertSame(main, gunners.order("second", 700, cell -> 0).getFirst());
        gunners.left("first");
        assertSame("Has to come back first", other, gunners.order("second", 700, cell -> 0).getFirst());
    }

    private static StationRun first(Gunners<String> gunners, String bot) {
        return gunners.order(bot, 0, cell -> 0).getFirst();
    }

    private static StationRun begin(Gunners<String> gunners, String bot) {
        StationRun station = first(gunners, bot);
        assertNotNull(claim(station, 0, true));
        gunners.assign(bot, station);
        return station;
    }

    @Test
    public void botsSpreadOverTheCannons() {
        Gunners<String> gunners = new Gunners<>(List.of(station(shot("1,0,0 2,0,0")), station(shot("1,0,0 2,0,0"))), new Random(1));
        StationRun first = begin(gunners, "first");
        StationRun second = begin(gunners, "second");
        assertNotSame(first, second);
        assertSame("Bot left its cannon", first, first(gunners, "first"));
        assertTrue(gunners.isNeeded("first"));
        gunners.assign("third", first);
        assertTrue("The third bot is not there yet", gunners.isNeeded("first"));
        gunners.arrived("third");
        assertFalse(gunners.isNeeded("first"));
        gunners.left("third");
        assertTrue("The third bot gets TNT", gunners.isNeeded("first"));
        gunners.arrived("third");
        gunners.assign("third", second);
        gunners.assign("third", first);
        assertTrue("It has to come back first", gunners.isNeeded("first"));
        assertSame("Fourth bot joined the busier cannon", second, first(gunners, "fourth"));
    }

    @Test
    public void mainCannonIsLoadedTogetherFirst() {
        StationRun main = station(shot("1,0,0 2,0,0", 10, Job.NEVER));
        StationRun other = station(shot("3,0,0 4,0,0"));
        Gunners<String> gunners = new Gunners<>(List.of(other, main), new Random(1));
        assertSame(main, begin(gunners, "first"));
        assertSame(main, begin(gunners, "second"));
        assertNull("Third bot goes on to the other cannon", claim(main, 0, true));
        assertSame(other, gunners.order("third", 0, cell -> 0).get(1));
    }

    @Test
    public void botIsFreeAfterTheShot() {
        StationRun run = station(shot("1,0,0"));
        Gunners<String> gunners = new Gunners<>(List.of(run), new Random(1));
        Task task = next(run, 0, Kind.PLACE_TNT, A);
        gunners.assign("bot", run);
        run.report(task, Action.Outcome.DONE, 1);
        assertSame(run, gunners.own("bot"));
        work(run, 2, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        assertNull(gunners.own("bot"));
        assertEquals(Optional.empty(), run.next(3));
    }

    @Test
    public void onlyLeavesCannonsWithoutTnt() {
        StationRun cannon = station(shot("1,0,0 2,0,0"));
        Gunners<String> gunners = new Gunners<>(List.of(cannon), new Random(1));
        Task task = claim(cannon, 0, true);
        gunners.assign("bot", cannon);
        gunners.arrived("bot");
        cannon.putBack(task);
        assertTrue(gunners.isNeeded("bot"));
        assertTrue("Nothing is loaded yet", gunners.leaveUnloaded("bot"));
        assertFalse(cannon.inProgress());

        task = claim(cannon, 1, true);
        gunners.assign("bot", cannon);
        gunners.arrived("bot");
        cannon.report(task, Action.Outcome.DONE, 1);
        assertFalse("Cannon left loaded", gunners.leaveUnloaded("bot"));
        assertTrue(cannon.inProgress());
        gunners.assign("other", cannon);
        gunners.arrived("other");
        assertTrue("The other one finishes it", gunners.leaveUnloaded("bot"));
        assertTrue(cannon.inProgress());
    }

    @Test
    public void abandonedCannonIsFinishedFirst() {
        StationRun begun = station(shot("2,0,0"));
        Gunners<String> gunners = new Gunners<>(List.of(station(shot("1,0,0")), begun, station(shot("3,0,0"))), new Random(1));
        Task task = claim(begun, 0, true);
        gunners.assign("dead", begun);
        begun.release(task);
        gunners.remove("dead");
        assertSame(begun, first(gunners, "bot"));
    }

    private static Job repeated(String state, String tnt) {
        Action.Until until = new Action.Until(new Cell(4, 3, 1), state, 20);
        return job(new Job.Step(0, List.of(new Action(Kind.TRIGGER, new Cell(5, 5, 5), null, until))), placeTnt(tnt), FIRE).toBuilder().name(state).build();
    }

    @Test
    public void repeatedTriggerIsASetting() {
        assertFalse(repeated("lit=true", "1,0,0").hasSameSettings(repeated("lit=false", "1,0,0")));
        for (int seed = 0; seed < 10; seed++) {
            StationRun run = station(seed, job -> true, repeated("lit=true", "1,0,0"), repeated("lit=false", "1,0,0"));
            Task first = next(run, 0, Kind.TRIGGER, new Cell(5, 5, 5));
            run.report(first, Action.Outcome.DONE, 0);
            assertEquals("Does not fire", List.of(), run.dangerZone());
            work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            left(run, 50, A);
            assertEquals("Fewest changes", first.action(), next(run, 100, Kind.TRIGGER, new Cell(5, 5, 5)).action());
        }
    }

    @Test
    public void onlyOneLampIsLit() {
        Cell button = new Cell(5, 5, 5);
        Action untilA = new Action(Kind.TRIGGER, button, null, new Action.Until(new Cell(6, 6, 6), "lit=true", 20));
        Action untilB = new Action(Kind.TRIGGER, button, null, new Action.Until(new Cell(7, 7, 7), "lit=true", 20));
        Job a = job(new Job.Step(0, List.of(untilA)), placeTnt("1,0,0"), FIRE).toBuilder().name("A").softLimit(1).build();
        Job b = job(new Job.Step(0, List.of(untilB)), placeTnt("1,0,0"), FIRE).toBuilder().name("B").build();
        assertFalse(a.hasSameSettings(b));
        for (int seed = 0; seed < 20; seed++) {
            StationRun run = station(seed, job -> true, a, b);
            boolean wasB = false;
            for (int now = 0; now < 400; now += 100) {
                Task click = next(run, now, Kind.TRIGGER, button);
                if (wasB) assertEquals("The other lamp is off again", untilB, click.action());
                wasB = click.action().equals(untilB);
                run.report(click, Action.Outcome.DONE, now);
                work(run, now, Kind.PLACE_TNT, A, Action.Outcome.DONE);
                work(run, now, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
                left(run, now + 50L, A);
            }
        }
    }

    @Test
    public void otherModeIsUsedIfRepeatingDoesNotHelp() {
        Cell button = new Cell(5, 5, 5);
        StationRun run = station(repeated("lit=true", "1,0,0").toBuilder().priority(5).build(), shot("2,0,0"));
        work(run, 0, Kind.TRIGGER, button, Action.Outcome.FAILED);
        work(run, 0, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        left(run, 50, B);
        work(run, 200, Kind.TRIGGER, button, Action.Outcome.DONE);
        next(run, 200, Kind.PLACE_TNT, A);
    }

    @Test
    public void setupGoesOnIfRepeatingDoesNotHelp() {
        Job setup = repeated("lit=true", "1,0,0").toBuilder().phase(FightState.POST_SCHEM_SETUP).build();
        StationRun run = station(setup);
        for (int i = 0; i < 3; i++) work(run, 0, Kind.TRIGGER, new Cell(5, 5, 5), Action.Outcome.FAILED);
        next(run, 0, Kind.PLACE_TNT, A);
    }

    @Test
    public void brokenModeIsUsedAgainAfterRepair() {
        StationRun run = station(shot("1,0,0"));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        for (int i = 0; i < 3; i++) work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.FAILED);
        assertTrue(run.isFinished());
        assertTrue("Would be used again", run.isRepairable(1));

        run.repaired();
        assertFalse(run.isFinished());
        work(run, 1, Kind.PLACE_TNT, A, Action.Outcome.UNNECESSARY);
        work(run, 1, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        assertFalse("Shot is on its way", run.isRepairable(2));
        assertTrue(run.isRepairable(60));
    }

    @Test
    public void abandonedCannonIsNotRepaired() {
        StationRun run = station(shot("1,0,0").toBuilder().hardLimit(1).build());
        shoot(run, 0, A);
        assertFalse(run.isRepairable(1000));
    }

    @Test
    public void visibleHolesAreRepaired() {
        StationRun run = station(shot("1,0,0"));
        StationRun other = station(shot("30,0,0"));
        Repairs repairs = new Repairs(List.of(run, other));
        repairs.add(new Cell(9, 9, 6), "wire", false);
        repairs.add(new Cell(1, 2, 0), "stone", true);
        assertNull("Nobody sees it", repairs.claim(run, HERE, hole -> false, 0));
        for (int i = 0; i < 3; i++) work(run, 0, i == 0 ? Kind.PLACE_TNT : Kind.TRIGGER, i == 0 ? A : TRIGGER, i == 0 ? Action.Outcome.DONE : Action.Outcome.FAILED);
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.FAILED);
        assertTrue(run.isFinished());

        Task wall = repairs.claim(run, HERE, hole -> true, 0);
        assertEquals(new Action(Kind.REPAIR, new Cell(1, 2, 0), "stone"), wall.action());
        Task wire = repairs.claim(run, HERE, hole -> true, 0);
        assertEquals(new Cell(9, 9, 6), wire.cell());
        assertNull("Everybody has something to do", repairs.claim(run, HERE, hole -> true, 0));
        repairs.release(wall);
        assertNotNull("Somebody else takes over", repairs.claim(run, HERE, hole -> true, 0));

        repairs.report(wall, Action.Outcome.FAILED, 0);
        assertNull("Not easy", repairs.claim(run, HERE, hole -> true, 0));
        assertTrue(run.isFinished());
        repairs.report(wire, Action.Outcome.DONE, 0);
        assertFalse(run.isFinished());
    }

    @Test
    public void cannonWithoutItsWallIsGivenUp() {
        StationRun run = station(shot("1,0,0"), shot("5,0,0"));
        StationRun other = station(shot("30,0,0"));
        Repairs repairs = new Repairs(List.of(run, other));
        Cell wall = new Cell(1, 1, 0);
        Task loading = claim(run, 0, true);
        repairs.add(new Cell(1, 2, 0), "stone", true);
        repairs.add(new Cell(1, 0, 1), "wire", false);
        repairs.inspect(run, cell -> true, hole -> false, 0);
        assertTrue("Nothing is placed against these", run.isWanted(loading));

        repairs.add(wall, "stone", true);
        repairs.inspect(run, cell -> false, hole -> false, 0);
        repairs.inspect(run, cell -> true, hole -> hole.cell().equals(wall), 0);
        Task repair = repairs.claim(run, HERE, hole -> hole.cell().equals(wall), 0);
        repairs.inspect(run, cell -> true, hole -> false, 0);
        assertTrue("Not seen, can be repaired, or somebody is just repairing it", run.isWanted(loading));
        repairs.report(repair, Action.Outcome.FAILED, 0);
        repairs.inspect(run, cell -> true, hole -> hole.cell().equals(wall), 0);
        repairs.inspect(other, cell -> true, hole -> false, 0);

        assertTrue("No mode is left", run.isFinished());
        assertFalse("Stops at once", run.isWanted(loading));
        assertFalse("Not its damage", other.isFinished());
        assertNull(claim(run, 0, true));
        run.repaired();
        assertNotNull(claim(run, 0, true));
    }

    @Test
    public void loadingStopsWithoutTheTrigger() {
        Job automatic = job(placeTnt("1,0,0 2,0,0")).toBuilder().name("Automatic").priority(0).build();
        StationRun run = station(shot("1,0,0 2,0,0"), automatic);
        Repairs repairs = new Repairs(List.of(run));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        Task loading = next(run, 0, Kind.PLACE_TNT, B);
        repairs.add(TRIGGER, "button", false);
        repairs.inspect(run, cell -> false, hole -> false, 0);
        assertTrue("Nobody sees it", run.isWanted(loading));

        repairs.inspect(run, cell -> true, hole -> false, 0);
        assertFalse(run.isWanted(loading));
        assertFalse("The other mode does not need it", run.isFinished());
        assertEquals("Automatic", run.next(0).orElseThrow().name());
        assertEquals("What is loaded stays", Set.of(A), run.getLoaded());
    }

    @Test
    public void heavyDamageIsLeftAlone() {
        StationRun run = station(shot("1,0,0"));
        StationRun other = station(job(placeTnt("30,0,0"), interact("31,0,0")));
        Repairs repairs = new Repairs(List.of(run, other));
        for (int i = 0; i < 11; i++) repairs.add(new Cell(i % 4, 1 + i / 4, 0), "stone", true);
        assertNull(repairs.claim(run, HERE, hole -> true, 0));
        assertNotNull("Does not see all of it", repairs.claim(run, HERE, hole -> hole.cell().y() == 1, 0));
        assertNull("Not its damage", repairs.claim(other, HERE, hole -> true, 0));
    }

    @Test
    public void rotatedShipIsMirrored() {
        assertEquals(new Cell(11, 7, 13), new Cell(1, 2, 3).pasted(new Cell(10, 5, 10), false));
        assertEquals(new Cell(9, 7, 7), new Cell(1, 2, 3).pasted(new Cell(10, 5, 10), true));
    }

    @Test
    public void botsWaitAtTheCannonWhereTheyBegin() {
        StationRun setup = station(shot("1,0,0").toBuilder().phase(FightState.POST_SCHEM_SETUP).priority(9).build());
        StationRun late = station(shot("2,0,0").toBuilder().start(100).priority(9).build());
        StationRun useless = station(1, job -> false, shot("3,0,0"));
        StationRun left = station(shot("4,0,0"));
        StationRun right = station(shot("5,0,0"));

        Set<StationRun> chosen = new HashSet<>();
        Random random = new Random(1);
        for (int i = 0; i < 20; i++) {
            Gunners<String> gunners = new Gunners<>(List.of(setup, late, useless, left, right), random);
            StationRun first = gunners.opening("a");
            StationRun second = first == left ? right : left;
            chosen.add(first);
            assertSame("The next bot takes the other one", second, gunners.opening("b"));
            assertSame("It does not change its mind", first, gunners.opening("a"));

            List<StationRun> order = gunners.order("b", 0, cell -> 0);
            assertTrue(order.indexOf(second) < order.indexOf(first));
        }
        assertEquals("Not every team begins with the same one", Set.of(left, right), chosen);
    }

    @Test
    public void triggerIsInspectedBeforeAnythingElse() {
        Job inspected = shot("1,0,0").inspecting(new Cell(9, 9, 9));
        StationRun run = station(inspected, lowPriority(shot("2,0,0")));
        Task look = claim(run, 0, true);
        assertEquals(Kind.INSPECT, look.kind());
        run.report(look, Action.Outcome.UNNECESSARY, 0);
        assertEquals(new Cell(1, 0, 0), claim(run, 0, true).cell());

        run = station(inspected, lowPriority(shot("2,0,0")));
        run.report(claim(run, 0, true), Action.Outcome.FAILED, 0);
        assertEquals("The other mode is still fine", new Cell(2, 0, 0), claim(run, 0, true).cell());
    }

    @Test
    public void triggerIsInspectedAgainAfterARepair() {
        StationRun run = station(shot("1,0,0").inspecting(new Cell(9, 9, 9)));
        run.report(claim(run, 0, true), Action.Outcome.FAILED, 0);
        assertNull(claim(run, 0, true));
        run.repaired();
        assertEquals(Kind.INSPECT, claim(run, 0, true).kind());
    }

    private static StationRun unstarted(Random random, Job... jobs) {
        return new StationRun(List.of(jobs), random, job -> true, new ShotLimits());
    }

    @Test
    public void firstModeIsSetBeforeTheFight() {
        Set<String> chosen = new HashSet<>();
        Random random = new Random(1);
        for (int i = 0; i < 20; i++) {
            StationRun run = unstarted(random, mode(1, false, "1,0,0"), mode(2, false, "1,0,0 2,0,0"));
            Task change = claim(run, 0, true);
            assertEquals(Kind.CHANGE, change.kind());
            chosen.add(change.action().state());
            run.report(change, Action.Outcome.DONE, 0);
            assertNull("No TNT before the fight", claim(run, 1, true));

            run.start(100);
            Job first = run.next(100).orElseThrow();
            assertEquals("The chosen mode is also used", change.action().state(), first.actions().findFirst().orElseThrow().state());
        }
        assertEquals("Also the one with more TNT", Set.of("delay=1", "delay=2"), chosen);
    }

    @Test
    public void settingsNextToTntAreAlsoMadeBeforeTheFight() {
        Job.Step mixed = new Job.Step(0, List.of(new Action(Kind.CHANGE, new Cell(5, 5, 5), "delay=2"), new Action(Kind.PLACE_TNT, new Cell(1, 0, 0))));
        StationRun run = unstarted(new Random(1), job(mixed, set("6,6,6", "delay=3"), FIRE));
        run.report(claim(run, 0, true), Action.Outcome.DONE, 0);
        assertNull("The other one has to wait for the TNT", claim(run, 0, true));
    }

    @Test
    public void nothingToSetBeforeTheFight() {
        StationRun run = unstarted(new Random(1), shot("1,0,0"));
        assertNull(claim(run, 0, true));
        run.start(10);
        assertEquals(Kind.PLACE_TNT, claim(run, 10, true).kind());
    }

    @Test
    public void unfinishedPreparationContinuesInTheFight() {
        StationRun run = unstarted(new Random(1), mode(2, false, "1,0,0"));
        Task change = claim(run, 0, true);
        run.start(10);
        assertTrue(run.isWanted(change));
        for (int i = 0; i < 3; i++) {
            run.report(change, Action.Outcome.FAILED, 10);
            change = claim(run, 10, true);
        }
        assertEquals("Tried again for the shot itself", Kind.CHANGE, change.kind());
    }

    @Test
    public void loadsAwayFromTheTriggerBelowItselfAndThenBackTowardsIt() {
        // The trigger is at 9,9,9
        StationRun run = station(shot("8,5,9 1,5,9 5,5,9 8,4,9 2,4,9 7,3,9 8,6,9 8,7,9"));
        List<Cell> loaded = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Task task = run.claim(0, "bot", new Cell(8, 5, 8), true, job -> LoadOrder.ANY);
            loaded.add(task.cell());
            run.report(task, Action.Outcome.DONE, 0);
        }
        assertEquals("Chamber by chamber", cells("8,4,9 8,7,9 8,6,9 8,5,9 7,3,9 5,5,9 2,4,9 1,5,9"), loaded);
    }

    @Test
    public void onlyTheOwnCannonIsSetBeforeTheFight() {
        Random random = new Random(1);
        List<StationRun> cannons = List.of(unstarted(random, mode(1, false, "1,0,0")), unstarted(random, mode(2, false, "2,0,0")), unstarted(random, mode(3, false, "3,0,0")));
        Gunners<String> gunners = new Gunners<>(cannons, random);
        assertEquals("Not during the setup", List.of(), gunners.preparing("A", 0, cell -> 0, false));

        StationRun first = gunners.opening("A");
        StationRun second = gunners.opening("B");
        assertNotSame(first, second);
        assertEquals(List.of(first), gunners.preparing("A", 0, cell -> 0, true));

        Task change = claim(first, 0, true);
        gunners.assign("A", first);
        assertEquals("Does not help at the other one", List.of(second), gunners.preparing("B", 0, cell -> 0, true));
        first.report(change, Action.Outcome.DONE, 0);
        assertEquals("Stays there", List.of(first), gunners.preparing("A", 1, cell -> 0, true));
        assertSame(first, gunners.cannon("A"));
    }

    @Test
    public void changesToTheNearestOtherCannon() {
        StationRun current = station(job(placeTnt("1,0,0"), interact("1,1,0")));
        StationRun near = station(job(placeTnt("5,0,0"), interact("5,1,0")));
        StationRun far = station(job(placeTnt("20,0,0"), interact("20,1,0")));
        StationRun urgent = station(job(placeTnt("40,0,0"), interact("40,1,0")).toBuilder().priority(5).build());
        for (int seed = 0; seed < 10; seed++) {
            Gunners<String> gunners = new Gunners<>(List.of(far, current, urgent, near), new Random(seed));
            gunners.assign("bot", current);
            assertEquals(List.of(urgent, near, far, current), gunners.order("bot", 0, Cell::x));
        }
    }

    @Test
    public void knowsWhichCannonsAreNextToIgnitedTnt() {
        StationRun cannon = station(job(placeTnt("10,0,0"), interact("20,1,0")));
        assertTrue("In between", cannon.isNear(Set.of(new Cell(15, 5, 0)), 13));
        assertTrue("Any of it", cannon.isNear(Set.of(new Cell(-50, 0, 0), new Cell(32, 1, 0)), 13));
        assertFalse(cannon.isNear(Set.of(new Cell(33, 1, 0), new Cell(-3, 0, 0)), 13));
    }

    /** Loads and fires three TNT, and looks for them afterwards */
    private static void fireAndLook(StationRun run, int now, Action.Outcome... looks) {
        for (Cell cell : List.of(A, B, C)) {
            Task task = claim(run, now, true);
            if (task.kind() == Kind.PLACE_TNT) run.report(task, Action.Outcome.DONE, now);
        }
        work(run, now, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        for (Action.Outcome look : looks) {
            Task check = claim(run, now + 50, true);
            assertEquals(Kind.CHECK, check.kind());
            run.report(check, look, now + 50);
        }
    }

    @Test
    public void fewTntLeftAreNoMisfire() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0"));
        for (int now = 0; now < 1000; now += 100) {
            fireAndLook(run, now, Action.Outcome.DONE, Action.Outcome.UNNECESSARY, Action.Outcome.UNNECESSARY);
            assertNull("Successful, so the cannon timeout counts", claim(run, now + 99, true));
        }
        assertFalse(run.isFinished());
    }

    @Test
    public void otherModesRemoveWhatIsLeft() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0", 5, 50).toBuilder().hardLimit(1).build(), shot("4,0,0", 1, 50));
        fireAndLook(run, 0, Action.Outcome.DONE, Action.Outcome.UNNECESSARY, Action.Outcome.UNNECESSARY);
        assertEquals(Kind.UNLOAD, claim(run, 60, true).kind());
        assertEquals(1, run.getLoaded().size());
    }

    @Test
    public void mostTntLeftIsAMisfire() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0"));
        fireAndLook(run, 0, Action.Outcome.UNNECESSARY, Action.Outcome.DONE, Action.Outcome.DONE);
        assertEquals("Only the missing one", 2, run.getLoaded().size());
        assertEquals(Kind.PLACE_TNT, claim(run, 50, true).kind());
    }

    @Test
    public void hiddenPlacesDoNotCount() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0"));
        fireAndLook(run, 0, Action.Outcome.UNNECESSARY, Action.Outcome.FAILED, Action.Outcome.FAILED);
        assertNull("Successful", claim(run, 99, true));
    }

    @Test
    public void firesTheSameModeAgain() {
        for (int seed = 0; seed < 10; seed++) {
            // Has to change after every shot, and the other one is more urgent as soon as it starts
            Job soft = mode(1, false, "1,0,0").toBuilder().softLimit(1).build();
            Job urgent = mode(2, false, "1,0,0").toBuilder().priority(5).start(20).build();
            StationRun run = station(seed, job -> true, soft, urgent);
            assertEquals("delay=1", claim(run, 0, true).action().state());
            run = station(seed, job -> true, soft, urgent);
            work(run, 0, Kind.CHANGE, new Cell(5, 5, 5), Action.Outcome.DONE);
            work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
            work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            work(run, 50, Kind.CHECK, A, Action.Outcome.DONE);
            Task change = claim(run, 50, true);
            assertEquals("delay=1", change.action().state());
            run.report(change, Action.Outcome.UNNECESSARY, 50);
            work(run, 50, Kind.PLACE_TNT, A, Action.Outcome.UNNECESSARY);
            work(run, 50, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
            left(run, 100, A);
            assertEquals("delay=2", claim(run, 150, true).action().state());
        }
    }

    @Test
    public void lateShotIsNotLeftToThePlayers() {
        StationRun run = station(shot("1,0,0"));
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        work(run, 50, Kind.CHECK, A, Action.Outcome.DONE);
        run.ignited(A, 52);
        assertNull("Cannon timeout", claim(run, 151, true));
        next(run, 152, Kind.PLACE_TNT, A);
    }

    @Test
    public void blockedPlacesAreDoneLater() {
        StationRun run = station(shot("1,0,0 2,0,0"));
        Task blocked = next(run, 0, Kind.PLACE_TNT, A);
        run.release(blocked);
        work(run, 0, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        next(run, 0, Kind.PLACE_TNT, A);
    }

    @Test
    public void occupiedPlacesAreLeftOut() {
        Job job = job(set("5,5,5", "delay=2"), placeTnt("1,0,0"), placeTnt("2,0,0 3,0,0"), FIRE).withoutTnt(Set.of(A, C));
        assertEquals(List.of(B), job.cells(Kind.PLACE_TNT));
        assertEquals("No empty steps", 3, job.steps().size());
    }

    @Test
    public void failuresOnlyCountIfNobodyGetsOn() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0"));
        Task blocked = next(run, 0, Kind.PLACE_TNT, A);
        Task second = next(run, 0, Kind.PLACE_TNT, B);
        Task third = next(run, 0, Kind.PLACE_TNT, C);
        for (int i = 0; i < 2; i++) {
            run.report(blocked, Action.Outcome.FAILED, i);
            blocked = next(run, i, Kind.PLACE_TNT, A);
        }
        run.report(second, Action.Outcome.DONE, 2);
        run.report(blocked, Action.Outcome.FAILED, 3);
        assertFalse("The other bot is still loading", run.isFinished());
        blocked = next(run, 3, Kind.PLACE_TNT, A);
        run.report(third, Action.Outcome.DONE, 4);
        for (int i = 0; i < 3; i++) {
            assertFalse(run.isFinished());
            run.report(blocked, Action.Outcome.FAILED, 5);
            if (i < 2) blocked = next(run, 5, Kind.PLACE_TNT, A);
        }
        assertTrue("Nothing works anymore", run.isFinished());
    }

    @Test
    public void tntTakenOutIsLoadedAgain() {
        StationRun run = station(job(placeTnt("1,0,0 2,0,0"), placeTnt("3,0,0"), FIRE));
        for (Cell cell : List.of(A, B, C)) work(run, 0, Kind.PLACE_TNT, cell, Action.Outcome.DONE);
        Task trigger = next(run, 1, Kind.TRIGGER, TRIGGER);
        run.takenOut(A, 2);
        assertFalse("Not fired without it", run.isWanted(trigger));
        work(run, 2, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        work(run, 2, Kind.PLACE_TNT, C, Action.Outcome.UNNECESSARY);
        next(run, 2, Kind.TRIGGER, TRIGGER);
    }

    @Test
    public void knowsWhereNothingMayBeBuilt() {
        Job job = shot("1,0,0 5,0,0").toBuilder().flight(List.of(new Cell(5, 0, 0), new Cell(5, 0, 20))).build();
        Set<Cell> area = job.area();
        assertTrue("Between the TNT", area.contains(new Cell(3, 0, 0)));
        assertTrue("Below it", area.contains(new Cell(3, -2, 0)));
        assertTrue("In front of the cannon", area.contains(new Cell(5, 1, 15)));
        assertFalse(area.contains(new Cell(1, 0, 15)));
        assertFalse(area.contains(new Cell(3, 0, -4)));
    }

    /** Two boxes, the first one has to be loaded before the second one if somebody is alone */
    private static LoadOrder twoBoxes() {
        LoadOrder order = new LoadOrder(cell -> true, null, Set.of());
        order.put(new Cell(1, 0, 0), 4);
        order.put(new Cell(2, 0, 0), 3);
        order.put(new Cell(8, 0, 0), 2);
        order.put(new Cell(9, 0, 0), 1);
        return order;
    }

    @Test
    public void loadsSeparateBoxesAtTheSameTime() {
        StationRun run = station(shot("1,0,0 2,0,0 8,0,0 9,0,0"));
        Task first = run.claim(0, "first", HERE, true, job -> twoBoxes());
        assertEquals(new Cell(1, 0, 0), first.cell());
        Task second = run.claim(0, "second", HERE, true, job -> twoBoxes());
        assertEquals("The other box", new Cell(8, 0, 0), second.cell());
        assertFalse("Does not wait for the first one", run.isAhead(second));

        run.report(first, Action.Outcome.DONE, 1);
        Task next = run.claim(1, "first", HERE, true, job -> twoBoxes());
        assertEquals("Everybody stays at their own box", new Cell(2, 0, 0), next.cell());
        run.report(second, Action.Outcome.DONE, 1);
        assertEquals(new Cell(9, 0, 0), run.claim(1, "second", HERE, true, job -> twoBoxes()).cell());
        assertNull("Only in the way", run.claim(1, "third", HERE, true, job -> twoBoxes()));
    }

    @Test
    public void standsOnTheTntToReachASetting() {
        Cell repeater = new Cell(5, 5, 5);
        Action change = new Action(Kind.CHANGE, repeater, "delay=2");
        List<Action> actions = Stream.concat(Stream.of(change), cells("1,0,0 1,1,0 1,2,0").stream().map(cell -> new Action(Kind.PLACE_TNT, cell))).toList();
        StationRun run = station(job(new Job.Step(0, actions), FIRE));
        LoadOrder order = new LoadOrder(cell -> true, new Stand(new Cell(0, 1, 0), 2), Set.of());
        order.put(A, 3);
        order.put(new Cell(1, 1, 0), 2);
        order.put(new Cell(1, 2, 0), 1);

        Task setting = run.claim(0, "bot", HERE, true, job -> order);
        assertEquals(repeater, setting.cell());
        assertTrue(run.loadFirst(setting));
        for (Cell expected : List.of(A, new Cell(1, 1, 0), repeater, new Cell(1, 2, 0), TRIGGER)) {
            Task task = run.claim(0, "bot", HERE, true, job -> order);
            assertEquals(expected, task.cell());
            if (expected.equals(repeater)) {
                assertFalse("Does not help twice", run.loadFirst(task));
                assertNull("The rest would be in the way", run.claim(0, "other", HERE, true, job -> order));
            }
            run.report(task, Action.Outcome.DONE, 0);
        }
    }

    @Test
    public void takesOutTntInTheWayOfASetting() {
        Cell repeater = new Cell(5, 5, 5);
        Action change = new Action(Kind.CHANGE, repeater, "delay=2");
        List<Cell> tnt = cells("1,0,0 2,0,0 3,0,0 4,0,0");
        List<Action> actions = Stream.concat(Stream.of(change), tnt.stream().map(cell -> new Action(Kind.PLACE_TNT, cell))).toList();
        LoadOrder order = new LoadOrder(cell -> true, new Stand(HERE, 1), Set.of());
        for (int i = 0; i < 4; i++) order.put(tnt.get(i), 4 - i);

        StationRun run = station(job(new Job.Step(0, actions), FIRE));
        tnt.forEach(cell -> run.loadedByPlayer(cell, 0));
        Task setting = run.claim(600, "bot", HERE, true, job -> order);
        assertEquals(repeater, setting.cell());
        assertFalse("Something else is wrong", run.unloadFirst(setting, (cell, removed) -> false, 600));
        assertFalse("The TNT is not in the way", run.unloadFirst(setting, (cell, removed) -> true, 600));
        // The last two block the way
        assertTrue(run.unloadFirst(setting, (cell, removed) -> removed.containsAll(tnt.subList(2, 4)), 600));

        Set<Cell> out = new HashSet<>();
        for (int i = 0; i < 2; i++) {
            Task task = run.claim(600, "bot", HERE, true, job -> order);
            assertEquals(Kind.UNLOAD, task.kind());
            out.add(task.cell());
            run.report(task, Action.Outcome.DONE, 600);
        }
        assertEquals(Set.copyOf(tnt.subList(2, 4)), out);
        Task again = run.claim(600, "bot", HERE, true, job -> order);
        assertEquals(repeater, again.cell());
        Task other = run.claim(600, "other", HERE, true, job -> order);
        assertTrue("Nothing is placed before the setting is done", other == null || run.isAhead(other));
        assertFalse("Only once", run.unloadFirst(again, (cell, removed) -> !removed.isEmpty(), 600));
    }

    @Test
    public void cannonsWithoutTriggerHaveAnExit() {
        Job job = job(placeTnt("1,0,0 2,0,0"), placeTnt("3,0,0"));
        assertEquals("The TNT which fires it", Optional.of(C), job.exit());
        assertEquals(Optional.of(C), station(job).getExit());
        assertEquals(Optional.of(TRIGGER), shot("1,0,0").exit());
    }

    @Test
    public void onlyAsManyBotsAsThereAreSlices() {
        Map<String, Integer> capacities = Map.of(
                "1,0,0", 1,
                "1,0,0 2,0,0 8,0,0 9,0,0", 2,
                box("1,0,0", "2,3,4"), 2,
                box("1,0,0", "3,3,8") + " " + box("6,0,0", "6,3,8"), 4,
                box("1,0,0", "2,0,2"), 1
        );
        capacities.forEach((tnt, capacity) -> {
            Job job = shot(tnt);
            assertEquals(tnt, (int) capacity, station(job).capacity(job));
        });
        Job setup = job(new Job.Step(0, List.of(new Action(Kind.TRIGGER, A))));
        assertEquals("Everybody helps", Job.UNLIMITED, station(setup).capacity(setup));
    }

    private static String box(String corner, String otherCorner) {
        return Cell.box(corner, otherCorner).stream().map(cell -> cell.x() + "," + cell.y() + "," + cell.z()).collect(Collectors.joining(" "));
    }

    @Test
    public void nobodyJoinsAFullCannon() {
        StationRun run = station(shot("1,0,0 2,0,0 8,0,0 9,0,0"));
        assertFalse(run.isFull("first", 0));
        Task first = run.claim(0, "first", HERE, true, job -> twoBoxes());
        assertFalse(run.isFull("second", 0));
        Task second = run.claim(0, "second", HERE, true, job -> twoBoxes());
        assertTrue(run.isFull("third", 0));
        assertFalse("Already there", run.isFull("first", 0));
        assertTrue("Still on the way", run.isFull("third", 1000));

        run.passOn("second", "third");
        assertTrue("Replaced", run.isFull("second", 0));
        run.release(second);
        assertFalse("Dead", run.isFull("second", 0));
        run.report(first, Action.Outcome.DONE, 1);
        run.claim(1, "second", HERE, true, job -> twoBoxes());
        assertTrue(run.isFull("third", 1));
        assertFalse("Gets TNT", run.isFull("third", 100));
    }

    @Test
    public void botsBeginAtOtherCannonsIfOneIsFull() {
        StationRun main = station(shot("1,0,0 2,0,0", 10, Job.NEVER));
        StationRun other = station(shot("3,0,0 4,0,0"));
        Gunners<String> gunners = new Gunners<>(List.of(other, main), new Random(1));
        assertSame(main, gunners.opening("first"));
        assertSame(other, gunners.opening("second"));
        assertSame(main, gunners.opening("third"));
    }

    @Test
    public void splitsABoxForAnotherBot() {
        for (String box : List.of("1,0,0 2,3,4", "1,0,1 5,3,2")) {
            StationRun run = station(shot(box(box.split(" ")[0], box.split(" ")[1])));
            ToIntFunction<Cell> lane = box.startsWith("1,0,0") ? Cell::x : Cell::z;
            Map<String, Set<Integer>> lanes = new HashMap<>();
            for (int i = 0; i < 20; i++) {
                for (String bot : List.of("first", "second")) {
                    Task task = run.claim(i, bot, HERE, true, job -> LoadOrder.ANY);
                    lanes.computeIfAbsent(bot, key -> new HashSet<>()).add(lane.applyAsInt(task.cell()));
                    run.report(task, Action.Outcome.DONE, i);
                }
            }
            assertTrue("Everybody has a lane along the longer side: " + lanes, lanes.values().stream().anyMatch(own -> own.size() == 1));
        }
    }

    @Test
    public void leavesTheTntToThoseItWasInTheWayOf() {
        StationRun run = station(shot("1,0,0 2,0,0 3,0,0"));
        Task blocked = run.claim(0, "first", HERE, true, job -> LoadOrder.ANY);
        run.claim(0, "third", HERE, true, job -> LoadOrder.ANY);
        run.giveWay("second", blocked.cell(), 0);
        run.release(blocked);
        Task next = run.claim(0, "second", blocked.cell(), true, job -> LoadOrder.ANY);
        assertNotNull(next);
        assertNotEquals("Goes on with something else", blocked.cell(), next.cell());
        run.report(next, Action.Outcome.DONE, 0);
        assertNull(run.claim(1, "second", blocked.cell(), true, job -> LoadOrder.ANY));
        run.giveWay("fourth", blocked.cell(), 1);
        run.cannotGiveWay("fourth");
        assertFalse(run.hasGivenWay("fourth", blocked.cell(), 1));
        assertEquals("Only for a moment", blocked.cell(), run.claim(100, "second", blocked.cell(), true, job -> LoadOrder.ANY).cell());
    }

    @Test
    public void nextModeDoesNotTouchWhatIsAlreadyLoaded() {
        StationRun run = stuck(mode(1, false, "1,0,0 2,0,0"), mode(2, false, "1,0,0 2,0,0"));
        work(run, 1, Kind.CHANGE, new Cell(5, 5, 5), Action.Outcome.DONE);
        assertFalse("It is gone", run.skipLoaded(cell -> false, 1));
        assertTrue(run.skipLoaded(cell -> true, 1));
        work(run, 1, Kind.PLACE_TNT, B, Action.Outcome.DONE);
        next(run, 1, Kind.TRIGGER, TRIGGER);
    }

    @Test
    public void takesOutWhatIsInTheWay() {
        // Another bot has left its half while the other one went on
        StationRun run = station(shot("1,0,0 2,0,0"));
        run.loadedByPlayer(A, 0);
        LoadOrder order = new LoadOrder(cell -> true, null, Set.of());
        order.put(B, 2);
        order.put(A, 1);
        for (int i = 0; i < 3; i++) {
            Task task = run.claim(600, "bot", HERE, true, job -> order);
            assertEquals(B, task.cell());
            run.report(task, Action.Outcome.FAILED, 600);
        }
        for (Kind kind : List.of(Kind.UNLOAD, Kind.PLACE_TNT, Kind.PLACE_TNT)) {
            Task task = run.claim(600, "bot", HERE, true, job -> order);
            assertEquals(kind, task.kind());
            run.report(task, Action.Outcome.DONE, 600);
        }
        assertEquals(Set.of(A, B), Set.copyOf(run.getLoaded()));
        assertEquals(Kind.TRIGGER, run.claim(600, "bot", HERE, true, job -> order).kind());
    }

    /** The second box is behind the first one */
    private static LoadOrder oneBehindTheOther() {
        LoadOrder order = new LoadOrder(cell -> true, null, Set.of());
        order.put(new Cell(9, 0, 0), 4);
        order.put(new Cell(8, 0, 0), 3);
        order.put(new Cell(2, 0, 0), 2);
        order.put(new Cell(1, 0, 0), 1);
        for (int x = 1; x <= 2; x++) {
            order.hide(new Cell(x, 0, 0), Set.of(new Cell(8, 0, 0), new Cell(9, 0, 0)));
        }
        return order;
    }

    @Test
    public void nobodyClosesTheWayToAnotherChamber() {
        StationRun run = station(shot("1,0,0 2,0,0 8,0,0 9,0,0"));
        List<Cell> placed = new ArrayList<>();
        for (int i = 0; i < 10 && run.getLoaded().size() < 4; i++) {
            Map<String, Task> tasks = new HashMap<>();
            for (String bot : List.of("first", "second")) {
                Task task = run.claim(i, bot, HERE, true, job -> oneBehindTheOther());
                if (task != null && !run.isAhead(task)) tasks.put(bot, task);
            }
            for (Task task : tasks.values()) {
                placed.add(task.cell());
                run.report(task, Action.Outcome.DONE, i);
            }
        }
        assertEquals(4, placed.size());
        assertEquals(Set.of(new Cell(8, 0, 0), new Cell(9, 0, 0)), Set.copyOf(placed.subList(0, 2)));
    }

    @Test
    public void takesOutAnotherChamberInTheWay() {
        // Left behind by a mode which was given up
        StationRun run = station(shot("1,0,0 2,0,0 8,0,0 9,0,0"));
        run.loadedByPlayer(new Cell(1, 0, 0), 0);
        run.loadedByPlayer(new Cell(2, 0, 0), 0);
        for (int i = 0; i < 3; i++) {
            Task task = run.claim(600, "bot", HERE, true, job -> oneBehindTheOther());
            assertEquals(new Cell(9, 0, 0), task.cell());
            run.report(task, Action.Outcome.FAILED, 600);
        }
        List<Cell> placed = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Task task = run.claim(600, "bot", HERE, true, job -> oneBehindTheOther());
            assertEquals(i < 2 ? Kind.UNLOAD : Kind.PLACE_TNT, task.kind());
            if (i >= 2) placed.add(task.cell());
            run.report(task, Action.Outcome.DONE, 600);
        }
        assertEquals(List.of(new Cell(9, 0, 0), new Cell(8, 0, 0), new Cell(2, 0, 0), new Cell(1, 0, 0)), placed);
        assertEquals(Kind.TRIGGER, run.claim(600, "bot", HERE, true, job -> oneBehindTheOther()).kind());
    }

    @Test
    public void tellsInWhichOrderEverythingIsPlaced() {
        for (int bots = 1; bots <= 2; bots++) {
            StationRun run = station(shot("1,0,0 2,0,0 8,0,0 9,0,0"));
            Task first = run.claim(0, "bot", HERE, true, job -> twoBoxes());
            Task other = bots == 1 ? null : run.claim(0, "other", HERE, true, job -> twoBoxes());
            List<Cell> plan = run.getPlan("bot");
            assertEquals(first.cell(), plan.getFirst());
            assertEquals(bots == 1 ? 4 : 2, plan.size());

            List<Cell> placed = new ArrayList<>();
            for (Task task = first; task != null && task.kind() == Kind.PLACE_TNT && placed.size() < plan.size(); task = run.claim(0, "bot", HERE, true, job -> twoBoxes())) {
                assertEquals("Follows its plan", plan.subList(placed.size(), plan.size()), run.getPlan("bot"));
                placed.add(task.cell());
                run.report(task, Action.Outcome.DONE, 0);
            }
            assertEquals(plan, placed);
            if (other != null) assertEquals(other.cell(), run.getPlan("other").getFirst());
        }
    }

    @Test
    public void numbersOnlyChangeWithThePlan() {
        PlaceNumbers numbers = new PlaceNumbers();
        assertEquals(Map.of(A, 1, B, 2, C, 3), numbers.update(List.of(A, B, C)));
        assertEquals("The rest keeps its numbers", Map.of(B, 2, C, 3), numbers.update(List.of(B, C)));
        assertEquals(Map.of(), numbers.update(List.of()));
        assertEquals("Goes on afterwards", Map.of(C, 3), numbers.update(List.of(C)));
        assertEquals("Another order", Map.of(C, 1, B, 2), numbers.update(List.of(C, B)));
        assertEquals("Something new", Map.of(C, 1, A, 2), numbers.update(List.of(C, A)));
    }

    @Test
    public void staysUntilTheLastTrigger() {
        Cell second = new Cell(8, 8, 8);
        StationRun run = station(job(placeTnt("1,0,0"), FIRE, Job.Step.of(Kind.TRIGGER, List.of(second))));
        assertFalse(run.isTriggeredAgain());
        work(run, 0, Kind.PLACE_TNT, A, Action.Outcome.DONE);
        assertFalse("Nothing ignited yet", run.isTriggeredAgain());
        work(run, 0, Kind.TRIGGER, TRIGGER, Action.Outcome.DONE);
        assertTrue(run.isTriggeredAgain());
        work(run, 0, Kind.TRIGGER, second, Action.Outcome.DONE);
        assertFalse(run.isTriggeredAgain());
    }

    @Test
    public void severalBotsUseTheirOwnOrder() {
        String cells = box("1,0,0", "4,1,4");
        LoadOrder strips = new LoadOrder(cell -> true, null, Set.of()).withShared(new LoadOrder(cell -> true, null, Set.of()));
        cells(cells).forEach(cell -> strips.put(cell, 10 + cell.z()));
        cells(cells).forEach(cell -> strips.getShared().put(cell, 10 - cell.z()));
        StationRun run = station(shot(cells));
        Task first = run.claim(0, "first", HERE, true, job -> strips);
        assertEquals("Alone", 4, first.cell().z());
        assertEquals("Next to each other", 0, run.claim(0, "second", HERE, true, job -> strips).cell().z());
        run.report(first, Action.Outcome.DONE, 0);
        assertEquals(0, run.claim(0, "first", HERE, true, job -> strips).cell().z());
    }

    @Test
    public void completesTheOtherChambersIfASettingIsTooHigh() {
        Cell repeater = new Cell(5, 5, 5);
        Set<Cell> tnt = new LinkedHashSet<>(cells("1,0,0 1,2,0 4,0,0 4,2,0"));
        LoadOrder order = new LoadOrder(cell -> true, new Stand(new Cell(0, 1, 0), 2), Set.of());
        int layer = tnt.size();
        for (Cell cell : tnt) order.put(cell, layer--);
        StationRun run = station(job(new Job.Step(0, Stream.concat(Stream.of(new Action(Kind.CHANGE, repeater, "delay=2")), tnt.stream().map(cell -> new Action(Kind.PLACE_TNT, cell))).toList()), FIRE));
        assertTrue(run.loadFirst(run.claim(0, "bot", HERE, true, job -> order)));
        for (Cell expected : List.of(new Cell(1, 0, 0), new Cell(1, 2, 0), new Cell(4, 0, 0), repeater, new Cell(4, 2, 0), TRIGGER)) {
            Task task = run.claim(0, "bot", HERE, true, job -> order);
            assertNotNull("Waits forever before " + expected, task);
            assertEquals(expected, task.cell());
            assertFalse(run.isAhead(task));
            run.report(task, Action.Outcome.DONE, 0);
        }
    }

    @Test
    public void nobodyClosesTheWayToTheBackStrip() {
        // Entered from the side, so everything at x = 2 has to be placed past x = 1
        String tnt = box("1,0,1", "2,0,6");
        LoadOrder order = new LoadOrder(cell -> true, new Stand(new Cell(0, 0, 0), 0), Set.of());
        cells(tnt).forEach(cell -> order.put(cell, 2 * cell.z() + cell.x()));
        for (int seed = 0; seed < 100; seed++) {
            Random random = new Random(seed);
            StationRun run = station(shot(tnt));
            Map<Integer, Task> tasks = new HashMap<>();
            for (int now = 0; run.getLoaded().size() < 12; now++) {
                assertTrue("Stuck with " + run.getLoaded(), now < 1000);
                int bot = random.nextInt(2);
                Task task = tasks.computeIfAbsent(bot, key -> run.claim(0, key, new Cell(key + 1, 0, 0), true, job -> order));
                if (task == null || run.isAhead(task) || random.nextInt(3) == 0) continue;

                Cell cell = task.cell();
                if (cell.x() == 1) assertTrue(cell + " is in the way", IntStream.rangeClosed(cell.z(), 6).allMatch(z -> run.getLoaded().contains(new Cell(2, 0, z))));
                run.report(task, Action.Outcome.DONE, 0);
                tasks.remove(bot);
            }
        }
    }

    @Test
    public void keepsItsChamberWhileSettingSomething() {
        Cell repeater = new Cell(2, 5, 0);
        LoadOrder order = new LoadOrder(cell -> true, new Stand(new Cell(0, 1, 0), 1), Set.of());
        List<Cell> tnt = cells("1,0,0 1,1,0 1,2,0 9,0,0 9,1,0 9,2,0");
        for (int i = 0; i < tnt.size(); i++) order.put(tnt.get(i), tnt.size() - i);
        StationRun run = station(job(new Job.Step(0, Stream.concat(Stream.of(new Action(Kind.CHANGE, repeater, "delay=2")), tnt.stream().map(cell -> new Action(Kind.PLACE_TNT, cell))).toList()), FIRE));
        assertTrue(run.loadFirst(run.claim(0, "first", HERE, true, job -> order)));
        Task floor = run.claim(0, "first", HERE, true, job -> order);
        assertEquals(new Cell(1, 0, 0), floor.cell());
        run.report(floor, Action.Outcome.DONE, 0);
        Task setting = run.claim(0, "first", HERE, true, job -> order);
        assertEquals(repeater, setting.cell());
        run.report(setting, Action.Outcome.DONE, 0);
        assertEquals("The other chamber", new Cell(9, 0, 0), run.claim(0, "second", HERE, true, job -> order).cell());
    }

    @Test
    public void keepsTheOrderOfSeparateBoxesAfterAFailure() {
        StationRun run = station(shot("1,0,0 2,0,0 8,0,0 9,0,0"));
        Task first = run.claim(0, new Object(), HERE, true, job -> twoBoxes());
        run.report(first, Action.Outcome.FAILED, 1);
        assertEquals(new Cell(1, 0, 0), run.claim(1, new Object(), HERE, true, job -> twoBoxes()).cell());
        assertTrue(run.isAhead(run.claim(1, new Object(), HERE, true, job -> twoBoxes())));
    }

    @Test
    public void helpsIfThereIsEnoughLeftToDo() {
        assertTrue("80 TNT take longer than 15 blocks of walking", Difficulty.PERFECTIONIST.isWorthTheWay(80, 15));
        assertFalse("Done until the helper is there", Difficulty.PERFECTIONIST.isWorthTheWay(20, 15));
        assertFalse(Difficulty.PERFECTIONIST.isWorthTheWay(1, 0));
        assertTrue(Difficulty.NORMAL.isWorthTheWay(10, 15));
        assertFalse("No way", Difficulty.NORMAL.isWorthTheWay(100, Integer.MAX_VALUE));
    }
}
