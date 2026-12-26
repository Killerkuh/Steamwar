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

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.RDisplay;
import de.steamwar.entity.REntityServer;
import de.steamwar.entity.RTextDisplay;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.ai.nav.Navigator;
import de.steamwar.fightsystem.ai.nav.Stand;
import lombok.RequiredArgsConstructor;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/**
 * Shows a single player what the bots do: a label above every bot, and for some of them also the way, the target and the TNT
 * they are going to place. Everything of a bot has the same color, so that several of them can be told apart.
 */
class CrewView {

    private static final double LABEL_HEIGHT = 2.5;
    private static final float LABEL_SIZE = 0.6F;
    /** Ticks, makes the labels follow smoothly */
    private static final int LABEL_DELAY = 3;
    private static final float LINE_WIDTH = 0.08F;
    private static final float AIM_WIDTH = 0.03F;
    private static final float TARGET_SIZE = 1.02F;
    private static final float DOOR_SIZE = 0.4F;
    private static final float PLAN_SIZE = 0.5F;
    private static final float NUMBER_SIZE = 0.9F;
    /** In multiples of 64 blocks, the numbers are only readable from nearby */
    private static final float NUMBER_RANGE = 0.375F;
    /** Only longer ways are worth mentioning */
    private static final int MIN_WAY = 4;
    /** Fast bots take single steps all the time while they load */
    private static final int MIN_LINE = 2;
    /** Bots often have nothing to do for a moment, nothing disappears and no reason is shown before that */
    private static final int LINGER_TICKS = 12;
    /** How long failures can be seen */
    private static final int FAILURE_TICKS = 100;

    /** Red is only used for failures */
    @RequiredArgsConstructor
    private enum Tint {
        LIME(ChatColor.GREEN),
        LIGHT_BLUE(ChatColor.AQUA),
        ORANGE(ChatColor.GOLD),
        MAGENTA(ChatColor.LIGHT_PURPLE),
        YELLOW(ChatColor.YELLOW),
        CYAN(ChatColor.DARK_AQUA),
        WHITE(ChatColor.WHITE),
        PURPLE(ChatColor.DARK_PURPLE),
        BLUE(ChatColor.BLUE),
        GREEN(ChatColor.DARK_GREEN);

        private final ChatColor text;

        private Color glow() {
            return DyeColor.valueOf(name()).getColor();
        }

        private Material glass() {
            return Material.valueOf(name() + "_STAINED_GLASS");
        }

        private Material solid() {
            return Material.valueOf(name() + "_CONCRETE");
        }
    }

    private final Player player;
    private final REntityServer server = new REntityServer();
    private final Map<CrewAI, RTextDisplay> labels = new HashMap<>();
    /** What the bots did last except for waiting */
    private final Map<CrewAI, Activity> activities = new HashMap<>();
    /** Changed in place, creating everything again would flicker */
    private final Map<Slot, Shown> shown = new HashMap<>();
    private final Map<CrewAI, PlaceNumbers> numbers = new HashMap<>();
    /** The ways shown last */
    private final Map<CrewAI, Way> ways = new HashMap<>();
    /** Who places what, stays the same if several bots follow the same order */
    private Map<Cell, CrewAI> owners = new HashMap<>();
    private final Set<CrewAI> selected = new HashSet<>();
    private boolean all = false;

    CrewView(Player player) {
        this.player = player;
        server.addPlayer(player);
    }

    void showAll() {
        all = true;
        selected.clear();
    }

    /**
     * @return whether the details of the bot are shown from now on
     */
    boolean toggle(CrewAI bot) {
        // From all of them to a single one
        all = false;
        if (selected.remove(bot)) return false;
        return selected.add(bot);
    }

    void close() {
        server.close();
    }

    void update(long now) {
        Map<Slot, Shape> wanted = new LinkedHashMap<>();
        Set<CrewAI> present = new HashSet<>();
        Map<Cell, CrewAI> planned = new HashMap<>();
        for (Crew crew : CrewAI.crews()) {
            List<CrewAI> bots = crew.getBots();
            for (int i = 0; i < bots.size(); i++) {
                CrewAI bot = bots.get(i);
                Tint tint = Tint.values()[i % Tint.values().length];
                present.add(bot);
                label(bot, tint, now);
                if (all || selected.contains(bot)) addDetails(wanted, planned, bot, crew, tint, now);
            }
        }
        selected.retainAll(present);
        numbers.keySet().retainAll(present);
        activities.keySet().retainAll(present);
        ways.keySet().retainAll(present);
        owners = planned;
        labels.entrySet().removeIf(entry -> {
            if (present.contains(entry.getKey())) return false;
            entry.getValue().die();
            return true;
        });
        draw(wanted, now);
    }

    private void draw(Map<Slot, Shape> wanted, long now) {
        wanted.forEach((slot, shape) -> {
            Shown current = shown.get(slot);
            RDisplay display = current == null ? shape.spawn(server) : current.display();
            if (current == null || !current.shape().equals(shape)) shape.draw(display);
            shown.put(slot, new Shown(display, shape, now));
        });
        shown.entrySet().removeIf(entry -> {
            Slot slot = entry.getKey();
            if (wanted.containsKey(slot)) return false;

            boolean hidden = slot.owner() instanceof CrewAI bot && !all && !selected.contains(bot);
            if (!hidden && !isPlaced(slot) && !isWalked(slot, wanted.keySet()) && now - entry.getValue().wanted() < LINGER_TICKS) return false;
            entry.getValue().display().die();
            return true;
        });
    }

    /**
     * @return whether it is about TNT which is there by now
     */
    private static boolean isPlaced(Slot slot) {
        return slot.owner() instanceof Cell cell && !BlockHands.block(cell).isReplaceable();
    }

    /**
     * @return whether it is about a part of a way which the bot has already left behind
     */
    private boolean isWalked(Slot slot, Set<Slot> wanted) {
        if (slot.part() != Part.WAY && slot.part() != Part.END) return false;

        CrewAI bot = (CrewAI) slot.owner();
        Way way = ways.get(bot);
        return wanted.contains(new Slot(bot, Part.END, 0)) || way == null || !way.from().equals(bot.getStand());
    }

    private void label(CrewAI bot, Tint tint, long now) {
        Location location = bot.getEntity().getLocation().add(0, LABEL_HEIGHT, 0);
        location.setYaw(0);
        location.setPitch(0);
        RTextDisplay label = labels.computeIfAbsent(bot, key -> {
            RTextDisplay created = new RTextDisplay(server, location);
            created.setBillboard(Display.Billboard.CENTER);
            created.setSeeThrough(true);
            created.setInterpolationDuration(LABEL_DELAY);
            prepare(created, new Vector3f(), new Quaternionf(), new Vector3f(LABEL_SIZE));
            return created;
        });
        if (label.getX() != location.getX() || label.getY() != location.getY() || label.getZ() != location.getZ()) label.move(location);
        String text = text(bot, tint, now);
        if (!text.equals(label.getText())) label.setText(text);
    }

    private String text(CrewAI bot, Tint tint, long now) {
        BotStatus status = BotStatus.of(bot, now);
        Activity last = activities.get(bot);
        if (!status.isWaiting()) {
            activities.put(bot, new Activity(status, now));
        } else if (last != null && (bot.isPausing() || now - last.tick() < LINGER_TICKS)) {
            status = last.status();
        }
        StationRun station = status.station();
        String activity = parse(status.key(), station == null ? 0 : station.getPlacedTnt(), station == null ? 0 : station.getTotalTnt());
        if (status.way() >= MIN_WAY) activity = parse("WAY", status.way(), activity);
        String text = tint.text + bot.getEntity().getName();
        if (station != null) text += "\n" + parse("CANNON", station);
        if (station != null && station.getMode() != null) text += "\n" + parse("MODE", station.getMode());
        text += "\n" + activity;

        CrewAI.Failure failure = failure(bot, now);
        if (failure == null) return text;
        return text + "\n" + parse(failure.noWay() ? "NO_WAY" : "FAILED", coordinates(failure.cell()));
    }

    private String parse(String key, Object... params) {
        return FightSystem.getMessage().parse("CREW_VIEW_" + key, player, params);
    }

    private static String coordinates(Cell cell) {
        return cell.x() + ", " + cell.y() + ", " + cell.z();
    }

    private static CrewAI.Failure failure(CrewAI bot, long now) {
        CrewAI.Failure failure = bot.getFailure();
        return failure == null || now - failure.tick() > FAILURE_TICKS ? null : failure;
    }

    private void addDetails(Map<Slot, Shape> shapes, Map<Cell, CrewAI> planned, CrewAI bot, Crew crew, Tint tint, long now) {
        CrewAI.Failure failure = failure(bot, now);
        if (failure != null) shapes.put(new Slot(bot, Part.FAILURE, 0), new Cube(failure.cell(), TARGET_SIZE, Material.RED_STAINED_GLASS, Color.RED));

        StationRun station = crew.getStation(bot);
        List<Cell> plan = station == null ? List.of() : station.getPlan(bot);
        numbers.computeIfAbsent(bot, key -> new PlaceNumbers()).update(plan).forEach((cell, number) -> {
            CrewAI owner = owners.get(cell);
            if (planned.containsKey(cell) && owner != bot) return;

            planned.put(cell, bot);
            shapes.put(new Slot(cell, Part.PLAN, 0), new Cube(cell, PLAN_SIZE, tint.glass(), null));
            shapes.put(new Slot(cell, Part.NUMBER, 0), new Number(cell, tint.text + String.valueOf(number)));
        });

        Stand stand = bot.getStand();
        Task task = bot.getTask();
        if (stand == null || task == null) return;

        List<Navigator.Step> path = bot.getPath();
        List<Stand> way = bot.getWay(stand);
        Way last = ways.get(bot);
        // Shown until the bot has arrived
        if (path.size() >= MIN_LINE || (!path.isEmpty() && last != null && last.to().equals(way.getLast()))) {
            ways.put(bot, new Way(stand, way.getLast()));
            // Counted from the end, so that only the first one changes while the bot follows them
            List<PathLine> lines = PathLine.of(way).reversed();
            for (int i = 0; i < lines.size(); i++) {
                shapes.put(new Slot(bot, Part.WAY, i), new Line(lines.get(i), LINE_WIDTH, tint));
            }
            shapes.put(new Slot(bot, Part.END, 0), new Floor(way.getLast(), tint));
        }
        List<Cell> built = path.stream().filter(Navigator.Step::build).map(step -> step.stand().cell()).toList();
        List<Cell> doors = bot.getDoors(stand);
        for (int i = 0; i < built.size(); i++) {
            shapes.put(new Slot(bot, Part.BUILD, built.size() - i), new Cube(built.get(i), DOOR_SIZE, tint.solid(), tint.glow()));
        }
        for (int i = 0; i < doors.size(); i++) {
            shapes.put(new Slot(bot, Part.DOOR, doors.size() - i), new Cube(doors.get(i), DOOR_SIZE, tint.glass(), tint.glow()));
        }

        // What it places next already has the lowest number, and everything else is only about getting somewhere
        Cell target = task.cell();
        if (plan.contains(target) || (!task.action().isTouching() && !task.action().isLook())) return;

        Stand end = way.getLast();
        Vector eyes = new Vector(end.centerX(), end.eyes(), end.centerZ());
        shapes.put(new Slot(bot, Part.TARGET, 0), new Cube(target, TARGET_SIZE, tint.glass(), tint.glow()));
        shapes.put(new Slot(bot, Part.AIM, 0), new Line(new PathLine(eyes, new Vector(target.x() + 0.5, target.y() + 0.5, target.z() + 0.5)), AIM_WIDTH, tint));
    }

    private static void prepare(RDisplay display, Vector3f offset, Quaternionf rotation, Vector3f size) {
        display.setBrightness(new Display.Brightness(15, 15));
        display.setTransform(new Transformation(offset, rotation, size, new Quaternionf()));
    }

    private static void prepare(RDisplay display, Location location, Material material, Color glow) {
        if (display.getX() != location.getX() || display.getY() != location.getY() || display.getZ() != location.getZ()) display.move(location);
        ((RBlockDisplay) display).setBlock(material.createBlockData());
        // Also visible through walls
        display.setGlowColorOverride(glow);
        display.setGlowing(glow != null);
    }

    private enum Part {
        PLAN,
        NUMBER,
        WAY,
        END,
        BUILD,
        DOOR,
        TARGET,
        AIM,
        FAILURE
    }

    /**
     * @param owner the bot, or the block it is about
     */
    private record Slot(Object owner, Part part, int index) {
    }

    /**
     * @param wanted when it was needed the last time
     */
    private record Shown(RDisplay display, Shape shape, long wanted) {
    }

    /**
     * @param from where the bot was at that time
     */
    private record Way(Stand from, Stand to) {
    }

    private record Activity(BotStatus status, long tick) {
    }

    private interface Shape {

        Location location();

        default RDisplay spawn(REntityServer server) {
            return new RBlockDisplay(server, location());
        }

        /**
         * @param display spawned by a shape of the same type
         */
        void draw(RDisplay display);
    }

    /**
     * In the middle of a block.
     */
    private record Cube(Cell cell, float size, Material material, Color glow) implements Shape {

        @Override
        public Location location() {
            return new Location(Config.world, cell.x(), cell.y(), cell.z());
        }

        @Override
        public void draw(RDisplay display) {
            prepare(display, location(), material, glow);
            prepare(display, new Vector3f((1 - size) / 2), new Quaternionf(), new Vector3f(size));
        }
    }

    private record Line(PathLine path, float width, Tint tint) implements Shape {

        @Override
        public Location location() {
            return path.from().toLocation(Config.world);
        }

        @Override
        public void draw(RDisplay display) {
            Quaternionf rotation = new Quaternionf().rotationTo(new Vector3f(0, 0, 1), path.direction().toVector3f());
            prepare(display, location(), tint.solid(), tint.glow());
            prepare(display, rotation.transform(new Vector3f(-width / 2, -width / 2, 0)), rotation, new Vector3f(width, width, (float) path.length()));
        }
    }

    /**
     * Where the bot is going to stand.
     */
    private record Floor(Stand stand, Tint tint) implements Shape {

        private static final float SIZE = 0.8F;

        @Override
        public Location location() {
            return new Location(Config.world, stand.centerX(), stand.feet(), stand.centerZ());
        }

        @Override
        public void draw(RDisplay display) {
            prepare(display, location(), tint.solid(), tint.glow());
            prepare(display, new Vector3f(-SIZE / 2, 0.02F, -SIZE / 2), new Quaternionf(), new Vector3f(SIZE, 0.05F, SIZE));
        }
    }

    private record Number(Cell cell, String text) implements Shape {

        @Override
        public Location location() {
            return new Location(Config.world, cell.x() + 0.5, cell.y() + 0.4, cell.z() + 0.5);
        }

        @Override
        public RDisplay spawn(REntityServer server) {
            RTextDisplay display = new RTextDisplay(server, location());
            display.setBillboard(Display.Billboard.CENTER);
            display.setSeeThrough(true);
            display.setViewRange(NUMBER_RANGE);
            prepare(display, new Vector3f(), new Quaternionf(), new Vector3f(NUMBER_SIZE));
            return display;
        }

        @Override
        public void draw(RDisplay display) {
            ((RTextDisplay) display).setText(text);
        }
    }
}
