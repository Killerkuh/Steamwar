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

package de.steamwar.bausystem.features.timing;

import de.steamwar.bausystem.features.timing.model.Measurement;
import de.steamwar.bausystem.features.timing.model.Probe;
import de.steamwar.bausystem.features.timing.model.Reading;
import de.steamwar.bausystem.features.timing.model.SignalAnalyzer;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TNTPrimed;

import java.util.*;

/**
 * The probes of a region and what they measured. Shared by everyone who builds there.
 */
class TimingRegion {

    static final int MAX_PROBES = 24;

    private final World world;
    private final SignalAnalyzer analyzer = new SignalAnalyzer();

    /** Sorted by number */
    @Getter
    private final List<Probe> probes = new ArrayList<>();

    /** null until something was measured */
    @Getter
    private Measurement measurement;

    /** The measurement others are compared with, null if there is none */
    @Getter
    @Setter
    private Measurement reference;

    private final Set<TNTPrimed> tnt = new HashSet<>();
    private final Map<Probe, Integer> dispensed = new HashMap<>();
    private int tntPrimed = 0;
    private int tntExploded = 0;

    TimingRegion(World world) {
        this.world = world;
    }

    Optional<Probe> probeAt(Block block) {
        return probes.stream().filter(probe -> probe.isAt(block.getX(), block.getY(), block.getZ())).findFirst();
    }

    boolean isFull() {
        return probes.size() >= MAX_PROBES;
    }

    Probe addProbe(Block block) {
        int number = 1;
        while (number <= probes.size() && probes.get(number - 1).number() == number) {
            number++;
        }
        Probe probe = new Probe(number, block.getX(), block.getY(), block.getZ(), TimingText.blockName(block.getType()));
        probes.add(number - 1, probe);
        return probe;
    }

    void removeProbe(Probe probe) {
        probes.remove(probe);
        dispensed.remove(probe);
        analyzer.remove(probe);
        if (measurement != null) measurement = measurement.without(probe);
    }

    void onDispense(Block block) {
        probeAt(block).ifPresent(probe -> dispensed.merge(probe, 1, Integer::sum));
    }

    void onPrimed(TNTPrimed primed) {
        tnt.add(primed);
        tntPrimed++;
    }

    void onExplode(TNTPrimed exploded) {
        if (tnt.remove(exploded)) tntExploded++;
    }

    /**
     * @return whether a measurement ended
     */
    boolean tick() {
        tnt.removeIf(primed -> !primed.isValid());

        Map<Probe, Reading> readings = new HashMap<>();
        for (Probe probe : probes) {
            if (!world.isChunkLoaded(probe.x() >> 4, probe.z() >> 4)) continue;
            readings.put(probe, ProbeReader.read(world.getBlockAt(probe.x(), probe.y(), probe.z())));
        }

        // TNT that flew out of the ticking chunks never explodes, waiting for it would only delay the result
        boolean tntPresent = tnt.stream().anyMatch(Entity::isTicking);
        Optional<Measurement> finished = analyzer.tick(readings, dispensed, tntPrimed, tntExploded, tntPresent);
        dispensed.clear();
        tntPrimed = 0;
        tntExploded = 0;
        finished.ifPresent(result -> measurement = result);
        return finished.isPresent();
    }
}
