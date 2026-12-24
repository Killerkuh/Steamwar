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

package de.steamwar.fightsystem.highlight;

import lombok.Getter;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Remembers the destruction of one fight and picks the most devastating impacts.
 * Does not touch the world, so live fights and replays feed it the same way: {@link #tick()} first, then everything that happens in that tick.
 */
public class HighlightTape {

    static final int MIN_BLOCKS = 20;
    static final int MAX_CANDIDATES = 8;

    private static final int IMPACT_GAP_TICKS = 15;
    private static final int IMPACT_MAX_TICKS = 60;
    private static final double IMPACT_RADIUS = 24;
    private static final double EXPLOSION_RADIUS = 10;
    private static final int DECISIVE_TICKS = 60;
    private static final double DECISIVE_FACTOR = 1.5;

    private final Side.Locator locator;
    private final Map<Integer, Shell> flying = new HashMap<>();
    private final List<Shell> explosions = new ArrayList<>();
    private final List<BlockLoss> removedBlocks = new ArrayList<>();
    private final List<BlockLoss> losses = new ArrayList<>();
    private final List<Casualty> casualties = new ArrayList<>();
    private final Map<Side, OpenImpact> openImpacts = new EnumMap<>(Side.class);
    private final Map<Side, Impact> lastImpacts = new EnumMap<>(Side.class);
    private final Map<Side, Integer> lostBlocks = new EnumMap<>(Side.class);
    private final List<Impact> candidates = new ArrayList<>();
    private int now = 0;
    @Getter
    private Impact decisive = null;
    @Getter
    private boolean finished = false;

    public HighlightTape(Side.Locator locator) {
        this.locator = locator;
    }

    public void tick() {
        if (finished) return;

        processExplosions();
        now++;
        closeImpacts(false);
    }

    public void launch(int entityId) {
        if (finished) return;

        flying.computeIfAbsent(entityId, id -> new Shell());
    }

    /**
     * Ignores entities that were not launched.
     */
    public void move(int entityId, double x, double y, double z) {
        Shell shell = flying.get(entityId);
        if (shell == null) return;

        shell.record(now, x, y, z, locator.at(x, y, z));
    }

    public void explode(int entityId, double x, double y, double z) {
        if (finished) return;

        Shell shell = flying.remove(entityId);
        if (shell == null) shell = new Shell();

        shell.record(now + 1, x, y, z, locator.at(x, y, z));
        explosions.add(shell);
    }

    /**
     * The TNT explodes at its last known position.
     */
    public void explode(int entityId) {
        Shell shell = flying.get(entityId);
        if (shell == null || shell.isEmpty()) return;

        Vector position = shell.getEnd();
        explode(entityId, position.getX(), position.getY(), position.getZ());
    }

    /**
     * Only counts if there is an explosion nearby in the same tick.
     */
    public void removeBlock(int x, int y, int z, int stateId) {
        if (finished) return;

        removedBlocks.add(new BlockLoss(now + 1, x, y, z, stateId));
    }

    public void casualty(String name, Side side) {
        if (finished) return;

        casualties.add(new Casualty(now, name, side));
    }

    /**
     * Ends the recording, everything afterwards is ignored.
     *
     * @param loser the side whose last impact might have decided the fight
     */
    public void finish(Side loser) {
        processExplosions();
        closeImpacts(true);
        flying.clear();
        finished = true;

        Impact last = lastImpacts.get(loser);
        if (last != null && now - last.lastTick() <= DECISIVE_TICKS) {
            decisive = last;
            if (!candidates.contains(last)) candidates.add(last);
        }
    }

    /**
     * @return the best impacts, the most devastating first
     */
    public List<Impact> getBest(int count) {
        return candidates.stream()
                .sorted(Comparator.comparingDouble(this::score).reversed())
                .limit(count)
                .toList();
    }

    /**
     * @return all destroyed blocks in chronological order
     */
    public List<BlockLoss> getLosses() {
        return Collections.unmodifiableList(losses);
    }

    public int getLostBlocks(Side side) {
        return lostBlocks.getOrDefault(side, 0);
    }

    public Side sideAt(Vector position) {
        return locator.at(position.getX(), position.getY(), position.getZ());
    }

    private double score(Impact impact) {
        return impact.score() * (impact == decisive ? DECISIVE_FACTOR : 1);
    }

    private void processExplosions() {
        if (!explosions.isEmpty()) {
            Map<Shell, List<BlockLoss>> lossesByShell = new HashMap<>();
            for (BlockLoss removed : removedBlocks) {
                Side victim = locator.at(removed.x(), removed.y(), removed.z());
                if (victim == Side.NONE) continue;

                Shell cause = findCause(removed);
                if (cause == null) continue;

                losses.add(removed);
                lostBlocks.merge(victim, 1, Integer::sum);
                lossesByShell.computeIfAbsent(cause, shell -> new ArrayList<>()).add(removed);
            }
            for (Shell shell : explosions) {
                addToImpact(shell, lossesByShell.getOrDefault(shell, List.of()));
            }
        }
        explosions.clear();
        removedBlocks.clear();
    }

    private Shell findCause(BlockLoss loss) {
        Shell nearest = null;
        double nearestDistance = EXPLOSION_RADIUS * EXPLOSION_RADIUS;
        for (Shell shell : explosions) {
            double distance = shell.getEnd().distanceSquared(new Vector(loss.x() + 0.5, loss.y() + 0.5, loss.z() + 0.5));
            if (distance <= nearestDistance) {
                nearest = shell;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private void addToImpact(Shell shell, List<BlockLoss> shellLosses) {
        Vector position = shell.getEnd();
        Side victim = shellLosses.isEmpty()
                ? sideAt(position)
                : locator.at(shellLosses.getFirst().x(), shellLosses.getFirst().y(), shellLosses.getFirst().z());
        if (victim == Side.NONE) return;

        OpenImpact open = openImpacts.get(victim);
        if (open != null && !open.accepts(position)) {
            // Harmless explosions elsewhere, like the propellant of the own cannons, do not split an impact
            if (shellLosses.isEmpty()) return;
            close(open);
            open = null;
        }
        if (open == null) {
            if (shellLosses.isEmpty()) return;
            open = new OpenImpact(victim);
            openImpacts.put(victim, open);
        }
        open.add(shell, position, shellLosses.size());
    }

    private void closeImpacts(boolean all) {
        for (Iterator<OpenImpact> iterator = openImpacts.values().iterator(); iterator.hasNext(); ) {
            OpenImpact open = iterator.next();
            if (all || now - open.lastTick > IMPACT_GAP_TICKS) {
                iterator.remove();
                close(open);
            }
        }
    }

    private void close(OpenImpact open) {
        if (open.blocks < MIN_BLOCKS) return;

        Impact impact = open.toImpact();
        lastImpacts.put(impact.victim(), impact);
        candidates.add(impact);
        if (candidates.size() > MAX_CANDIDATES) {
            candidates.remove(Collections.min(candidates, Comparator.comparingDouble(Impact::score)));
        }
    }

    private record Casualty(int tick, String name, Side side) {
    }

    private class OpenImpact {

        private final Side victim;
        private final List<Shell> shells = new ArrayList<>();
        private final Vector weightedPosition = new Vector();
        private final int firstTick = now + 1;
        private int lastTick = now + 1;
        private int blocks = 0;

        private OpenImpact(Side victim) {
            this.victim = victim;
        }

        private boolean accepts(Vector position) {
            return now + 1 - firstTick <= IMPACT_MAX_TICKS && center().distanceSquared(position) <= IMPACT_RADIUS * IMPACT_RADIUS;
        }

        private void add(Shell shell, Vector position, int lost) {
            shells.add(shell);
            weightedPosition.add(position.multiply(lost));
            blocks += lost;
            lastTick = now + 1;
        }

        private Vector center() {
            return weightedPosition.clone().multiply(1.0 / blocks);
        }

        private Impact toImpact() {
            long ownShells = shells.stream().filter(shell -> shell.getOrigin() == victim).count();
            List<String> names = casualties.stream()
                    .filter(casualty -> casualty.side == victim && casualty.tick >= firstTick - 1 && casualty.tick <= lastTick + IMPACT_GAP_TICKS)
                    .map(Casualty::name)
                    .toList();
            return new Impact(victim, ownShells * 2 > shells.size(), center(), List.copyOf(shells), firstTick, lastTick, blocks, names);
        }
    }
}
