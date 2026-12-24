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

import de.steamwar.lobby.LobbySystem;
import de.steamwar.lobby.listener.PlayerSpawn;
import de.steamwar.lobby.util.ItemBuilder;
import lombok.Getter;
import lombok.Setter;
import net.md_5.bungee.api.ChatMessageType;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.function.IntSupplier;

/**
 * Aims with the view of a player sitting behind the table. The first click charges the shot, the second one shoots.
 */
class PlayerGunner implements Gunner {

    enum Control {
        SELECT(2, Material.PAPER, "TABLETOP_ITEM_SELECT"),
        FIRE(4, Material.FIRE_CHARGE, "TABLETOP_ITEM_FIRE"),
        BOT(4, Material.IRON_SWORD, "TABLETOP_ITEM_BOT"),
        LEAVE(6, Material.RED_DYE, "TABLETOP_ITEM_LEAVE");

        private final int slot;
        private final Material material;
        private final String nameKey;

        Control(int slot, Material material, String nameKey) {
            this.slot = slot;
            this.material = material;
            this.nameKey = nameKey;
        }

        static Control inHand(Player player) {
            Material material = player.getInventory().getItemInMainHand().getType();
            for (Control control : values()) {
                if (control.material == material) return control;
            }
            return null;
        }
    }

    /**
     * Players look down at the table, so the cannon has to point higher than their view.
     */
    private static final double ELEVATION_OFFSET = 40;
    private static final int CHARGE_TICKS = 30;
    private static final int POWER_BAR_LENGTH = 30;
    private static final int PREVIEW_TICKS = 12;
    private static final double PREVIEW_POWER = 0.4;
    private static final Particle.DustOptions PREVIEW_DUST = new Particle.DustOptions(Color.WHITE, 0.4f);

    /**
     * The client repeats the click every 4 ticks while the button is held.
     */
    private static final int HOLD_TICKS = 5;
    private static final int NOT_CHARGING = -1;

    @Getter
    private final Player player;
    private final TableGeometry geometry;
    private final int side;
    private final IntSupplier wind;
    private final Entity seat;
    @Getter
    @Setter
    private MiniatureLoader loader;

    private int ticks = 0;
    private int lastClick = -HOLD_TICKS - 1;
    private int lastAction = 0;
    private int chargeStart = NOT_CHARGING;
    private boolean shoot = false;
    @Getter
    private int shots = 0;

    PlayerGunner(Player player, TableGeometry geometry, int side, Location seatLocation, IntSupplier wind) {
        this.player = player;
        this.geometry = geometry;
        this.side = side;
        this.wind = wind;

        player.setGliding(false);
        player.setFlying(false);
        player.teleport(seatLocation);
        seat = seatLocation.getWorld().spawn(seatLocation, BlockDisplay.class, display -> display.setPersistent(false));
        seat.addPassenger(player);
    }

    @Override
    public String getName() {
        return player.getName();
    }

    boolean isSeated() {
        return player.isOnline() && seat.equals(player.getVehicle());
    }

    void leave() {
        seat.remove();
        if (player.isOnline()) PlayerSpawn.giveItems(player);
    }

    void giveControls(Control... controls) {
        player.getInventory().clear();
        for (Control control : controls) {
            String name = LobbySystem.getMessage().parse(control.nameKey, player);
            player.getInventory().setItem(control.slot, new ItemBuilder(control.material).setDisplayName(name).removeAllAttributes().build());
        }
        player.getInventory().setHeldItemSlot(Control.FIRE.slot);
    }

    /**
     * @return the control that was clicked or {@code null} if the button is only held or nothing is in the hand
     */
    Control click() {
        boolean held = ticks - lastClick <= HOLD_TICKS;
        lastClick = ticks;
        if (held) return null;

        lastAction = ticks;
        return Control.inHand(player);
    }

    void prepareFight() {
        chargeStart = NOT_CHARGING;
        shoot = false;
        shots = 0;
        player.closeInventory();
        giveControls(Control.FIRE, Control.LEAVE);
    }

    void updateTicks() {
        ticks++;
    }

    int idleTicks() {
        return ticks - lastAction;
    }

    void trigger() {
        if (chargeStart == NOT_CHARGING) {
            chargeStart = ticks;
        } else {
            shoot = true;
        }
    }

    @Override
    public Aim aim() {
        return aim(chargeStart == NOT_CHARGING ? PREVIEW_POWER : power());
    }

    private Aim aim(double power) {
        Location view = player.getLocation();
        Vector direction = geometry.directionToTable(view.getDirection());
        double azimuth = Math.atan2(direction.getZ(), direction.getX() * Placement.forward(side));
        return new Aim(azimuth, Math.toRadians(ELEVATION_OFFSET - view.getPitch()), power);
    }

    private double power() {
        int phase = (ticks - chargeStart) % (2 * CHARGE_TICKS);
        return 1 - Math.abs(phase - CHARGE_TICKS) / (double) CHARGE_TICKS;
    }

    @Override
    public boolean tick(boolean loaded) {
        if (!loaded) {
            chargeStart = NOT_CHARGING;
            shoot = false;
        }
        if (ticks % 2 == 0) showStatus(loaded);
        if (loaded && ticks % 3 == 0) showPreview();
        return shoot;
    }

    void onShot() {
        shots++;
        chargeStart = NOT_CHARGING;
        shoot = false;
    }

    private void showStatus(boolean loaded) {
        if (!loaded) {
            sendActionBar("TABLETOP_STATUS_RELOADING", windArrows());
        } else if (chargeStart == NOT_CHARGING) {
            sendActionBar("TABLETOP_STATUS_READY", windArrows());
        } else {
            int filled = (int) Math.round(power() * POWER_BAR_LENGTH);
            String bar = "§6" + "|".repeat(filled) + "§8" + "|".repeat(POWER_BAR_LENGTH - filled);
            sendActionBar("TABLETOP_STATUS_CHARGING", bar, windArrows());
        }
    }

    void sendActionBar(String key, Object... params) {
        LobbySystem.getMessage().sendPrefixless(key, player, ChatMessageType.ACTION_BAR, params);
    }

    /**
     * Positive z is to the right of the first side and to the left of the second one.
     */
    private String windArrows() {
        int strength = wind.getAsInt() * Placement.forward(side);
        if (strength == 0) return "§8-";
        return "§b" + (strength > 0 ? "→" : "←").repeat(Math.abs(strength));
    }

    private void showPreview() {
        Aim aim = aim();
        Shell shell = new Shell(Placement.cannon(side), aim.velocity(Placement.forward(side)));
        for (int i = 0; i < PREVIEW_TICKS; i++) {
            shell.move(0, position -> false);
            player.spawnParticle(Particle.DUST, geometry.toWorld(shell.position()), 1, 0, 0, 0, 0, PREVIEW_DUST);
        }
    }

    void playSound(Sound sound, float pitch) {
        player.playSound(player.getLocation(), sound, 1, pitch);
    }
}
