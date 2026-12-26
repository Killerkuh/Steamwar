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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Describes how a schematic works. It is a directory created by the recorder of the BauSystem:
 * <pre>
 * Setup                   general information and what to use during the setup
 * Starter                 what to use in the countdown before the fight, like the block starting the MG
 * cannons/Cannon 1/Mode 1 how to shoot with a cannon, one file for every mode
 * </pre>
 * What to do with that, when and by which bot is decided by the {@link Crew}. All positions are {@code x,y,z} relative to
 * the minimum corner of the schematic.
 *
 * @param disabled whether it should not be used at the moment
 * @param maxBots how many bots can work on the machine without obstructing each other
 */
public record CrewRecipe(boolean disabled, int revision, int maxBots, List<Cell> chests, List<Cell> posts, List<Job> jobs) {

    /**
     * @throws IllegalArgumentException if something is wrong with the recipe
     */
    static CrewRecipe read(Path directory) throws IOException {
        List<Job> jobs = new ArrayList<>();
        RecipeFile setup = RecipeFile.read(directory.resolve("Setup"), RecipeFile.SETUP);
        addOnce(jobs, "Setup", FightState.POST_SCHEM_SETUP, setup);

        Path starter = directory.resolve("Starter");
        if (Files.exists(starter)) addOnce(jobs, "Starter", FightState.PRE_RUNNING, RecipeFile.read(starter, RecipeFile.STARTER));

        int others = jobs.size();
        for (Path cannon : list(directory.resolve("cannons"))) {
            for (Path mode : list(cannon)) {
                jobs.add(shot(cannon.getFileName().toString(), mode));
            }
        }
        if (jobs.size() == others) throw new IllegalArgumentException(directory + " has no cannons");
        return new CrewRecipe(setup.uses("DISABLED"), setup.getRevision(), setup.getMaxBots(), setup.getChests(), setup.getPosts(), jobs.stream().map(job -> job.withLimitsOf(jobs)).toList());
    }

    private static void addOnce(List<Job> jobs, String name, FightState phase, RecipeFile file) {
        Job job = file.job(name, name);
        // Nothing else is as urgent
        if (job != null) jobs.add(job.toBuilder().phase(phase).priority(Integer.MAX_VALUE).build());
    }

    private static Job shot(String cannon, Path mode) throws IOException {
        RecipeFile file = RecipeFile.read(mode, RecipeFile.MODE);
        for (String required : List.of("PLACE TNT", "TIMEOUT SHOT", "TIMEOUT CANNON")) {
            if (!file.uses(required)) throw new IllegalArgumentException(mode + " has no " + required);
        }
        return file.job(cannon, mode.getFileName().toString());
    }

    private static List<Path> list(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> !file.getFileName().toString().startsWith(".")).sorted().toList();
        }
    }
}
