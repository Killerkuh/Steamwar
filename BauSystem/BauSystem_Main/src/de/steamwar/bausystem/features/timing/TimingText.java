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

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.features.timing.model.Diagram;
import de.steamwar.bausystem.features.timing.model.DiagramBars;
import de.steamwar.bausystem.features.timing.model.Measurement;
import de.steamwar.bausystem.features.timing.model.Probe;
import de.steamwar.bausystem.features.timing.model.Track;
import lombok.experimental.UtilityClass;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.OptionalInt;
import java.util.stream.Collectors;

@UtilityClass
class TimingText {

    /** Exactly as wide as a number with two digits */
    private static final String NO_NUMBER = "   ";

    String blockName(Material material) {
        return Arrays.stream(material.name().split("_"))
                .map(word -> word.charAt(0) + word.substring(1).toLowerCase())
                .collect(Collectors.joining(" "));
    }

    String label(Player player, Probe probe, TimingRegion timing) {
        String number = "§e" + number(probe);
        Measurement measurement = timing.getMeasurement();
        if (measurement == null) return number;
        return measurement.trackAt(probe)
                .map(track -> number + " " + times(player, track) + difference(player, track, referenceTrack(timing.getReference(), probe)))
                .orElse(number);
    }

    /**
     * @param reference null if nothing should be compared
     */
    String diagram(Player player, Measurement measurement, Measurement reference) {
        Diagram diagram = Diagram.of(measurement, reference);
        StringBuilder text = new StringBuilder();
        text.append(BauSystem.MESSAGE.parse("TIMING_DIAGRAM_TITLE", player, measurement.length()));
        if (reference != null) text.append(BauSystem.MESSAGE.parse("TIMING_DIAGRAM_COMPARED", player, reference.length()));
        if (diagram.isCutOff()) text.append(BauSystem.MESSAGE.parse("TIMING_DIAGRAM_CUT_OFF", player));

        text.append('\n').append(NO_NUMBER).append(' ').append(DiagramBars.drawRuler(diagram))
                .append(BauSystem.MESSAGE.parse("TIMING_DIAGRAM_RULER", player));
        measurement.probes().forEach((probe, track) ->
                appendTrack(text, player, diagram, "§e" + number(probe), "§7" + probe.name(), track, referenceTrack(reference, probe)));
        appendTrack(text, player, diagram, NO_NUMBER, BauSystem.MESSAGE.parse("TIMING_DIAGRAM_PRIMED", player),
                measurement.primed(), reference == null ? null : reference.primed());
        appendTrack(text, player, diagram, NO_NUMBER, BauSystem.MESSAGE.parse("TIMING_DIAGRAM_EXPLODED", player),
                measurement.exploded(), reference == null ? null : reference.exploded());
        return text.append('\n').append(BauSystem.MESSAGE.parse("TIMING_DIAGRAM_LEGEND", player)).toString();
    }

    private void appendTrack(StringBuilder text, Player player, Diagram diagram, String number, String name, Track track, Track reference) {
        text.append('\n').append(number).append(' ').append(DiagramBars.MEASUREMENT.draw(diagram, track))
                .append(' ').append(times(player, track))
                .append(difference(player, track, reference))
                .append(' ').append(name);
        if (reference == null || !track.differsFrom(reference)) return;
        text.append('\n').append(NO_NUMBER).append(' ').append(DiagramBars.REFERENCE.draw(diagram, reference))
                .append(' ').append(times(player, reference))
                .append(' ').append(BauSystem.MESSAGE.parse("TIMING_DIAGRAM_REFERENCE", player));
    }

    private Track referenceTrack(Measurement reference, Probe probe) {
        return reference == null ? null : reference.trackAt(probe).orElse(null);
    }

    private String number(Probe probe) {
        return String.format("%02d", probe.number());
    }

    /**
     * When the track first switched, for TNT and dispensers also until when and how often they fired
     */
    private String times(Player player, Track track) {
        OptionalInt first = track.firstTick();
        if (first.isEmpty()) return BauSystem.MESSAGE.parse("TIMING_NEVER", player);
        String times = "§fT" + first.getAsInt();
        int last = track.lastFiredTick().orElse(first.getAsInt());
        if (last != first.getAsInt()) times += "-" + last;
        if (track.timesFired() > 1) times += " §7x" + track.timesFired();
        return times;
    }

    private String difference(Player player, Track track, Track reference) {
        if (reference == null || !track.differsFrom(reference)) return "";
        OptionalInt first = track.firstTick();
        OptionalInt before = reference.firstTick();
        if (first.isEmpty() || before.isEmpty() || first.getAsInt() == before.getAsInt()) {
            return " " + BauSystem.MESSAGE.parse("TIMING_CHANGED", player);
        }
        int ticks = first.getAsInt() - before.getAsInt();
        return ticks > 0 ? " §c+" + ticks : " §a" + ticks;
    }
}
