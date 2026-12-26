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

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.features.detonator.Detonator;
import de.steamwar.bausystem.region.Point;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.region.flags.Flag;
import de.steamwar.bausystem.utils.PasteBuilder;
import de.steamwar.sql.NodeData;
import de.steamwar.sql.SchematicNode;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.TNTPrimeEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Level;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The recipe of a schematic pasted as testblock, worked on by one or several players with a {@link CrewRecorder} each.
 */
public class CrewSession implements Listener {

    /** Shots do not always take equally long */
    private static final int SHOT_TOLERANCE = 20;

    private static final List<CrewSession> sessions = new ArrayList<>();

    /**
     * @return the session somebody is already working on the schematic in
     */
    static Optional<CrewSession> of(SchematicNode schematic) {
        return sessions.stream().filter(session -> session.schematic.getId() == schematic.getId()).findFirst();
    }

    static boolean isUsedByOthers(Region region, Player player) {
        return sessions.stream().anyMatch(session -> session.region.getID().equals(region.getID()) && session.isSharedWith(player));
    }

    private final World world;
    private final Region region;
    private final SchematicNode schematic;
    private final Path directory;
    @Getter
    private final CrewRecipe recipe;
    /** Whether there was no recipe before */
    @Getter
    private final boolean created;
    @Getter
    private final boolean outdated;
    private final Set<CrewRecorder> recorders = new LinkedHashSet<>();

    private Clipboard clipboard;
    private Point corner;
    private boolean rotated;

    /** Shots which are recorded at the moment, several cannons can be fired at the same time */
    private final Map<Cannon, FlightRecorder> flights = new HashMap<>();

    /**
     * @throws IOException if there is a recipe which cannot be read, it is left untouched
     */
    CrewSession(World world, Region region, SchematicNode schematic) throws IOException {
        this.world = world;
        this.region = region;
        this.schematic = schematic;
        this.directory = BauSystem.getInstance().getDataFolder().toPath().resolve("crews/" + schematic.getId());

        boolean exists = Files.isDirectory(directory);
        this.recipe = exists ? CrewRecipe.read(directory) : CrewRecipe.create(directory, schematic.getName());
        recipe.saveModes();
        this.created = !exists;
        int revision = NodeData.getRevisions(schematic);
        this.outdated = exists && recipe.getRevision() != revision;
        recipe.setRevision(revision);

        paste();
    }

    /**
     * Adds all TNT chests which are not part of the recipe yet, also those removed by hand.
     */
    void addChests() {
        Set<Position> known = recipe.getSetup().commands("CHEST").map(words -> Position.parse(words[1])).collect(Collectors.toSet());
        Set<Position> chests = new TreeSet<>();
        region.getTestblockArea().forEachChunk((x, z) -> world.getChunkAt(x, z).getTileEntities(CrewBlocks::isTntChest, false).stream()
                .map(chest -> position(chest.getLocation()))
                .filter(position -> position != null && !known.contains(position))
                .forEach(chests::add));
        chests.forEach(position -> recipe.toggle("CHEST", position));
        message("CREW_CHESTS_FOUND", chests.size());
        save();
    }

    void join(CrewRecorder recorder) {
        if (recorders.isEmpty()) {
            sessions.add(this);
            Bukkit.getPluginManager().registerEvents(this, BauSystem.getInstance());
        }
        recorders.add(recorder);
    }

    void leave(CrewRecorder recorder) {
        recorders.remove(recorder);
        Cannon left = recorder.getCannon();
        if (left != null && users(left).findAny().isEmpty()) discard(left);
        if (!recorders.isEmpty()) {
            refresh();
            return;
        }
        stopFlights();
        sessions.remove(this);
        HandlerList.unregisterAll(this);
    }

    String getPath() {
        return directory.toString();
    }

    String getPlayers() {
        return recorders.stream().map(CrewRecorder::getPlayer).map(Player::getName).collect(Collectors.joining(", "));
    }

    /**
     * @return everybody who is working on the cannon at the moment
     */
    private Stream<CrewRecorder> users(Cannon cannon) {
        return recorders.stream().filter(recorder -> recorder.getCannon() == cannon);
    }

    /**
     * @return whether somebody besides the player is working on the recipe
     */
    boolean isSharedWith(Player player) {
        return recorders.stream().anyMatch(recorder -> !recorder.getPlayer().equals(player));
    }

    boolean isShared(Cannon cannon) {
        return users(cannon).count() > 1;
    }

    private void paste() {
        PasteBuilder.SchematicProvider provider = new PasteBuilder.SchematicProvider(schematic);
        clipboard = provider.getClipboard();
        PasteBuilder builder = new PasteBuilder(provider).color(region.getRegionData().get(Flag.COLOR).getWithDefault());
        region.getTestblockArea().reset(builder, true);

        // Has to match FlatteningWrapper.paste
        BlockVector3 size = clipboard.getDimensions();
        rotated = builder.isRotate();
        corner = rotated
                ? builder.getPastPoint().add(size.x() - size.x() / 2 - 1, 0, size.z() - size.z() / 2 - 1)
                : builder.getPastPoint().subtract(size.x() / 2, 0, size.z() / 2);
    }

    /**
     * Restores the untouched schematic.
     */
    void reset() {
        recipe.getCannons().forEach(this::discard);
        stopFlights();
        paste();
        refresh();
        message("CREW_RESET");
    }

    /**
     * Has to be called after every change of the recipe.
     */
    void save() {
        refresh();
        try {
            recipe.save();
        } catch (IOException e) {
            BauSystem.getInstance().getLogger().log(Level.WARNING, "Could not save crew recipe", e);
            message("CREW_ERROR");
        }
    }

    /**
     * Shows everybody the current state.
     */
    void refresh() {
        // Somebody only had a look at the trigger
        recipe.getCannons().removeIf(cannon -> cannon.getModes().isEmpty() && !isFlyingFrom(cannon) && users(cannon).findAny().isEmpty());
        recorders.forEach(CrewRecorder::refresh);
    }

    void message(String key, Object... params) {
        recorders.forEach(recorder -> recorder.message(key, params));
    }

    /**
     * @return the position relative to the schematic, also if it is outside
     */
    private Position relative(Location location) {
        int sign = rotated ? -1 : 1;
        return new Position(sign * (location.getBlockX() - corner.getX()), location.getBlockY() - corner.getY(), sign * (location.getBlockZ() - corner.getZ()));
    }

    private boolean isInside(Position position) {
        BlockVector3 size = clipboard.getDimensions();
        return position.x() >= 0 && position.y() >= 0 && position.z() >= 0 && position.x() < size.x() && position.y() < size.y() && position.z() < size.z();
    }

    /**
     * @return the position within the schematic or null if it is outside
     */
    Position position(Location location) {
        if (location.getWorld() != world) return null;

        Position position = relative(location);
        return isInside(position) ? position : null;
    }

    Location location(Position position) {
        int sign = rotated ? -1 : 1;
        return new Location(world, corner.getX() + sign * position.x(), corner.getY() + position.y(), corner.getZ() + sign * position.z());
    }

    Block block(Position position) {
        return location(position).getBlock();
    }

    /**
     * @return state in the untouched schematic
     */
    String original(Position position, String current) {
        String property = current.split("=")[0];
        // The page is not part of the block state, books are opened on the first one
        if (property.equals(CrewBlocks.PAGE)) return CrewBlocks.PAGE + "=0";

        return clipboard.getBlock(clipboard.getMinimumPoint().add(position.x(), position.y(), position.z())).getStates().entrySet().stream()
                .filter(entry -> entry.getKey().getName().equals(property))
                .map(entry -> property + "=" + entry.getValue())
                .findFirst()
                .orElse(current);
    }

    /**
     * @return current states of the settings of the cannon, including those changed for the current shot
     */
    Map<Position, String> states(Cannon cannon) {
        Set<Position> known = new LinkedHashSet<>(cannon.getSettings());
        Map<Position, Cannon.Repeated> repeated = repeated(cannon);
        Shot shot = cannon.getShot();
        if (shot != null) known.removeAll(shot.getRemoved());
        Set<Position> positions = new LinkedHashSet<>(known);
        if (shot != null) {
            positions.addAll(shot.getBefore().keySet());
            positions.addAll(shot.getRepeated().keySet());
        }

        Map<Position, String> states = new LinkedHashMap<>();
        for (Position position : positions) {
            Cannon.Repeated clicked = repeated.get(position);
            String state = clicked == null ? CrewBlocks.state(block(position)) : clicked.until(CrewBlocks.requirement(block(clicked.target())));
            if (state == null) continue;
            // Changed back
            if (clicked == null && !known.contains(position) && state.equals(original(position, state))) continue;
            states.put(position, state);
        }
        return states;
    }

    /**
     * @return everything clicked until another block has a state, including what was changed for the current shot
     */
    Map<Position, Cannon.Repeated> repeated(Cannon cannon) {
        Map<Position, Cannon.Repeated> repeated = cannon.getRepeated((target, state) -> CrewBlocks.requirement(block(target)).equals(state));
        Shot shot = cannon.getShot();
        if (shot == null) return repeated;

        if (shot.getEdited() != null) {
            Map<Position, String> states = shot.getEdited().getStates();
            shot.getEdited().getRepeated().forEach((position, clicked) -> {
                // The new mode may have another lamp, which is the one lit now
                boolean isLeft = shot.isCopy() && !clicked.until(CrewBlocks.requirement(block(clicked.target()))).equals(states.get(position));
                if (!isLeft) repeated.put(position, clicked);
            });
        }
        repeated.keySet().removeAll(shot.getRemoved());
        repeated.putAll(shot.getRepeated());
        return repeated;
    }

    boolean isShotOpen() {
        return recipe.getCannons().stream().anyMatch(cannon -> cannon.getShot() != null);
    }

    /**
     * Has to be called before something is done with a cannon which was just fired.
     *
     * @return whether its shot is over
     */
    boolean endFlight(Cannon cannon) {
        FlightRecorder flight = flights.get(cannon);
        return flight == null || flight.end();
    }

    boolean isFlyingFrom(Cannon cannon) {
        return flights.containsKey(cannon);
    }

    /**
     * @param edited the mode to change or null for a new one
     * @param copy whether the mode stays and only is the base of a new one
     */
    void begin(Cannon cannon, Mode edited, boolean copy) {
        // Somebody else may have been faster
        if (cannon.getShot() != null || (edited != null && !cannon.getModes().contains(edited))) return;
        if (!endFlight(cannon)) {
            users(cannon).forEach(recorder -> recorder.message("CREW_WAIT_FLIGHT"));
            return;
        }
        if (edited != null && edited.getGroups().isEmpty()) {
            users(cannon).forEach(recorder -> recorder.message("CREW_NOT_EDITABLE"));
            return;
        }

        cannon.setShot(edited == null ? new Shot() : new Shot(edited, copy));
        String message = cannon.getTrigger() == null ? "CREW_SHOT_AUTO" : "CREW_SHOT";
        if (edited != null) message = copy ? "CREW_COPY" : "CREW_EDIT";
        for (CrewRecorder recorder : users(cannon).toList()) {
            recorder.message(message, edited == null ? "" : edited.getName());
        }
        if (edited != null) restore(cannon, edited);
        if ((edited == null || copy) && !repeated(cannon).isEmpty()) {
            users(cannon).forEach(recorder -> recorder.message("CREW_SHOT_UNTIL"));
        }
        refresh();
    }

    /**
     * Brings the machine into the state the mode was recorded with.
     */
    private void restore(Cannon cannon, Mode mode) {
        Shot shot = cannon.getShot();
        mode.getStates().forEach((position, state) -> {
            if (!state.startsWith(Mode.UNTIL)) {
                shot.touch(position, CrewBlocks.state(block(position)));
                CrewBlocks.set(block(position), state);
                return;
            }

            // Only the machine itself can change that, and a new mode does not have to be like that
            if (shot.isCopy()) return;
            String[] until = state.split(" ");
            if (CrewBlocks.requirement(block(Position.parse(until[1]))).equals(until[2])) return;
            users(cannon).forEach(recorder -> recorder.message("CREW_EDIT_UNTIL", position, until[1] + " " + until[2]));
        });
        for (Shot.Group group : shot.getGroups()) {
            for (Position position : List.copyOf(group.tnt())) {
                Block block = block(position);
                if (CrewBlocks.isOccupied(block)) {
                    // Bots could not place it either
                    shot.remove(position);
                    users(cannon).forEach(recorder -> recorder.message("CREW_EDIT_OCCUPIED", position, block.getType().name()));
                    continue;
                }
                shot.getReplaced().put(position, block.getState());
                block.setType(Material.TNT, false);
            }
        }
    }

    /**
     * Saves the current shot and fires it, if it is not known yet where it hits.
     */
    void saveShot(Cannon cannon) {
        saveShot(cannon, false);
    }

    /**
     * @param ignited whether the cannon is already firing on its own
     */
    private void saveShot(Cannon cannon, boolean ignited) {
        Shot shot = cannon.getShot();
        if (shot == null) return;

        // Can also be removed by the machine or WorldEdit
        List<Position> missing = shot.getPositions().stream().filter(position -> block(position).getType() != Material.TNT).toList();
        missing.forEach(shot::remove);
        if (!missing.isEmpty()) users(cannon).forEach(recorder -> recorder.message("CREW_TNT_GONE", missing.size(), missing.getFirst()));
        if (shot.isEmpty()) {
            users(cannon).forEach(recorder -> recorder.message("CREW_EMPTY"));
            return;
        }

        Block trigger = trigger(cannon, shot);
        // Has to be switched back before every shot
        if (trigger != null && trigger.getType() == Material.LEVER) cannon.addSetting(position(trigger.getLocation()), original(position(trigger.getLocation()), CrewBlocks.state(trigger)));
        Map<Position, String> states = states(cannon);
        boolean measured = !shot.isCopy() && cannon.getModes().contains(shot.getEdited()) && shot.getEdited().isMeasured(states, shot);
        if (trigger == null && !measured) {
            // Edited ones were kept from igniting
            shot.ensureLast(ignited ? Stream.ofNullable(shot.getNewest()).toList() : shot.getPositions().stream().filter(position -> block(position).isBlockIndirectlyPowered()).toList());
        }
        Mode mode = cannon.save(states, shot, this::original);
        cannon.setShot(null);
        if (measured) {
            restoreTnt(shot);
        } else {
            fire(cannon, mode, shot, trigger, ignited);
        }
        save();
        users(cannon).forEach(recorder -> {
            recorder.message(measured ? "CREW_EDIT_SAVED" : "CREW_SHOT_SAVED", mode.getName());
            recorder.checkWaits(mode.getFile());
        });
    }

    /**
     * @return the block to click for the shot, null if the cannon fires on its own
     */
    private Block trigger(Cannon cannon, Shot shot) {
        Position trigger = shot.getEdited() == null ? cannon.getTrigger() : shot.getEdited().getTrigger();
        return trigger == null ? null : block(trigger);
    }

    private void fire(Cannon cannon, Mode mode, Shot shot, Block trigger, boolean ignited) {
        // Without a trigger the shot begins with the last block
        int begin = ignited ? shot.getPlacedAt() - Bukkit.getCurrentTick() : trigger == null ? shot.getLast().values().stream().mapToInt(delay -> delay + 1).sum() : 0;
        flights.put(cannon, new FlightRecorder(shot, this::relative, this::isInside, position -> isOwn(shot, position),
                (paths, leftAt) -> onShot(cannon, mode, trigger, paths, leftAt - begin)));
        if (ignited) return;
        if (trigger == null) {
            placeLastAgain(cannon, shot);
        } else {
            Detonator.activate(trigger);
        }
    }

    private boolean isOwn(Shot shot, Position ignited) {
        return Shot.owner(flights.values().stream().map(FlightRecorder::getShot).toList(), ignited) == shot;
    }

    /**
     * The TNT was kept from igniting while recording, so the cannon has to notice its last blocks once more.
     */
    private void placeLastAgain(Cannon cannon, Shot saved) {
        FlightRecorder current = flights.get(cannon);
        saved.getLast().keySet().forEach(position -> block(position).setType(Material.AIR, false));
        int ticks = 1;
        for (Map.Entry<Position, Integer> last : saved.getLast().entrySet()) {
            ticks += last.getValue() + 1;
            BauSystem.runTaskLater(BauSystem.getInstance(), () -> {
                if (flights.get(cannon) == current) block(last.getKey()).setType(Material.TNT);
            }, ticks);
        }
    }

    private void onShot(Cannon fired, Mode mode, Block trigger, List<List<Position>> paths, int ticks) {
        stopFlight(fired);
        resetLever(trigger);
        List<Position> path = Shot.flight(paths, this::isInside);
        int shotTimeout = Math.max(0, ticks) + SHOT_TOLERANCE;
        if (!paths.isEmpty()) mode.setShotTimeout(shotTimeout);
        // Everybody may be waiting for it
        if (paths.isEmpty()) {
            message(trigger == null ? "CREW_NOT_FIRED_AUTO" : "CREW_NOT_FIRED", fired.getName());
        } else if (path.isEmpty()) {
            message("CREW_NO_HIT", fired.getName());
        } else {
            mode.setFlight(path);
            message("CREW_HIT", path.getLast(), shotTimeout, fired.getName());
        }
        save();
    }

    private void resetLever(Block trigger) {
        if (trigger == null || trigger.getType() != Material.LEVER) return;

        String state = CrewBlocks.state(trigger);
        if (!state.equals(original(position(trigger.getLocation()), state))) Detonator.activate(trigger);
    }

    void cancelShot(Cannon cannon) {
        discard(cannon);
        users(cannon).forEach(recorder -> recorder.message("CREW_SHOT_CANCELLED"));
        refresh();
    }

    private void discard(Cannon cannon) {
        Shot shot = cannon.getShot();
        if (shot == null) return;

        // Otherwise the settings could ignite it
        restoreTnt(shot);
        shot.getBefore().forEach((position, state) -> CrewBlocks.set(block(position), state));
        cannon.setShot(null);
    }

    private void stopFlight(Cannon cannon) {
        FlightRecorder flight = flights.remove(cannon);
        flight.stop();
        restoreTnt(flight.getShot());
    }

    private void stopFlights() {
        List.copyOf(flights.keySet()).forEach(this::stopFlight);
    }

    private static void restoreTnt(Shot shot) {
        shot.getReplaced().values().stream().filter(state -> state.getBlock().getType() == Material.TNT).forEach(state -> state.update(true, false));
        shot.getReplaced().clear();
    }

    /**
     * @return the shots containing the TNT which are not fired yet
     */
    private List<Shot> shots(Block block) {
        Position position = position(block.getLocation());
        return recipe.getCannons().stream()
                .map(Cannon::getShot)
                .filter(shot -> shot != null && shot.getReplaced().containsKey(position))
                .toList();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        List<Shot> affected = shots(event.getBlock());
        if (affected.isEmpty()) return;

        affected.forEach(shot -> shot.remove(position(event.getBlock().getLocation())));
        refresh();
    }

    /**
     * Cannons firing on their own are loaded once their TNT ignites. All others have to wait until the shot is saved, and edited
     * modes as well, because their TNT is already there.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrime(TNTPrimeEvent event) {
        List<Shot> affected = shots(event.getBlock());
        if (affected.isEmpty()) return;

        List<Cannon> loaded = recipe.getCannons().stream().filter(cannon -> cannon.getShot() != null && affected.contains(cannon.getShot())).toList();
        if (loaded.stream().allMatch(cannon -> cannon.getTrigger() == null && cannon.getShot().getEdited() == null)) {
            loaded.forEach(cannon -> saveShot(cannon, true));
        } else {
            event.setCancelled(true);
        }
    }
}
