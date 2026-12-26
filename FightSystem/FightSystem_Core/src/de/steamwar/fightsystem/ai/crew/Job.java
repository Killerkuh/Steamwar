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
import de.steamwar.fightsystem.states.FightState;
import lombok.Builder;
import lombok.Value;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Steps to do one after another, like for a shot with a certain mode.
 */
@Value
@Builder(toBuilder = true)
@Accessors(fluent = true)
class Job {

    static final int NEVER = -1;
    static final int UNLIMITED = Integer.MAX_VALUE;
    /** How far around the TNT belongs to the chamber */
    private static final int CHAMBER_MARGIN = 2;
    /** What to do first at the beginning of the fight */
    static final Comparator<Job> OPENING = Comparator.comparingInt(Job::start).thenComparing(Job::priority, Comparator.reverseOrder());

    /** Jobs of the same station exclude each other, like the modes of a cannon */
    String station;
    /** Only for the log */
    String name;
    /** When it begins to be available */
    @Builder.Default
    FightState phase = FightState.RUNNING;
    /** The highest one is done first */
    int priority;
    /** The same for looking whether the TNT has left after the shot */
    int checkPriority;
    /** Jobs of any stations with the same one share how often they are done, null if there are no others */
    String link;
    /** How often it is done at most */
    @Builder.Default
    int hardLimit = UNLIMITED;
    /** How often it is done in a row if there is another job to continue with */
    @Builder.Default
    int softLimit = UNLIMITED;
    /** Time until the TNT should have left the cannon */
    int shotTimeout;
    /** Time until the station can be used again, or {@link #NEVER}. Begins together with the other one */
    @Builder.Default
    int cannonTimeout = NEVER;
    /** Whether the cannon may explode if its mode is changed while it is loaded */
    boolean dangerous;
    /** Whether it is also useful if it does not hit the enemy machine */
    boolean mayMiss;
    /** Ticks after the beginning of the phase between which it can be started */
    int start;
    @Builder.Default
    int end = UNLIMITED;
    List<Step> steps;
    /** Once the TNT has left the cannon */
    @Builder.Default
    List<Step> afterShot = List.of();
    /** Where the shot flies, empty if unknown */
    @Builder.Default
    List<Cell> flight = List.of();

    /**
     * Actions which can be done in any order, and by several bots at once.
     *
     * @param delayTicks time to wait after the previous step
     */
    record Step(int delayTicks, List<Action> actions) {

        static Step of(Action.Kind kind, Collection<Cell> cells) {
            return new Step(0, cells.stream().map(cell -> new Action(kind, cell)).toList());
        }

        private Step map(UnaryOperator<Cell> mapper) {
            return new Step(delayTicks, actions.stream().map(action -> action.map(mapper)).toList());
        }
    }

    Job map(UnaryOperator<Cell> mapper) {
        return toBuilder()
                .steps(steps.stream().map(step -> step.map(mapper)).toList())
                .afterShot(afterShot.stream().map(step -> step.map(mapper)).toList())
                .flight(flight.stream().map(mapper).toList())
                .build();
    }

    /**
     * @return where nothing may be built: the chamber with some space around it, next to everything used, and where the shot flies
     */
    Set<Cell> area() {
        Set<Cell> area = new HashSet<>();
        actions().flatMap(Action::cells).forEach(cell -> addAround(area, cell));
        crosses(cell -> {
            addAround(area, cell);
            return false;
        });

        List<Cell> tnt = cells(Action.Kind.PLACE_TNT);
        if (tnt.isEmpty()) return area;

        IntSummaryStatistics x = tnt.stream().mapToInt(Cell::x).summaryStatistics();
        IntSummaryStatistics y = tnt.stream().mapToInt(Cell::y).summaryStatistics();
        IntSummaryStatistics z = tnt.stream().mapToInt(Cell::z).summaryStatistics();
        for (int a = x.getMin() - CHAMBER_MARGIN; a <= x.getMax() + CHAMBER_MARGIN; a++) {
            for (int b = y.getMin() - CHAMBER_MARGIN; b <= y.getMax() + CHAMBER_MARGIN; b++) {
                for (int c = z.getMin() - CHAMBER_MARGIN; c <= z.getMax() + CHAMBER_MARGIN; c++) {
                    area.add(new Cell(a, b, c));
                }
            }
        }
        return area;
    }

    private static void addAround(Set<Cell> area, Cell cell) {
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    area.add(new Cell(cell.x() + x, cell.y() + y, cell.z() + z));
                }
            }
        }
    }

    /**
     * @return what its shots are counted for, the same for all linked jobs
     */
    Object counter() {
        return link == null ? this : link;
    }

    /**
     * @return the same with the strictest limits of all the jobs which are linked with it
     */
    Job withLimitsOf(Collection<Job> jobs) {
        if (link == null) return this;

        List<Job> linked = jobs.stream().filter(job -> link.equals(job.link)).toList();
        return toBuilder()
                .hardLimit(linked.stream().mapToInt(Job::hardLimit).min().orElse(hardLimit))
                .softLimit(linked.stream().mapToInt(Job::softLimit).min().orElse(softLimit))
                .build();
    }

    /**
     * @return the block firing the cannon, empty if it fires as soon as it is loaded
     */
    Optional<Cell> trigger() {
        return actions().filter(action -> action.kind() == Action.Kind.TRIGGER && action.until() == null).map(Action::cell).reduce((first, last) -> last);
    }

    /**
     * @return where the bots have to get back to while loading: the trigger, or the TNT which fires the cannon if there is none
     */
    Optional<Cell> exit() {
        return trigger().or(() -> steps.stream()
                .flatMap(step -> step.actions().stream().filter(action -> action.kind() == Action.Kind.PLACE_TNT).findFirst().stream())
                .map(Action::cell)
                .reduce((first, last) -> last));
    }

    /**
     * @return the same, but the bots look at the block before they change or load anything
     */
    Job inspecting(Cell cell) {
        List<Step> inspected = new ArrayList<>(steps);
        int first = 0;
        while (first < steps.size() && steps.get(first).actions().stream().allMatch(Action::isLook)) {
            first++;
        }
        inspected.add(first, Step.of(Action.Kind.INSPECT, List.of(cell)));
        return toBuilder().steps(inspected).build();
    }

    /**
     * @return the same without placing TNT at the cells
     */
    Job withoutTnt(Set<Cell> cells) {
        List<Step> remaining = steps.stream()
                .map(step -> new Step(step.delayTicks(), step.actions().stream().filter(action -> action.kind() != Action.Kind.PLACE_TNT || !cells.contains(action.cell())).toList()))
                .filter(step -> !step.actions().isEmpty())
                .toList();
        return toBuilder().steps(remaining).build();
    }

    /**
     * @return only the settings which can be made before something is placed or fired, can be without any steps
     */
    Job preparation() {
        List<Step> preparation = new ArrayList<>();
        for (Step step : steps) {
            List<Action> possible = step.actions().stream().filter(action -> action.isSetting() || action.kind() == Action.Kind.REQUIRE).toList();
            if (!possible.isEmpty()) preparation.add(new Step(step.delayTicks(), possible));
            if (!step.actions().stream().allMatch(action -> action.isSetting() || action.isLook())) break;
        }
        if (preparation.stream().flatMap(step -> step.actions().stream()).noneMatch(Action::isSetting)) preparation.clear();
        return toBuilder().name(name + " before the fight").steps(preparation).afterShot(List.of()).build();
    }

    /**
     * @return what has to be done after the shot as own job, can be without any steps
     */
    Job cleanup() {
        return toBuilder().name(name + " after the shot").steps(afterShot).afterShot(List.of()).build();
    }

    Stream<Action> actions() {
        return steps.stream().flatMap(step -> step.actions.stream());
    }

    List<Cell> cells(Action.Kind kind) {
        return actions().filter(action -> action.kind() == kind).map(Action::cell).toList();
    }

    /**
     * @return whether the cannon needs the same settings for both
     */
    boolean hasSameSettings(Job other) {
        return settings().equals(other.settings());
    }

    private Set<Action> settings() {
        return actions().filter(action -> action.kind() == Action.Kind.CHANGE || action.until() != null).collect(Collectors.toSet());
    }

    /**
     * @return whether the shot flies through the area
     */
    boolean crosses(Predicate<Cell> area) {
        for (int i = 1; i < flight.size(); i++) {
            Cell from = flight.get(i - 1);
            Cell to = flight.get(i);
            int parts = Math.max(1, Math.max(Math.abs(to.x() - from.x()), Math.max(Math.abs(to.y() - from.y()), Math.abs(to.z() - from.z()))));
            for (int part = 0; part <= parts; part++) {
                if (area.test(between(from, to, (double) part / parts))) return true;
            }
        }
        return false;
    }

    private static Cell between(Cell from, Cell to, double progress) {
        return new Cell(
                (int) Math.round(from.x() + (to.x() - from.x()) * progress),
                (int) Math.round(from.y() + (to.y() - from.y()) * progress),
                (int) Math.round(from.z() + (to.z() - from.z()) * progress)
        );
    }
}
