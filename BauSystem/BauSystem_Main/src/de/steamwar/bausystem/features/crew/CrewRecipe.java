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
import lombok.Getter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Everything bots need to know to operate a schematic, as a directory which the FightSystem reads.
 */
class CrewRecipe {

    private static final int DEFAULT_BOTS = 2;
    /** Works as file name everywhere */
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}]([\\p{L}\\p{N} _+()-]{0,30}[\\p{L}\\p{N}_+()-])?");
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    /** Like people would sort, so 2 is before 10 and capital letters do not matter */
    static final Comparator<String> BY_NAME = Comparator.comparing(CrewRecipe::sortKey).thenComparing(Comparator.naturalOrder());
    private static final String DISABLED = "DISABLED";
    private static final String[] GENERAL = {DISABLED, "REVISION", "BOTS", "CHEST", "POST"};

    private final Path directory;
    /** Used during the setup, also contains general information */
    @Getter
    private final RecipeFile setup;
    /** Used between the setup and the fight */
    @Getter
    private final RecipeFile starters;
    @Getter
    private final List<Cannon> cannons = new ArrayList<>();
    /** Files to delete with the next save */
    private final List<Path> removed = new ArrayList<>();

    private CrewRecipe(Path directory, RecipeFile setup, RecipeFile starters) {
        this.directory = directory;
        this.setup = setup;
        this.starters = starters;
    }

    static CrewRecipe create(Path directory, String schematicName) {
        List<String> general = List.of("# " + schematicName.replaceAll("\\p{Cntrl}", " "), "REVISION 0", "BOTS " + DEFAULT_BOTS);
        return new CrewRecipe(directory, new RecipeFile(directory.resolve("Setup"), general), new RecipeFile(directory.resolve("Starter"), List.of()));
    }

    /**
     * @throws IOException also if something in the files cannot be understood
     */
    static CrewRecipe read(Path directory) throws IOException {
        CrewRecipe recipe = new CrewRecipe(directory, RecipeFile.read(directory.resolve("Setup")), RecipeFile.read(directory.resolve("Starter")));
        try {
            for (Path cannon : list(directory.resolve("cannons"))) {
                List<Mode> modes = new ArrayList<>();
                for (Path mode : list(cannon)) {
                    modes.add(new Mode(RecipeFile.read(mode)));
                }
                if (!modes.isEmpty()) recipe.cannons.add(new Cannon(cannon, modes.getFirst().getTrigger(), modes));
            }

            // Uses everything once, so that mistakes are not found while recording
            CrewMarkers markers = new CrewMarkers();
            recipe.mark(markers);
            recipe.cannons.forEach(cannon -> cannon.mark(markers));
            recipe.modes().forEach(Mode::getLink);
            recipe.getRevision();
            recipe.getMaxBots();
            return recipe;
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            throw new IOException("Mistake in the recipe " + directory, e);
        }
    }

    private static String sortKey(String name) {
        return NUMBER.matcher(name.toLowerCase(Locale.ROOT)).replaceAll(number -> "0".repeat(Math.max(0, 40 - number.group().length())) + number.group());
    }

    private static List<Path> list(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> !file.getFileName().toString().startsWith(".")).sorted().toList();
        }
    }

    /**
     * Only writes files which were changed.
     */
    void save() throws IOException {
        for (Path file : removed) {
            Files.deleteIfExists(file);
            deleteIfEmpty(file.getParent());
        }
        removed.clear();

        setup.save();
        starters.save();
        saveModes();
    }

    /**
     * Also combines their TNT again.
     */
    void saveModes() throws IOException {
        for (Cannon cannon : cannons) {
            for (Mode mode : cannon.getModes()) {
                mode.getFile().combineTnt();
                mode.getFile().save();
            }
        }
    }

    private static void deleteIfEmpty(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return;
        try (Stream<Path> files = Files.list(directory)) {
            if (files.findAny().isPresent()) return;
        }
        Files.delete(directory);
    }

    int getRevision() {
        return number("REVISION", 0);
    }

    void setRevision(int revision) {
        setup.set("REVISION", String.valueOf(revision), GENERAL);
    }

    /**
     * @return whether bots do not use the schematic in fights, recording is still possible
     */
    boolean isDisabled() {
        return setup.commands(DISABLED).findAny().isPresent();
    }

    void setDisabled(boolean isDisabled) {
        if (isDisabled == isDisabled()) return;
        if (isDisabled) {
            setup.addBelow(DISABLED, "REVISION");
        } else {
            setup.remove(DISABLED);
        }
    }

    int getMaxBots() {
        return number("BOTS", 1);
    }

    void setMaxBots(int maxBots) {
        setup.set("BOTS", String.valueOf(maxBots), GENERAL);
    }

    private int number(String command, int missing) {
        String value = setup.get(command);
        return value == null ? missing : Integer.parseInt(value);
    }

    /**
     * @param command CHEST or POST
     * @return whether the position is now part of the recipe
     */
    boolean toggle(String command, Position position) {
        if (setup.remove(command, position)) return false;
        setup.addBelow(command + " " + position, GENERAL);
        return true;
    }

    /**
     * @return the file which uses the block besides the cannons
     */
    Optional<RecipeFile> user(Position position) {
        return Stream.of(starters, setup).filter(file -> file.getUses().contains(position)).findFirst();
    }

    /**
     * @param clicked a trigger or marker
     */
    Optional<Cannon> cannon(Position clicked) {
        return cannons.stream().filter(cannon -> cannon.isClickedAt(clicked)).findFirst();
    }

    /**
     * @param trigger null if the cannon fires on its own
     * @return a new cannon which is not part of the recipe yet
     */
    Cannon newCannon(Position trigger) {
        int number = 1;
        while (hasCannon("Cannon " + number)) {
            number++;
        }
        return new Cannon(directory.resolve("cannons").resolve("Cannon " + number), trigger, List.of());
    }

    private boolean hasCannon(String name) {
        return cannons.stream().anyMatch(cannon -> cannon.getName().equalsIgnoreCase(name));
    }

    /**
     * @return false if the name is taken or does not work as directory
     */
    boolean rename(Cannon cannon, String name) {
        if (!NAME.matcher(name).matches() || (!name.equalsIgnoreCase(cannon.getName()) && hasCannon(name))) return false;

        cannon.getModes().forEach(mode -> removed.add(mode.getFile().getPath()));
        cannon.moveTo(directory.resolve("cannons").resolve(name));
        return true;
    }

    /**
     * @return false if the name is taken by another mode of the cannon or does not work as file
     */
    boolean rename(Cannon cannon, Mode mode, String name) {
        boolean taken = cannon.getModes().stream().anyMatch(other -> other != mode && other.getName().equalsIgnoreCase(name));
        if (!NAME.matcher(name).matches() || taken || !cannon.getModes().contains(mode)) return false;

        removed.add(mode.getFile().getPath());
        mode.getFile().moveTo(cannon.getDirectory().resolve(name));
        return true;
    }

    void remove(Cannon cannon) {
        List.copyOf(cannon.getModes()).forEach(mode -> remove(cannon, mode));
        cannons.remove(cannon);
    }

    void remove(Cannon cannon, Mode mode) {
        // Somebody else may have been faster
        if (!cannon.getModes().remove(mode)) return;
        removed.add(mode.getFile().getPath());
        removeSingleLink(mode.getLink());
    }

    Stream<Mode> modes() {
        return cannons.stream().flatMap(cannon -> cannon.getModes().stream());
    }

    /**
     * @return all modes with the same shot limits, including the mode itself
     */
    List<Mode> getLinked(Mode mode) {
        return mode.getLink() == null ? List.of(mode) : modes().filter(other -> mode.getLink().equals(other.getLink())).toList();
    }

    /**
     * Has both modes share their shot limits together with everything already linked with the first one, or not anymore. The
     * strictest limits are used for all.
     */
    void toggleLink(Mode mode, Mode other) {
        // Somebody else may have removed them
        if (mode == other || !modes().toList().containsAll(List.of(mode, other))) return;

        String previous = other.getLink();
        if (previous != null && previous.equals(mode.getLink())) {
            other.setLink(null);
        } else {
            if (mode.getLink() == null) mode.setLink(unusedLink());
            other.setLink(mode.getLink());
            Mode.SHOT_LIMITS.forEach(command -> setShotLimit(mode, command, getShotLimit(mode, command)));
        }
        removeSingleLink(previous);
    }

    private String unusedLink() {
        return IntStream.iterate(1, number -> number + 1)
                .mapToObj(String::valueOf)
                .filter(link -> modes().noneMatch(mode -> link.equals(mode.getLink())))
                .findFirst()
                .orElseThrow();
    }

    private void removeSingleLink(String link) {
        if (link == null) return;

        List<Mode> linked = modes().filter(mode -> link.equals(mode.getLink())).toList();
        if (linked.size() == 1) linked.getFirst().setLink(null);
    }

    /**
     * @return the strictest limit of the mode and all linked ones like for the bots, 0 if there is none
     */
    int getShotLimit(Mode mode, String command) {
        return getLinked(mode).stream().mapToInt(linked -> linked.getLimit(command)).filter(limit -> limit > 0).min().orElse(0);
    }

    void setShotLimit(Mode mode, String command, int limit) {
        getLinked(mode).forEach(linked -> linked.setLimit(command, limit));
    }

    /**
     * Marks everything besides the cannons.
     */
    void mark(CrewMarkers markers) {
        setup.getUses().forEach(position -> markers.add(Kind.SETUP, position, String.valueOf(setup.getWait(position))));
        starters.getUses().forEach(position -> markers.add(Kind.STARTER, position, String.valueOf(starters.getWait(position))));
        setup.markRepeated(markers);
        starters.markRepeated(markers);
        setup.commands("CHEST").forEach(words -> markers.add(Kind.CHEST, Position.parse(words[1])));
        setup.commands("POST").forEach(words -> markers.add(Kind.POST, Position.parse(words[1])));
    }
}
