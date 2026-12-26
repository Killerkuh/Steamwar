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

import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.ai.nav.Cell;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Powerable;
import org.bukkit.block.data.type.Piston;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Blocks shot out of the cannons. Bots only get to know those they see, and only put back what is quickly done.
 */
@RequiredArgsConstructor
class Repairs implements Task.Source {

    /** Around the blocks a cannon is used with */
    private static final int RADIUS = 3;
    /** With more holes in sight the cannon is left as it is */
    private static final int MAX_HOLES = 10;
    private static final List<BlockFace> AFFECTED = List.of(BlockFace.SELF, BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    private final List<StationRun> stations;

    /** The cannons before the fight. Blocks which have moved since then are not put back, they would be in the way */
    private final Map<Cell, Material> intact = new HashMap<>();
    /** Nobody may know about them yet */
    private final Map<Cell, Hole> holes = new HashMap<>();
    private final Set<Cell> claimed = new HashSet<>();
    /** Everything which was destroyed so far and whether TNT can be placed against it, also if it cannot be repaired. Nobody may know about it yet */
    private final Map<Cell, Boolean> destroyed = new HashMap<>();

    private record Hole(String block, List<StationRun> stations) {
    }

    /**
     * Has to be called while everything is still undamaged.
     */
    void remember(Predicate<Cell> onMachine) {
        Set<Cell> filled = stations.stream()
                .flatMap(StationRun::actions)
                .filter(action -> action.kind().name().startsWith("PLACE"))
                .map(Action::cell)
                .collect(Collectors.toSet());
        stations.stream().flatMap(StationRun::actions).flatMap(Action::cells).distinct().flatMap(cell -> around(cell).stream()).distinct()
                .filter(cell -> onMachine.test(cell) && !filled.contains(cell))
                .forEach(cell -> {
                    Block block = BlockHands.block(cell);
                    if (!block.isReplaceable() && block.getType() != Material.TNT) intact.put(cell, block.getType());
                });
    }

    private static List<Cell> around(Cell cell) {
        List<Cell> cells = new ArrayList<>();
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int y = -RADIUS; y <= RADIUS; y++) {
                for (int z = -RADIUS; z <= RADIUS; z++) {
                    cells.add(new Cell(cell.x() + x, cell.y() + y, cell.z() + z));
                }
            }
        }
        return cells;
    }

    /**
     * Has to be called before the blocks are gone.
     */
    void exploded(Collection<Block> blocks) {
        Map<Cell, String> before = new HashMap<>();
        for (Block exploded : blocks) {
            // Redstone also breaks without the block below it
            for (BlockFace side : AFFECTED) {
                Block block = exploded.getRelative(side);
                Cell cell = Cell.of(block.getLocation());
                if (block.getType() == intact.get(cell)) before.computeIfAbsent(cell, c -> placeable(block.getBlockData()));
            }
        }
        if (before.isEmpty()) return;

        Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> before.forEach((cell, block) -> {
            if (BlockHands.block(cell).isReplaceable()) add(cell, block, intact.get(cell).isSolid());
        }), 1);
    }

    /**
     * @return the block like a player would place it
     */
    private static String placeable(BlockData data) {
        if (data instanceof Powerable powerable) powerable.setPowered(false);
        if (data instanceof Piston piston) piston.setExtended(false);
        return data.getAsString();
    }

    /**
     * @param solid whether TNT can be placed against it, unlike redstone
     */
    void add(Cell cell, String block, boolean solid) {
        destroyed.put(cell, solid);
        holes.put(cell, new Hole(block, stations.stream().filter(station -> station.getUsed().stream().anyMatch(used -> isNear(used, cell))).toList()));
    }

    private static boolean isNear(Cell a, Cell b) {
        return Math.abs(a.x() - b.x()) <= RADIUS && Math.abs(a.y() - b.y()) <= RADIUS && Math.abs(a.z() - b.z()) <= RADIUS;
    }

    /**
     * @param near position of the asking bot
     * @param possible whether the asking bot sees the hole and can close it
     * @return a task now reserved for the asking bot or null if there is nothing it could repair
     */
    Task claim(StationRun station, Cell near, Predicate<Action> possible, long now) {
        if (holes.isEmpty() || !station.isRepairable(now)) return null;

        return possible(station, possible).stream()
                .filter(action -> !claimed.contains(action.cell()))
                .min(Comparator.comparingDouble(action -> action.cell().distanceSquared(near)))
                .map(action -> {
                    claimed.add(action.cell());
                    return new Task(this, action, 0);
                })
                .orElse(null);
    }

    /**
     * @return what the bot could repair at the station, nothing if it is too much
     */
    private List<Action> possible(StationRun station, Predicate<Action> possible) {
        List<Action> visible = holes.entrySet().stream()
                .filter(entry -> entry.getValue().stations().contains(station))
                .map(entry -> new Action(Action.Kind.REPAIR, entry.getKey(), entry.getValue().block()))
                .filter(possible)
                // Looking at all of them takes time
                .limit(MAX_HOLES + 1L)
                .toList();
        return visible.size() > MAX_HOLES ? List.of() : visible;
    }

    /**
     * Gives up what cannot work anymore because a trigger or a block around the TNT is gone. Can be called at any time.
     *
     * @param sees whether the asking bot sees that there is no block anymore
     * @param possible whether the asking bot sees the hole and can close it, that is done first
     */
    void inspect(StationRun station, Predicate<Cell> sees, Predicate<Action> possible, long now) {
        if (destroyed.isEmpty() || !station.isRepairable(now)) return;

        List<Cell> missing = destroyed.keySet().stream()
                // Somebody may just be repairing it
                .filter(cell -> !claimed.contains(cell) && (isWall(station, cell) || station.isTrigger(cell)) && sees.test(cell))
                .toList();
        if (missing.isEmpty()) return;

        List<Cell> repairable = possible(station, possible).stream().map(Action::cell).toList();
        for (Cell cell : missing) {
            if (repairable.contains(cell)) continue;
            if (isWall(station, cell)) {
                station.destroyed(cell);
            } else {
                station.triggerDestroyed(cell);
            }
        }
    }

    private boolean isWall(StationRun station, Cell cell) {
        return destroyed.get(cell) && station.getWalls().contains(cell);
    }

    /**
     * What does not work at once is not easy to repair.
     */
    @Override
    public void report(Task task, Action.Outcome outcome, long now) {
        claimed.remove(task.cell());
        Hole hole = holes.remove(task.cell());
        if (hole != null && outcome != Action.Outcome.FAILED) hole.stations().forEach(StationRun::repaired);
    }

    @Override
    public void release(Task task) {
        claimed.remove(task.cell());
    }
}
