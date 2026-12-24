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

package de.steamwar.lobby.tabletop;

import de.steamwar.entity.RBlockDisplay;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Debris, particles and sounds of a table.
 */
class TableEffects {

    private static final int MAX_PIECES_PER_BLAST = 14;
    private static final int MAX_PIECES = 60;
    private static final double PIECE_SIZE = 0.9;
    private static final double BLAST_SPEED = 0.5;
    private static final int PIECE_LIFETIME = 60;
    private static final List<Material> PIECE_MATERIALS = List.of(Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.BLACK_CONCRETE, Material.POLISHED_DEEPSLATE);

    private static class Piece {

        private final Shell motion;
        private final RBlockDisplay display;
        private int age = 0;

        private Piece(Shell motion, RBlockDisplay display) {
            this.motion = motion;
            this.display = display;
        }
    }

    private final TableGeometry geometry;
    private final World world;
    private final Random random = new Random();
    private final List<Piece> pieces = new ArrayList<>();

    TableEffects(TableGeometry geometry) {
        this.geometry = geometry;
        this.world = geometry.toWorld(new Vec(0, 0, 0)).getWorld();
    }

    void tick() {
        pieces.removeIf(piece -> {
            boolean landed = piece.motion.move(0, position -> position.y() <= 0 && Placement.isOnTable(position));
            if (landed || ++piece.age > PIECE_LIFETIME) {
                piece.display.die();
                return true;
            }
            piece.display.move(geometry.toWorld(piece.motion.position()));
            return false;
        });
    }

    void clear() {
        pieces.forEach(piece -> piece.display.die());
        pieces.clear();
    }

    void blast(List<Vec> positions) {
        throwPieces(positions, BLAST_SPEED);
    }

    void collapse(List<Vec> positions) {
        throwPieces(positions, 0);
    }

    private void throwPieces(List<Vec> positions, double speed) {
        List<Vec> shuffled = new ArrayList<>(positions);
        Collections.shuffle(shuffled, random);
        int amount = Math.min(shuffled.size(), Math.min(MAX_PIECES_PER_BLAST, MAX_PIECES - pieces.size()));
        for (Vec position : shuffled.subList(0, Math.max(0, amount))) {
            Vec velocity = new Vec(random.nextGaussian() * speed, random.nextDouble() * 2 * speed, random.nextGaussian() * speed);
            Material material = PIECE_MATERIALS.get(random.nextInt(PIECE_MATERIALS.size()));
            pieces.add(new Piece(new Shell(position, velocity), geometry.showMovingBlock(position, PIECE_SIZE, material)));
        }
    }

    void explosion(Vec position, boolean large, float volume) {
        Location location = geometry.toWorld(position);
        world.spawnParticle(large ? Particle.EXPLOSION_EMITTER : Particle.EXPLOSION, location, 1);
        world.spawnParticle(Particle.SMOKE, location, large ? 40 : 12, 0.2, 0.2, 0.2, 0.02);
        world.spawnParticle(Particle.FLAME, location, large ? 30 : 6, 0.1, 0.1, 0.1, 0.05);
        play(position, Sound.ENTITY_GENERIC_EXPLODE, large ? volume * 1.5f : volume, large ? 0.8f : 1.4f);
    }

    void shot(Vec position, float volume) {
        world.spawnParticle(Particle.LARGE_SMOKE, geometry.toWorld(position), 4, 0.05, 0.05, 0.05, 0.01);
        play(position, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, volume, 0.6f);
    }

    void trail(Vec position) {
        world.spawnParticle(Particle.SMOKE, geometry.toWorld(position), 1, 0, 0, 0, 0);
    }

    void play(Vec position, Sound sound, float volume, float pitch) {
        world.playSound(geometry.toWorld(position), sound, SoundCategory.BLOCKS, volume, pitch);
    }
}
