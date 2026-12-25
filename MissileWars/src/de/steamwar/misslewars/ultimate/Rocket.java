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


package de.steamwar.misslewars.ultimate;

import de.steamwar.core.SWPlayer;
import de.steamwar.misslewars.Config;
import de.steamwar.misslewars.FightState;
import de.steamwar.misslewars.MWTeam;
import de.steamwar.misslewars.MissileWars;
import de.steamwar.misslewars.SpawnPlatformCreator;
import lombok.Getter;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * A rocket in the world, steered by the view of the player riding on it.
 */
class Rocket {

    private enum Phase {
        IGNITION,   // standing on its flame, the enemy gets warned
        ASCENT,     // rising through everything above the launch position
        FLIGHT,     // steered, vulnerable and explosive
        FINISHED
    }

    private static final int IGNITION_TICKS = 40;
    private static final int MIN_ASCENT_TICKS = 25;
    private static final int MAX_ASCENT_TICKS = 80;
    private static final int STATUS_INTERVAL = 4;

    private static final double LAUNCH_HEIGHT = 3;
    private static final double MAX_HEIGHT_ABOVE_SPAWN = 60;
    private static final double BORDER_DISTANCE = 2;
    private static final double NOSE_LENGTH = 2.5;
    private static final double TAIL_LENGTH = 2.3;

    private static final double ASCENT_SPEED = 0.6;
    private static final double CRUISE_SPEED = 1.0;
    private static final double BOOST_SPEED = 1.5;
    private static final double ACCELERATION = 0.03;
    private static final double TURN_RATE = Math.toRadians(4.5);

    private static final double HIT_RADIUS = 1.8;
    private static final double PROJECTILE_SEARCH_RADIUS = 8;
    private static final int FIREBALL_DAMAGE = 2;

    private static final double UNMANNED_POWER = 0.7;
    private static final int MAX_DEBRIS = 30;
    private static final int SHOCKWAVE_PARTICLES = 48;

    private final TeamUltimate ultimate;
    private final RocketModel model;
    private final World world;
    private final Location location;

    @Getter
    private Player pilot;
    private Phase phase = Phase.IGNITION;
    private int phaseTicks = 0;
    private Vector direction = new Vector(0, 1, 0);
    private double speed = 0;
    private int fuel = Config.RocketFlightTime;
    @Getter
    private int health = Config.RocketHealth;

    Rocket(TeamUltimate ultimate, Player pilot) {
        this.ultimate = ultimate;
        this.pilot = pilot;
        this.world = pilot.getWorld();
        this.location = pilot.getLocation().add(0, LAUNCH_HEIGHT, 0);
        this.location.setDirection(direction);
        this.model = new RocketModel(location, ultimate.getMaterial(), ultimate.getGlowColor());
        this.model.mount(pilot);
    }

    void tick() {
        phaseTicks++;
        if (pilot != null && (pilot.isDead() || !ultimate.getTeam().hasPlayer(pilot))) releasePilot();

        switch (phase) {
            case IGNITION -> ignite();
            case ASCENT -> ascend();
            case FLIGHT -> fly();
            case FINISHED -> {
                return;
            }
        }

        if (!isFinished() && pilot != null && phaseTicks % STATUS_INTERVAL == 0) sendStatus();
    }

    private void nextPhase(Phase next) {
        phase = next;
        phaseTicks = 0;
    }

    private void ignite() {
        spawnExhaust(Particle.FLAME);
        if (phaseTicks % 10 == 0) {
            world.playSound(location, Sound.BLOCK_NOTE_BLOCK_BIT, 8, 0.5f + phaseTicks / 40f);
        }
        if (phaseTicks < IGNITION_TICKS) return;

        world.playSound(location, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 8, 0.5f);
        world.playSound(location, Sound.ENTITY_ENDER_DRAGON_GROWL, 8, 1.4f);
        nextPhase(Phase.ASCENT);
    }

    private void ascend() {
        speed = FlightMath.approach(speed, ASCENT_SPEED, ACCELERATION);
        move();
        spawnExhaust(Particle.FLAME);

        boolean free = location.getBlock().isPassable() && findObstacle() == null;
        if (phaseTicks >= MAX_ASCENT_TICKS || (phaseTicks >= MIN_ASCENT_TICKS && free)) nextPhase(Phase.FLIGHT);
    }

    private void fly() {
        boolean boosting = pilot != null && fuel > 0 && pilot.getCurrentInput().isJump();
        fuel -= boosting ? 2 : 1;

        direction = FlightMath.steer(direction, getTargetDirection(), TURN_RATE);
        speed = FlightMath.approach(speed, boosting ? BOOST_SPEED : CRUISE_SPEED, ACCELERATION);

        checkProjectiles();
        if (isFinished()) return;

        RayTraceResult obstacle = findObstacle();
        if (obstacle != null) {
            explode(obstacle.getHitPosition().subtract(direction.clone().multiply(0.3)).toLocation(world));
            return;
        }

        move();
        if (location.getZ() < Config.ArenaMinZ || location.getZ() > Config.ArenaMaxZ) {
            explode(location.clone());
            return;
        }
        if (location.getY() < Config.ArenaMinY) {
            remove();
            return;
        }

        spawnExhaust(boosting ? Particle.SOUL_FIRE_FLAME : Particle.FLAME);
        if (phaseTicks % 5 == 0) {
            world.playSound(location, Sound.ENTITY_BLAZE_SHOOT, 3, boosting ? 0.8f : 0.5f);
        }
    }

    private Vector getTargetDirection() {
        if (fuel <= 0) return new Vector(0, -1, 0);
        if (pilot == null) return direction;
        return pilot.getLocation().getDirection();
    }

    private void move() {
        location.add(direction.clone().multiply(speed));
        location.setX(Math.clamp(location.getX(), Config.ArenaMinX + BORDER_DISTANCE, Config.ArenaMaxX - BORDER_DISTANCE));
        location.setY(Math.min(location.getY(), ultimate.getTeam().getSpawn().getY() + MAX_HEIGHT_ABOVE_SPAWN));
        location.setDirection(direction);
        model.move(location);
    }

    private Location getBody() {
        return location.clone().subtract(0, 0.5, 0);
    }

    private RayTraceResult findObstacle() {
        return world.rayTraceBlocks(getBody(), direction, NOSE_LENGTH + speed, FluidCollisionMode.NEVER, false);
    }

    private void checkProjectiles() {
        Vector position = getBody().toVector();
        Vector velocity = direction.clone().multiply(speed);
        for (Entity entity : world.getNearbyEntities(location, PROJECTILE_SEARCH_RADIUS, PROJECTILE_SEARCH_RADIUS, PROJECTILE_SEARCH_RADIUS, Projectile.class::isInstance)) {
            Projectile projectile = (Projectile) entity;
            if (!(projectile.getShooter() instanceof Player shooter) || !ultimate.getEnemy().hasPlayer(shooter)) continue;
            if (projectile instanceof AbstractArrow arrow && arrow.isInBlock()) continue;
            if (!FlightMath.willCollide(position, velocity, projectile.getLocation().toVector(), projectile.getVelocity(), HIT_RADIUS)) continue;

            projectile.remove();
            hit(shooter, projectile instanceof Fireball ? FIREBALL_DAMAGE : 1);
            if (isFinished()) return;
        }
    }

    private void hit(Player shooter, int damage) {
        health = Math.max(0, health - damage);
        shooter.playSound(shooter.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, 1, 1);
        world.playSound(location, Sound.ENTITY_IRON_GOLEM_DAMAGE, 4, 0.7f);
        spawnParticles(Particle.LARGE_SMOKE, location, 15, 0.5, 0.05);
        if (health > 0) return;

        Player ejected = pilot;
        remove();
        if (ejected != null) ejectPilot(ejected);
        spawnParticles(Particle.EXPLOSION_EMITTER, location, 1, 0, 0);
        world.playSound(location, Sound.ENTITY_GENERIC_EXPLODE, 10, 1.2f);
        ultimate.onRocketShotDown(shooter);
    }

    private void explode(Location point) {
        Player rider = pilot;
        remove();

        MWTeam team = ultimate.getTeam();
        MWTeam enemy = ultimate.getEnemy();
        boolean breakBlocks = FlightMath.isInHalf(point.getZ(), enemy.getPortalZ(), team.getPortalZ());
        double power = Config.RocketPower * (rider != null ? 1 : UNMANNED_POWER);

        ultimate.onRocketImpact(rider);
        if (rider != null) rider.setHealth(0);

        spawnParticles(Particle.EXPLOSION_EMITTER, point, 6, 2, 0);
        for (int i = 0; i < SHOCKWAVE_PARTICLES; i++) {
            double angle = 2 * Math.PI * i / SHOCKWAVE_PARTICLES;
            // A count of 0 turns the offset into the direction of the particle
            world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, point, 0, Math.cos(angle), 0.05, Math.sin(angle), 0.6, null, true);
        }
        world.playSound(point, Sound.ENTITY_GENERIC_EXPLODE, 12, 0.5f);
        world.playSound(point, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 12, 0.6f);

        // Last, because the explosion may end the round
        world.createExplosion(point, (float) power, false, breakBlocks, model.getRoot());
    }

    /**
     * Throws a sample of the destroyed blocks through the air.
     */
    void scatterDebris(Location center, List<Block> blocks) {
        List<BlockData> debris = blocks.stream()
                .filter(block -> block.getType().isOccluding() && block.getType() != Material.TNT)
                .map(Block::getBlockData)
                .collect(Collectors.toList());
        Collections.shuffle(debris);

        ThreadLocalRandom random = ThreadLocalRandom.current();
        debris.stream().limit(MAX_DEBRIS).forEach(blockData -> {
            FallingBlock fallingBlock = world.spawn(center, FallingBlock.class, entity -> {
                entity.setBlockData(blockData);
                entity.setCancelDrop(true);
                entity.setHurtEntities(false);
                entity.setPersistent(false);
            });
            fallingBlock.setVelocity(new Vector(random.nextDouble(-0.8, 0.8), random.nextDouble(0.4, 1.2), random.nextDouble(-0.8, 0.8)));
        });
    }

    /**
     * Pilots can only jump off before the middle of the arena, otherwise the rocket would be a taxi to the enemy portal.
     */
    boolean canEject() {
        return phase == Phase.FLIGHT && isInOwnHalf();
    }

    private boolean isInOwnHalf() {
        return FlightMath.isInHalf(location.getZ(), ultimate.getTeam().getPortalZ(), ultimate.getEnemy().getPortalZ());
    }

    /**
     * Called when the pilot left the rocket on their own. The rocket keeps its course without them.
     */
    void onPilotLeft() {
        Player ejected = pilot;
        pilot = null;
        if (ejected != null && phase == Phase.FLIGHT && ejected.isOnline()) ejectPilot(ejected);
    }

    private void ejectPilot(Player ejected) {
        world.playSound(location, Sound.ENTITY_BREEZE_SHOOT, 3, 1);
        if (isInOwnHalf()) {
            launchPilot(ejected);
        } else {
            returnPilot(ejected);
        }
    }

    private void launchPilot(Player ejected) {
        Vector velocity = direction.clone().multiply(speed * 0.5).setY(0.9);
        ejected.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 100, 0));
        // The player is still being dismounted in this tick
        Bukkit.getScheduler().runTask(MissileWars.getPlugin(), () -> ejected.setVelocity(velocity));
    }

    /**
     * Brings the pilot back to their own spawn. Otherwise they would land next to the enemy portal and could break it by hand.
     */
    private void returnPilot(Player ejected) {
        // The player is still being dismounted in this tick
        Bukkit.getScheduler().runTask(MissileWars.getPlugin(), () -> {
            MWTeam team = ultimate.getTeam();
            if (!ejected.isOnline() || ejected.isDead() || !team.hasPlayer(ejected) || MissileWars.getFightState() != FightState.FIGHTING) return;

            ejected.teleport(team.getSpawn());
            ejected.setVelocity(new Vector());
            ejected.setFallDistance(0);
            ejected.playSound(team.getSpawn(), Sound.ENTITY_PLAYER_TELEPORT, 1, 1);
            new SpawnPlatformCreator(ejected);
        });
    }

    void releasePilot() {
        Player released = pilot;
        // Unset first, so that the dismount is not treated as an ejection
        pilot = null;
        if (released != null) model.dismount(released);
    }

    void remove() {
        if (isFinished()) return;
        releasePilot();
        nextPhase(Phase.FINISHED);
        model.remove();
    }

    boolean isFinished() {
        return phase == Phase.FINISHED;
    }

    boolean isRoot(Entity entity) {
        return model.getRoot().equals(entity);
    }

    double getFuel() {
        return Math.clamp(fuel / (double) Config.RocketFlightTime, 0, 1);
    }

    private void sendStatus() {
        int distance = (int) Math.abs(location.getZ() - ultimate.getEnemy().getPortalZ());
        String status = "ROCKET_STATUS_LAUNCH";
        if (phase == Phase.FLIGHT) status = canEject() ? "ROCKET_STATUS" : "ROCKET_STATUS_COMMITTED";
        SWPlayer.of(pilot).using(MissileWars.getMessage()).sendActionBar(status, health, (int) (getFuel() * 100), distance);
    }

    private void spawnExhaust(Particle flame) {
        Location tail = getBody().subtract(direction.clone().multiply(TAIL_LENGTH));
        spawnParticles(flame, tail, 8, 0.15, 0.03);
        spawnParticles(Particle.CAMPFIRE_COSY_SMOKE, tail, 2, 0.1, 0.01);
    }

    private void spawnParticles(Particle particle, Location center, int count, double spread, double extra) {
        world.spawnParticle(particle, center, count, spread, spread, spread, extra, null, true);
    }
}
