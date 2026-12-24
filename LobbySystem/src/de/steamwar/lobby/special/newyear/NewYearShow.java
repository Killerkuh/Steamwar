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

package de.steamwar.lobby.special.newyear;

import de.steamwar.entity.RTextDisplay;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedTimer;
import de.steamwar.lobby.LobbySystem;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Random;

/**
 * Counts down to the new year in the sky in front of the spawn, followed by fireworks.
 * What is shown only depends on the clock, so the show continues after a lobby restart.
 */
@Linked
public class NewYearShow {

    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final long COUNTDOWN_SECONDS = Duration.ofHours(1).toSeconds();
    private static final long FIREWORK_SECONDS = Duration.ofMinutes(5).toSeconds();
    private static final long FINALE_SECONDS = 20;
    private static final long PREVIEW_COUNTDOWN_SECONDS = 15;
    private static final int FINAL_SECONDS = 10;

    private static final double SKY_TEXT_DISTANCE = 45;
    private static final double SKY_TEXT_HEIGHT = 25;
    private static final float SKY_TEXT_SCALE = 40;

    private static final double MIN_FIREWORK_RADIUS = 20;
    private static final double MAX_FIREWORK_RADIUS = 50;
    private static final int MIDNIGHT_FIREWORKS = 16;
    private static final int FINALE_FIREWORKS = 4;

    private static final List<Color> COLORS = List.of(Color.YELLOW, Color.ORANGE, Color.RED, Color.FUCHSIA, Color.AQUA, Color.BLUE, Color.LIME, Color.WHITE);

    private final World world = Bukkit.getWorlds().get(0);
    private final Random random = new Random();

    private ZonedDateTime previewMidnight;
    private RTextDisplay skyText;
    private long lastSecondsLeft;

    /**
     * @return the new year closest to the given time
     */
    static ZonedDateTime closestNewYear(ZonedDateTime time) {
        int year = time.getMonthValue() > Month.JUNE.getValue() ? time.getYear() + 1 : time.getYear();
        return LocalDate.of(year, Month.JANUARY, 1).atStartOfDay(time.getZone());
    }

    /**
     * @return seconds until midnight rounded up, zero or negative once midnight has passed
     */
    static long secondsLeft(ZonedDateTime now, ZonedDateTime midnight) {
        return Math.ceilDiv(Duration.between(now, midnight).toMillis(), 1000);
    }

    private static boolean isRunning(long secondsLeft) {
        return secondsLeft <= COUNTDOWN_SECONDS && secondsLeft > -FIREWORK_SECONDS;
    }

    static boolean isFinale(long secondsLeft) {
        return secondsLeft <= FINALE_SECONDS - FIREWORK_SECONDS;
    }

    /**
     * @return {@code true} if the show is running because of the new year and not because of a preview
     */
    public boolean isRealShowRunning() {
        ZonedDateTime now = ZonedDateTime.now(ZONE);
        return isRunning(secondsLeft(now, closestNewYear(now)));
    }

    /**
     * Starts a preview with a short countdown, or stops the running one.
     *
     * @return {@code true} if a preview is running now
     */
    public boolean togglePreview() {
        if (previewMidnight == null) {
            stop();
            previewMidnight = ZonedDateTime.now(ZONE).plusSeconds(PREVIEW_COUNTDOWN_SECONDS);
            return true;
        }

        stop();
        return false;
    }

    @LinkedTimer(delay = 5, period = 5)
    private void update() {
        ZonedDateTime now = ZonedDateTime.now(ZONE);
        ZonedDateTime newYear = closestNewYear(now);
        long secondsLeft = secondsLeft(now, newYear);
        if (isRunning(secondsLeft)) {
            previewMidnight = null;
        } else if (previewMidnight != null) {
            secondsLeft = secondsLeft(now, previewMidnight);
        }
        if (!isRunning(secondsLeft)) {
            stop();
            return;
        }

        String year = String.valueOf(newYear.getYear());
        if (skyText == null) {
            spawnSkyText();
            updateSkyText(secondsLeft, year);
        } else if (secondsLeft <= 0 && lastSecondsLeft > 0) {
            celebrateMidnight(year);
        }

        if (secondsLeft != lastSecondsLeft) {
            updateSkyText(secondsLeft, year);
        }
        if (secondsLeft <= 0 && !Bukkit.getOnlinePlayers().isEmpty()) {
            int fireworks = isFinale(secondsLeft) ? FINALE_FIREWORKS : 1;
            for (int i = 0; i < fireworks; i++) {
                launchFirework(random.nextDouble() * 2 * Math.PI);
            }
        }
    }

    private void stop() {
        previewMidnight = null;
        if (skyText == null) return;

        skyText.die();
        skyText = null;
    }

    private void spawnSkyText() {
        Location location = world.getSpawnLocation();
        location.setPitch(0);
        location.add(location.getDirection().multiply(SKY_TEXT_DISTANCE)).add(0, SKY_TEXT_HEIGHT, 0);

        skyText = new RTextDisplay(LobbySystem.getEntityServer(false), location);
        skyText.setTransform(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(SKY_TEXT_SCALE), new Quaternionf()));
        skyText.setBillboard(Display.Billboard.CENTER);
        skyText.setBrightness(new Display.Brightness(15, 15));
        skyText.setBackgroundColor(0);
        skyText.setViewRange(4);
    }

    private void updateSkyText(long secondsLeft, String year) {
        lastSecondsLeft = secondsLeft;
        if (secondsLeft <= 0) {
            skyText.setText((secondsLeft % 2 == 0 ? "§6§l" : "§e§l") + year);
        } else if (secondsLeft <= FINAL_SECONDS) {
            skyText.setText("§c§l" + secondsLeft);
            Bukkit.getOnlinePlayers().forEach(player -> player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1, 1));
        } else {
            skyText.setText("§e" + String.format("%02d:%02d", secondsLeft / 60, secondsLeft % 60));
        }
    }

    private void celebrateMidnight(String year) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            String title = LobbySystem.getMessage().parse("NEW_YEAR_TITLE", player, year);
            String subtitle = LobbySystem.getMessage().parse("NEW_YEAR_SUBTITLE", player);
            player.sendTitle(title, subtitle, 5, 80, 20);
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
            NewYearFortune.sendHint(player);
        }

        for (int i = 0; i < MIDNIGHT_FIREWORKS; i++) {
            launchFirework(2 * Math.PI * i / MIDNIGHT_FIREWORKS);
        }
    }

    private void launchFirework(double angle) {
        double radius = random.nextDouble(MIN_FIREWORK_RADIUS, MAX_FIREWORK_RADIUS);
        Location location = world.getSpawnLocation().add(new Vector(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
        if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return;

        // Start above roofs and trees, as fireworks explode when they hit a block
        location.setY(world.getHighestBlockYAt(location) + 2.0);
        world.spawn(location, Firework.class, firework -> {
            FireworkMeta meta = firework.getFireworkMeta();
            meta.addEffect(randomEffect());
            meta.setPower(random.nextInt(1, 3));
            firework.setFireworkMeta(meta);
        });
    }

    private FireworkEffect randomEffect() {
        FireworkEffect.Type[] types = FireworkEffect.Type.values();
        return FireworkEffect.builder()
                .with(types[random.nextInt(types.length)])
                .withColor(randomColor(), randomColor())
                .withFade(randomColor())
                .flicker(random.nextBoolean())
                .trail(random.nextBoolean())
                .build();
    }

    private Color randomColor() {
        return COLORS.get(random.nextInt(COLORS.size()));
    }
}
