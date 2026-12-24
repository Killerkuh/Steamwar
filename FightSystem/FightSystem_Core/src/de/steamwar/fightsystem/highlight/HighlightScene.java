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

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.RTextDisplay;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.utils.TechHiderWrapper;
import de.steamwar.techhider.ObfuscationConfig;
import lombok.Getter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * One impact: rewinds the blocks, follows the shells in slow motion and shows the destruction again.
 */
public class HighlightScene {

    private static final int LEAD_IN_TICKS = 25;
    // The chunks are still on their way to players that were just teleported
    private static final int REWIND_DELAY = 10;
    private static final int OVERHEAD_TICKS = LEAD_IN_TICKS + 15;

    private static final int MAX_FLIGHT_TICKS = 60;
    private static final int MIN_FLIGHT_TICKS = 8;
    // The camera follows behind the shell, so the shell has to be out of the cannon for some ticks
    private static final int LAUNCH_TICKS = 3;

    private static final int MAX_SHELLS = 24;
    private static final int MAX_TRAILS = 6;
    private static final int MAX_DEBRIS = 32;
    private static final int MAX_EFFECTS_PER_TICK = 4;
    private static final int ENTITY_UPDATE_INTERVAL = 2;
    private static final int HEARTBEAT_INTERVAL = 20;
    private static final int DEBRIS_TICKS = 35;
    private static final double DEBRIS_GRAVITY = 0.04;
    private static final float DEBRIS_SCALE = 0.6F;
    // Relative to the distance of the camera, so the counter always has the same size and place on the screen
    private static final double COUNTER_SCALE = 0.3;
    private static final double COUNTER_HEIGHT = 0.35;
    private static final int COUNTER_SMOOTHING = 4;
    private static final BlockData TNT = Material.TNT.createBlockData();

    private final HighlightTape tape;
    private final Impact impact;
    private final int rank;
    private final int startTick;
    private final TapeClock clock;
    private final Shell leader;

    private final List<FlyingShell> shells = new ArrayList<>();
    private final List<Debris> debris = new ArrayList<>();
    private WorldRewind rewind = null;
    private CameraPath path = null;
    private boolean cut = false;
    private RTextDisplay counter = null;
    private Vector fromPosition = null;
    private Vector fromTarget = null;
    @Getter
    private String speed = "1.0";
    private int leadInTicks = 0;
    private int playTicks = 0;
    private int destroyedBlocks = 0;
    private int countedBlocks = 0;
    private int spawnedDebris = 0;
    private boolean playing = false;
    private boolean impactReached = false;
    private boolean restoring = false;

    public HighlightScene(HighlightTape tape, Impact impact, int rank) {
        this.tape = tape;
        this.impact = impact;
        this.rank = rank;

        leader = impact.shells().stream().max(Comparator.comparingDouble(shell -> shell.getStart().distanceSquared(shell.getEnd()))).orElseThrow();
        startTick = findStart();
        clock = new TapeClock(startTick, impact.firstTick(), impact.lastTick());

        impact.shells().stream()
                .sorted(Comparator.comparingInt(Shell::getLastTick))
                .map(FlyingShell::new)
                .forEach(shells::add);
    }

    private int findStart() {
        int latest = impact.firstTick() - MIN_FLIGHT_TICKS;
        int start = Math.max(leader.getFirstTick(), impact.firstTick() - MAX_FLIGHT_TICKS);
        while (start < latest && leader.getOrigin() != Side.NONE && tape.sideAt(leader.at(start)) == leader.getOrigin()) {
            start++;
        }
        return Math.min(start + LAUNCH_TICKS, latest);
    }

    public int duration() {
        return clock.duration() + OVERHEAD_TICKS;
    }

    public Vector getCenter() {
        return impact.center().clone();
    }

    /**
     * @return whether the scene is over
     */
    public boolean tick(HighlightShow show, Collection<Player> audience) {
        if (!playing) {
            leadIn(show, audience);
            return false;
        }
        if (playTicks < clock.duration()) {
            play(show, audience);
            playTicks++;
            return false;
        }
        if (!restoring) {
            restoring = true;
            despawn();
            rewind.restore();
        }
        return rewind.advance(audience);
    }

    public void join(Player player) {
        if (rewind != null) rewind.join(player);
    }

    public void leave(Player player) {
        if (rewind != null) rewind.leave(player);
    }

    public void despawn() {
        shells.forEach(FlyingShell::despawn);
        debris.forEach(Debris::despawn);
        debris.clear();
        if (counter != null) {
            counter.die();
            counter = null;
        }
    }

    private void leadIn(HighlightShow show, Collection<Player> audience) {
        if (leadInTicks == 0) {
            fromPosition = show.getCameraPosition();
            fromTarget = show.getCameraTarget();
            rewind = new WorldRewind(tape.getLosses(), impact.center(), startTick);
            planPath();
            audience.forEach(this::announce);
        }
        leadInTicks++;

        if (cut) {
            if (leadInTicks == 1) show.cutCamera(path.position(0), path.target(0));
        } else {
            double share = CameraPath.smooth((double) leadInTicks / LEAD_IN_TICKS);
            show.moveCamera(CameraPath.blend(fromPosition, path.position(0), share), CameraPath.blend(fromTarget, path.target(0), share));
        }

        boolean rewound = leadInTicks >= REWIND_DELAY && rewind.advance(audience);
        playing = rewound && leadInTicks >= LEAD_IN_TICKS;
    }

    private void planPath() {
        ArenaTerrain terrain = new ArenaTerrain(rewind.getLosses());
        List<Vector> crater = rewind.getLosses().stream()
                .filter(loss -> loss.tick() >= impact.firstTick() && loss.tick() <= impact.lastTick())
                .map(loss -> new Vector(loss.x() + 0.5, loss.y() + 0.5, loss.z() + 0.5))
                .filter(position -> tape.sideAt(position) == impact.victim())
                .toList();
        path = new CameraPath(impact, leader, clock, crater, terrain, Config.SpecSpawn.toVector());
        cut = !CameraPath.isWayClear(terrain, fromPosition, path.position(0));
    }

    private void announce(Player player) {
        String title = impact == tape.getDecisive()
                ? FightSystem.getMessage().parse("HIGHLIGHT_TITLE_DECISIVE", player)
                : FightSystem.getMessage().parse("HIGHLIGHT_TITLE", player, rank);
        String victim = HighlightShow.team(impact.victim()).getColoredName();
        String subtitle = impact.ownGoal()
                ? FightSystem.getMessage().parse("HIGHLIGHT_OWN_GOAL", player, victim, impact.blocks())
                : FightSystem.getMessage().parse("HIGHLIGHT_HIT", player, victim, impact.blocks());
        player.sendTitle(title, subtitle, 5, 40, 10);
        player.playSound(player, Sound.BLOCK_BEACON_POWER_SELECT, 1.0F, 0.8F);
    }

    private void play(HighlightShow show, Collection<Player> audience) {
        double tapeTick = clock.tapeTick(playTicks);
        speed = String.format(Locale.ROOT, "%.1f", clock.speed(playTicks));

        if (tapeTick >= impact.firstTick()) {
            if (!impactReached) announceCasualties(audience);
            impactReached = true;
        } else if (playTicks % HEARTBEAT_INTERVAL == 0) {
            audience.forEach(player -> player.playSound(player, Sound.ENTITY_WARDEN_HEARTBEAT, 1.0F, 1.0F));
        }
        show.moveCamera(path.position(playTicks), path.target(playTicks));

        explodeShells(tapeTick, audience);
        destroyBlocks(show, tapeTick, audience);
        updateCounter(show);
        if (playTicks % ENTITY_UPDATE_INTERVAL == 0) {
            moveShells(show, tapeTick, audience);
            moveDebris(tapeTick);
        }
    }

    private void announceCasualties(Collection<Player> audience) {
        if (impact.casualties().isEmpty()) return;

        String names = HighlightShow.team(impact.victim()).getPrefix() + String.join("§8, " + HighlightShow.team(impact.victim()).getPrefix(), impact.casualties());
        audience.forEach(player -> player.sendTitle(" ", FightSystem.getMessage().parse("HIGHLIGHT_CASUALTIES", player, names), 5, 50, 10));
    }

    private void explodeShells(double tapeTick, Collection<Player> audience) {
        int effects = 0;
        for (FlyingShell shell : shells) {
            if (shell.exploded || shell.flight.getLastTick() > tapeTick) continue;

            shell.exploded = true;
            shell.despawn();
            if (effects++ >= MAX_EFFECTS_PER_TICK) continue;

            Location location = shell.flight.getEnd().toLocation(Config.world);
            for (Player player : audience) {
                player.spawnParticle(Particle.EXPLOSION_EMITTER, location, 1, 0, 0, 0, 0, null, true);
                player.playSound(location, Sound.ENTITY_GENERIC_EXPLODE, 4.0F, 0.5F);
            }
        }
    }

    private void destroyBlocks(HighlightShow show, double tapeTick, Collection<Player> audience) {
        int debrisInterval = Math.max(1, impact.blocks() / MAX_DEBRIS);
        for (BlockLoss loss : rewind.destroyUntil(tapeTick, audience)) {
            // Other hits nearby are shown as well, but do not belong to this impact
            if (loss.tick() < impact.firstTick() || loss.tick() > impact.lastTick() || destroyedBlocks >= impact.blocks()) continue;
            if (tape.sideAt(new Vector(loss.x(), loss.y(), loss.z())) != impact.victim()) continue;

            if (destroyedBlocks++ % debrisInterval == 0 && spawnedDebris < MAX_DEBRIS && !isHidden(loss)) {
                spawnedDebris++;
                debris.add(new Debris(show, loss));
            }
        }
    }

    /**
     * The TechHider does not look inside of block displays.
     */
    private static boolean isHidden(BlockLoss loss) {
        if (!TechHiderWrapper.ENABLED) return false;

        ObfuscationConfig obfuscation = FightSystem.getHullHider().getObfuscation();
        BlockState state = Block.stateById(loss.stateId());
        return obfuscation.hidesBlock(state.getBlock()) || obfuscation.hidesBlockState(state);
    }

    private void updateCounter(HighlightShow show) {
        if (countedBlocks == destroyedBlocks) return;
        if (counter == null) {
            Vector view = impact.center().clone().subtract(show.getCameraPosition());
            double distance = view.length();
            Vector up = view.getCrossProduct(new Vector(0, 1, 0)).crossProduct(view).normalize();
            Vector position = up.multiply(COUNTER_HEIGHT * distance).add(impact.center());
            counter = new RTextDisplay(show.getEntityServer(), position.toLocation(Config.world));
            counter.setBillboard(Display.Billboard.CENTER);
            counter.setTransform(scale((float) (COUNTER_SCALE * distance), new Vector3f()));
            counter.setSeeThrough(true);
            counter.setBackgroundColor(0);
            counter.setViewRange(HighlightShow.VIEW_RANGE);
        }
        countedBlocks += Math.ceilDiv(destroyedBlocks - countedBlocks, COUNTER_SMOOTHING);
        counter.setText("§c§l-" + countedBlocks);
    }

    private static Transformation scale(float scale, Vector3f translation) {
        return new Transformation(translation, new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf());
    }

    private void moveShells(HighlightShow show, double tapeTick, Collection<Player> audience) {
        int moved = 0;
        for (FlyingShell shell : shells) {
            if (shell.exploded || tapeTick < shell.flight.getFirstTick()) continue;
            if (moved >= MAX_SHELLS) return;

            Vector position = shell.flight.at(tapeTick);
            shell.move(show, position);
            if (moved++ < MAX_TRAILS) {
                Particle.DustOptions dust = new Particle.DustOptions(shell.color, 2);
                audience.forEach(player -> player.spawnParticle(Particle.DUST, position.toLocation(Config.world).add(0, 0.5, 0), 1, 0, 0, 0, 0, dust, true));
            }
        }
    }

    private void moveDebris(double tapeTick) {
        for (Iterator<Debris> iterator = debris.iterator(); iterator.hasNext(); ) {
            Debris part = iterator.next();
            double age = tapeTick - part.spawnTick;
            if (age > DEBRIS_TICKS) {
                part.despawn();
                iterator.remove();
            } else {
                part.move(age);
            }
        }
    }

    private static void despawnDisplay(RBlockDisplay display) {
        FightSystem.getHullHider().despawnREntity(display);
        display.die();
    }

    private static class FlyingShell {

        private final Shell flight;
        private final Color color;
        private RBlockDisplay display = null;
        private boolean exploded = false;

        private FlyingShell(Shell flight) {
            this.flight = flight;
            this.color = flight.getOrigin() == Side.NONE
                    ? Color.WHITE
                    : Color.fromRGB(HighlightShow.team(flight.getOrigin()).getColor().asBungee().getColor().getRGB() & 0xFFFFFF);
        }

        private void move(HighlightShow show, Vector position) {
            if (display == null) {
                display = new RBlockDisplay(show.getEntityServer(), position.toLocation(Config.world));
                display.setBlock(TNT);
                display.setTransform(scale(1, new Vector3f(-0.5F, 0, -0.5F)));
                display.setInterpolationDuration(ENTITY_UPDATE_INTERVAL);
                display.setGlowing(true);
                display.setGlowColorOverride(color);
                display.setViewRange(HighlightShow.VIEW_RANGE);
            } else {
                display.move(position.toLocation(Config.world));
            }
            // Shells inside of a hidden hull would reveal the cannon
            FightSystem.getHullHider().updateREntity(display);
        }

        private void despawn() {
            if (display == null) return;
            despawnDisplay(display);
            display = null;
        }
    }

    private class Debris {

        private final double spawnTick = clock.tapeTick(playTicks);
        private final Vector start;
        private final Vector velocity;
        private final float spin;
        private final RBlockDisplay display;

        private Debris(HighlightShow show, BlockLoss loss) {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            start = new Vector(loss.x() + 0.5, loss.y() + 0.5, loss.z() + 0.5);
            Vector towardsCamera = show.getCameraPosition().clone().subtract(start).normalize();
            velocity = towardsCamera.multiply(random.nextDouble(0.2, 0.5))
                    .add(new Vector(random.nextDouble(-0.25, 0.25), random.nextDouble(0.2, 0.6), random.nextDouble(-0.25, 0.25)));
            spin = random.nextFloat(-15, 15);

            display = new RBlockDisplay(show.getEntityServer(), start.toLocation(Config.world));
            display.setBlock(WorldRewind.blockData(loss));
            display.setTransform(scale(DEBRIS_SCALE, new Vector3f(-DEBRIS_SCALE / 2, -DEBRIS_SCALE / 2, -DEBRIS_SCALE / 2)));
            display.setInterpolationDuration(ENTITY_UPDATE_INTERVAL);
            display.setViewRange(HighlightShow.VIEW_RANGE);
            FightSystem.getHullHider().updateREntity(display);
        }

        private void move(double age) {
            Vector position = start.clone().add(velocity.clone().multiply(age)).subtract(new Vector(0, DEBRIS_GRAVITY / 2 * age * age, 0));
            Location location = position.toLocation(Config.world);
            location.setYaw((float) (spin * age));
            location.setPitch((float) (spin * age));
            display.move(location);
            FightSystem.getHullHider().updateREntity(display);
        }

        private void despawn() {
            despawnDisplay(display);
        }
    }
}
