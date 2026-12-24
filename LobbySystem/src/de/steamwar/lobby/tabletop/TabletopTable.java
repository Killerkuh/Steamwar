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
import de.steamwar.entity.REntity;
import de.steamwar.entity.REntityAction;
import de.steamwar.entity.RInteraction;
import de.steamwar.entity.RTextDisplay;
import de.steamwar.lobby.LobbySystem;
import de.steamwar.lobby.command.ModifyCommand;
import de.steamwar.lobby.jumpandrun.JumpAndRun;
import de.steamwar.lobby.util.LeaderboardManager;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.stream.Stream;

/**
 * A table on which two miniature WarGears fight each other. While nobody plays, two bots fight.
 */
public class TabletopTable implements ConfigurationSerializable {

    private enum Phase {
        DEMO,
        WAITING,
        COUNTDOWN,
        FIGHT,
        FINISHED
    }

    private static final String LEADERBOARD_KEY = "lobby@tabletop";
    private static final Map<String, TabletopTable> TABLES = new LinkedHashMap<>();

    private static final int PLAYER_COUNTDOWN = 200;
    private static final int BOT_COUNTDOWN = 60;
    private static final int MAX_FIGHT_TICKS = 4 * 60 * 20;
    private static final int FINISHED_TICKS = 140;
    private static final int MAX_IDLE_TICKS = 90 * 20;
    private static final int WIND_TICKS = 300;
    private static final int MAX_WIND = 4;
    private static final int MAX_SHELL_TICKS = 160;
    private static final int VIEWER_CHECK_TICKS = 20;
    private static final double VIEWER_DISTANCE = 40;
    private static final int LABEL_TICKS = 5;

    private static final float FIGHT_VOLUME = 0.8f;
    private static final float DEMO_VOLUME = 0.15f;

    private static final int SEAT_X = -10;
    private static final int SEAT_Y = 12;
    private static final double MIDDLE = Placement.TABLE_WIDTH / 2.0;
    private static final double STATUS_HEIGHT = 24;
    private static final double LEADERBOARD_HEIGHT = 36;

    private static class Flight {

        private final Shell shell;
        private final RBlockDisplay display;
        private int age = 0;

        private Flight(Shell shell, RBlockDisplay display) {
            this.shell = shell;
            this.display = display;
        }
    }

    public static Collection<TabletopTable> getTables() {
        return TABLES.values();
    }

    public static TabletopTable getTable(String id) {
        return TABLES.get(id);
    }

    private final String id;
    private final Location location;
    private final TableGeometry geometry;
    private final TableEffects effects;
    private final List<REntity> furniture = new ArrayList<>();
    private final RTextDisplay status;
    private final LeaderboardManager leaderboard;
    private final TableSide[] sides;
    private final List<Flight> flights = new ArrayList<>();
    private final Random random = new Random();

    private Phase phase;
    private int phaseTicks;
    private int ticks = 0;
    private int wind;
    private boolean hasViewers = false;
    private String result = "";

    @SuppressWarnings("unused")
    public TabletopTable(Map<String, Object> map) {
        this((String) map.get("id"), (Location) map.get("location"));
    }

    public TabletopTable(String id, Location location) {
        this.id = id;
        this.location = location;
        this.geometry = new TableGeometry(location);
        this.effects = new TableEffects(geometry);
        this.sides = new TableSide[]{new TableSide(geometry, 0), new TableSide(geometry, 1)};

        placeFurniture();
        status = new RTextDisplay(LobbySystem.getEntityServer(false), geometry.toWorld(new Vec(Placement.TABLE_LENGTH / 2.0, STATUS_HEIGHT, MIDDLE)));
        status.setBillboard(Display.Billboard.CENTER);
        TableGeometry.setup(status);
        leaderboard = new LeaderboardManager(LobbySystem.getEntityServer(false), LEADERBOARD_KEY, geometry.toWorld(new Vec(Placement.TABLE_LENGTH / 2.0, LEADERBOARD_HEIGHT, MIDDLE)));

        reset();
        TABLES.put(id, this);
    }

    @Override
    public Map<String, Object> serialize() {
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("location", location);
        return map;
    }

    @Override
    public String toString() {
        return id + " " + location.getBlockX() + " " + location.getBlockY() + " " + location.getBlockZ();
    }

    public String getId() {
        return id;
    }

    public void delete() {
        players().forEach(PlayerGunner::leave);
        clearFlights();
        effects.clear();
        for (TableSide side : sides) {
            side.remove();
        }
        furniture.forEach(REntity::die);
        status.die();
        leaderboard.close();
        TABLES.remove(id);
    }

    private void placeFurniture() {
        int bottom = -TableGeometry.TABLE_HEIGHT;
        int tile = 8;
        for (int x = 0; x < Placement.TABLE_LENGTH; x += tile) {
            for (int z = 0; z < Placement.TABLE_WIDTH; z += tile) {
                furniture.add(geometry.showBox(new Vec(x, -1, z), new Vec(x + tile, 0, z + tile), Material.MOSS_BLOCK));
            }
        }
        for (int x : new int[]{1, Placement.TABLE_LENGTH - 4}) {
            for (int z : new int[]{1, Placement.TABLE_WIDTH - 4}) {
                furniture.add(geometry.showBox(new Vec(x, bottom, z), new Vec(x + 3, -1, z + 3), Material.STRIPPED_DARK_OAK_LOG));
            }
        }

        for (TableSide side : sides) {
            Vec cannon = Placement.cannon(side.index);
            furniture.add(geometry.showBox(new Vec(cannon.x() - 1, 0, MIDDLE - 1.5), new Vec(cannon.x() + 1, 1, MIDDLE + 1.5), Material.DARK_OAK_PLANKS));

            Vec seat = seat(side.index);
            furniture.add(geometry.showBox(new Vec(seat.x() - 3, bottom, MIDDLE - 3), new Vec(seat.x() + 3, SEAT_Y - 1.0, MIDDLE + 3), Material.POLISHED_BLACKSTONE));
            furniture.add(geometry.showBox(new Vec(seat.x() - 3, SEAT_Y - 1.0, MIDDLE - 3), new Vec(seat.x() + 3, SEAT_Y, MIDDLE + 3), side.index == 0 ? Material.BLUE_WOOL : Material.RED_WOOL));

            RInteraction interaction = new RInteraction(LobbySystem.getEntityServer(false), geometry.toWorld(new Vec(seat.x(), bottom, MIDDLE)));
            interaction.setInteractionWidth(1);
            interaction.setInteractionHeight((float) ((SEAT_Y - bottom) * TableGeometry.VOXEL));
            interaction.setCallback((player, entity, action) -> {
                if (action == REntityAction.INTERACT && handleClick(player)) return;
                sit(player, side);
            });
            furniture.add(interaction);
        }
    }

    private static Vec seat(int side) {
        return new Vec(Placement.sideX(side, SEAT_X), SEAT_Y, MIDDLE);
    }

    private Stream<PlayerGunner> players() {
        return Stream.of(sides).map(TableSide::player).filter(Objects::nonNull);
    }

    private TableSide enemy(TableSide side) {
        return sides[1 - side.index];
    }

    private BotGunner createBot(TableSide side) {
        String name = LobbySystem.getMessage().parse("TABLETOP_BOT", null);
        return new BotGunner(name, side.index, () -> enemy(side).miniature.randomTarget(random), () -> wind);
    }

    private void sit(Player player, TableSide side) {
        if (ModifyCommand.modifying(player) || JumpAndRun.isPlayerInJumpAndRun(player) || player.isInsideVehicle()) return;

        if (phase == Phase.DEMO || (phase == Phase.FINISHED && players().findAny().isEmpty())) {
            clearGunners();
        } else if (phase != Phase.WAITING || side.gunner != null) {
            LobbySystem.getMessage().send("TABLETOP_OCCUPIED", player);
            return;
        }

        Location seatLocation = geometry.toWorld(seat(side.index));
        seatLocation.setDirection(geometry.directionToWorld(new Vec(Placement.forward(side.index), -0.25, 0)));
        PlayerGunner gunner = new PlayerGunner(player, geometry, side.index, seatLocation, () -> wind);
        side.gunner = gunner;
        gunner.setLoader(new MiniatureLoader(player, side.index, miniature -> useMiniature(side, gunner, miniature)));
        gunner.getLoader().loadLast();
        LobbySystem.getMessage().send("TABLETOP_WELCOME", player);
        reset();
    }

    private void useMiniature(TableSide side, PlayerGunner gunner, VoxelGrid<Material> miniature) {
        if (side.gunner != gunner) return;

        side.setTemplate(miniature);
        // During a fight, the new miniature is used for the next one
        if (phase == Phase.WAITING || phase == Phase.COUNTDOWN) side.rebuild();
    }

    /**
     * @return whether the player plays at this table
     */
    public boolean handleClick(Player player) {
        PlayerGunner gunner = players().filter(playerGunner -> playerGunner.getPlayer().equals(player)).findAny().orElse(null);
        if (gunner == null) return false;

        PlayerGunner.Control control = gunner.click();
        if (control == null) return true;
        switch (control) {
            case SELECT -> gunner.getLoader().openSelection();
            case BOT -> startBotFight();
            case FIRE -> {
                if (phase == Phase.FIGHT) gunner.trigger();
            }
            case LEAVE -> leave(gunner);
        }
        return true;
    }

    private void startBotFight() {
        if (phase != Phase.WAITING) return;

        for (TableSide side : sides) {
            if (side.gunner != null) continue;
            side.useDefaultTemplate();
            side.gunner = createBot(side);
        }
        startCountdown(BOT_COUNTDOWN);
    }

    private void leave(PlayerGunner gunner) {
        gunner.leave();
        TableSide side = Stream.of(sides).filter(tableSide -> tableSide.gunner == gunner).findAny().orElseThrow();
        side.gunner = null;
        side.useDefaultTemplate();
        if (phase == Phase.FIGHT && enemy(side).player() != null) finish(enemy(side));
        if (phase != Phase.FINISHED) reset();
    }

    private void clearGunners() {
        for (TableSide side : sides) {
            side.gunner = null;
        }
    }

    /**
     * Repairs both miniatures and continues with whatever is possible with the players who are still there.
     */
    private void reset() {
        clearFlights();
        effects.clear();
        for (TableSide side : sides) {
            if (side.player() == null) {
                side.gunner = null;
                side.useDefaultTemplate();
            }
            side.rebuild();
        }

        long players = players().count();
        if (players == 2) {
            startCountdown(PLAYER_COUNTDOWN);
        } else if (players == 1) {
            setPhase(Phase.WAITING);
            players().forEach(gunner -> gunner.giveControls(PlayerGunner.Control.SELECT, PlayerGunner.Control.BOT, PlayerGunner.Control.LEAVE));
        } else {
            for (TableSide side : sides) {
                side.gunner = createBot(side);
            }
            changeWind();
            setPhase(Phase.DEMO);
        }
    }

    private void setPhase(Phase phase) {
        this.phase = phase;
        phaseTicks = 0;
    }

    private void startCountdown(int duration) {
        setPhase(Phase.COUNTDOWN);
        phaseTicks = -duration;
        players().forEach(gunner -> gunner.giveControls(PlayerGunner.Control.SELECT, PlayerGunner.Control.LEAVE));
    }

    private void startFight() {
        setPhase(Phase.FIGHT);
        changeWind();
        for (TableSide side : sides) {
            side.miniature.finishBuild();
        }
        players().forEach(gunner -> {
            gunner.prepareFight();
            gunner.playSound(Sound.ENTITY_ENDER_DRAGON_GROWL, 1.5f);
        });
    }

    private void changeWind() {
        wind = random.nextInt(-MAX_WIND, MAX_WIND + 1);
    }

    void tick() {
        ticks++;
        if (ticks % VIEWER_CHECK_TICKS == 0) {
            hasViewers = !location.getNearbyPlayers(VIEWER_DISTANCE).isEmpty();
        }

        for (PlayerGunner gunner : players().toList()) {
            gunner.updateTicks();
            if (!gunner.isSeated()) {
                leave(gunner);
            } else if (phase == Phase.WAITING && gunner.idleTicks() > MAX_IDLE_TICKS) {
                kick(gunner);
            }
        }
        if (!hasViewers && players().findAny().isEmpty()) return;

        phaseTicks++;
        effects.tick();
        for (TableSide side : sides) {
            side.miniature.build();
        }
        switch (phase) {
            case COUNTDOWN -> tickCountdown();
            case DEMO, FIGHT -> tickFight();
            case FINISHED -> {
                if (phaseTicks >= FINISHED_TICKS) continuePlaying();
            }
            case WAITING -> {
                if (ticks % VIEWER_CHECK_TICKS == 0) players().forEach(gunner -> gunner.sendActionBar("TABLETOP_STATUS_WAITING"));
            }
        }
        if (ticks % LABEL_TICKS == 0) updateTexts();
    }

    private void kick(PlayerGunner gunner) {
        LobbySystem.getMessage().send("TABLETOP_IDLE", gunner.getPlayer());
        leave(gunner);
    }

    private void continuePlaying() {
        setPhase(Phase.WAITING);
        for (PlayerGunner gunner : players().toList()) {
            if (gunner.getShots() == 0) kick(gunner);
        }
        reset();
    }

    private void tickCountdown() {
        if (phaseTicks >= 0) {
            startFight();
        } else if (phaseTicks >= -60 && phaseTicks % 20 == 0) {
            players().forEach(gunner -> gunner.playSound(Sound.BLOCK_NOTE_BLOCK_PLING, 1));
        }
    }

    private void tickFight() {
        if (phaseTicks % WIND_TICKS == 0) changeWind();

        for (TableSide side : sides) {
            side.reload();
            if (side.gunner.tick(side.isLoaded())) shoot(side);
            if (ticks % 2 == 0) side.updateBarrel();
        }

        tickFlights();

        boolean firstDefeated = sides[0].isDefeated();
        boolean secondDefeated = sides[1].isDefeated();
        if (firstDefeated && secondDefeated) {
            finish(null);
        } else if (firstDefeated || secondDefeated) {
            finish(sides[firstDefeated ? 1 : 0]);
        } else if (phaseTicks >= MAX_FIGHT_TICKS) {
            double difference = sides[0].miniature.intact() - sides[1].miniature.intact();
            finish(difference == 0 ? null : sides[difference > 0 ? 0 : 1]);
        }
    }

    private float volume() {
        return players().findAny().isPresent() ? FIGHT_VOLUME : DEMO_VOLUME;
    }

    private void shoot(TableSide side) {
        Shell shell = side.shoot();
        PlayerGunner player = side.player();
        if (player != null) player.onShot();
        flights.add(new Flight(shell, geometry.showMovingBlock(shell.position(), 1.6, Material.TNT)));
        effects.shot(side.muzzle(), volume());
    }

    private void tickFlights() {
        List<Vec> impacts = new ArrayList<>();
        flights.removeIf(flight -> {
            boolean hit = flight.shell.move(wind, this::isHit);
            if (hit) impacts.add(flight.shell.position());
            if (hit || ++flight.age > MAX_SHELL_TICKS) {
                flight.display.die();
                return true;
            }
            flight.display.move(geometry.toWorld(flight.shell.position()));
            effects.trail(flight.shell.position());
            return false;
        });
        impacts.forEach(this::explode);
    }

    private void clearFlights() {
        flights.forEach(flight -> flight.display.die());
        flights.clear();
    }

    private boolean isHit(Vec position) {
        if (position.y() <= 0) return Placement.isOnTable(position) || position.y() < -TableGeometry.TABLE_HEIGHT;
        return sides[0].miniature.isHit(position) || sides[1].miniature.isHit(position);
    }

    private void explode(Vec position) {
        effects.explosion(position, false, volume());
        for (TableSide side : sides) {
            Miniature.Damage damage = side.miniature.explode(position, random);
            effects.blast(damage.blasted());
            effects.collapse(damage.collapsed());
            if (damage.magazine() == null) continue;

            effects.explosion(damage.magazine(), true, volume());
            players().forEach(gunner -> LobbySystem.getMessage().send("TABLETOP_MAGAZINE", gunner.getPlayer(), side.coloredName()));
        }
    }

    /**
     * @param winner {@code null} for a draw
     */
    private void finish(TableSide winner) {
        int fightTicks = phaseTicks;
        setPhase(Phase.FINISHED);
        clearFlights();
        for (TableSide side : sides) {
            if (!side.isDefeated()) continue;
            effects.explosion(new Vec(Placement.sideX(side.index, 7), 4, MIDDLE), true, volume());
            effects.blast(side.miniature.destroy());
        }

        result = winner == null ? LobbySystem.getMessage().parse("TABLETOP_DRAW", null) : LobbySystem.getMessage().parse("TABLETOP_WINNER", null, winner.coloredName());
        players().forEach(gunner -> {
            boolean won = winner != null && winner.gunner == gunner;
            String title = winner == null ? "TABLETOP_DRAW" : won ? "TABLETOP_VICTORY" : "TABLETOP_DEFEAT";
            Player player = gunner.getPlayer();
            player.sendTitle(LobbySystem.getMessage().parse(title, player), "", 5, 50, 10);
            gunner.playSound(won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_WITHER_DEATH, 1);
            gunner.giveControls(PlayerGunner.Control.LEAVE);
        });

        if (winner != null && winner.player() != null && enemy(winner).isDefeated() && enemy(winner).player() == null) {
            updateBestTime(winner.player().getPlayer(), fightTicks * 50L);
        }
    }

    private void updateBestTime(Player player, long time) {
        LobbySystem.getMessage().send("TABLETOP_TIME", player, LeaderboardManager.renderTime(time));
        SteamwarUser user = SteamwarUser.get(player.getUniqueId());
        if (time >= leaderboard.getPlayerTime(user)) return;

        LobbySystem.getMessage().send("TABLETOP_NEW_BEST", player);
        leaderboard.updateBestTime(user, time);
        TABLES.values().stream().filter(table -> table != this).forEach(table -> table.leaderboard.update());
    }

    private void updateTexts() {
        for (TableSide side : sides) {
            side.updateLabel();
        }

        String text = LobbySystem.getMessage().parse("TABLETOP_TITLE", null) + "\n" + switch (phase) {
            case DEMO -> LobbySystem.getMessage().parse("TABLETOP_HINT", null);
            case WAITING -> LobbySystem.getMessage().parse("TABLETOP_HINT_OPPONENT", null);
            case COUNTDOWN -> "§e" + Math.ceilDiv(-phaseTicks, 20);
            case FIGHT -> "§e" + LeaderboardManager.renderSeconds((MAX_FIGHT_TICKS - phaseTicks) / 20);
            case FINISHED -> result;
        };
        if (!text.equals(status.getText())) status.setText(text);
    }
}
