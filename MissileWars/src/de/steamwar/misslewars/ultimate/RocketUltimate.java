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
import de.steamwar.linkage.Linked;
import de.steamwar.misslewars.Config;
import de.steamwar.misslewars.FightState;
import de.steamwar.misslewars.MWTeam;
import de.steamwar.misslewars.MissileWars;
import de.steamwar.misslewars.listener.BasicListener;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.EnumSet;
import java.util.List;

/**
 * Team ultimate: Both teams charge a rocket during the round, which one player of the team then rides into the enemy base.
 */
@Linked
public class RocketUltimate extends BasicListener {

    private static final int BAR_INTERVAL = 4;

    private final TeamUltimate red = new TeamUltimate(MissileWars.getRedTeam(), MissileWars.getBlueTeam(), Material.RED_CONCRETE, Color.RED);
    private final TeamUltimate blue = new TeamUltimate(MissileWars.getBlueTeam(), MissileWars.getRedTeam(), Material.BLUE_CONCRETE, Color.BLUE);
    private final List<TeamUltimate> ultimates = List.of(red, blue);

    private BukkitTask task;
    private int ticks = 0;

    public RocketUltimate() {
        super(EnumSet.of(FightState.FIGHTING));
    }

    @Override
    public void enable() {
        if (!Config.Ultimate) return;
        super.enable();
        task = Bukkit.getScheduler().runTaskTimer(MissileWars.getPlugin(), this::run, 1, 1);
    }

    @Override
    public void disable() {
        if (task == null) return;
        super.disable();
        task.cancel();
        task = null;
        ultimates.forEach(TeamUltimate::reset);
        Bukkit.getOnlinePlayers().forEach(player -> SWPlayer.of(player).removeComponent(UltimateBars.class));
    }

    private void run() {
        // Slow motion items freeze the ticks of the server
        if (Bukkit.getServerTickManager().isFrozen()) return;

        for (TeamUltimate ultimate : ultimates) {
            ultimate.tick();
            // The impact of a rocket can end the round
            if (task == null) return;
        }

        if (ticks++ % BAR_INTERVAL != 0) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UltimateBars bars = SWPlayer.of(player).getComponentOrDefault(UltimateBars.class, UltimateBars::new);
            red.updateBar(bars.getRed(), player);
            blue.updateBar(bars.getBlue(), player);
        }
    }

    public void launch(Player player) {
        TeamUltimate ultimate = getUltimate(MissileWars.getTeam(player));
        if (task == null || ultimate == null) {
            MissileWars.getMessage().send("ROCKET_UNAVAILABLE", player);
            return;
        }
        ultimate.launch(player);
    }

    public void fillCharge(Player player) {
        TeamUltimate ultimate = getUltimate(MissileWars.getTeam(player));
        if (task == null || ultimate == null) {
            MissileWars.getMessage().send("ROCKET_UNAVAILABLE", player);
            return;
        }
        ultimate.charge(UltimateCharge.FULL);
    }

    public boolean isPilot(Player player) {
        return getRocketOf(player) != null;
    }

    private TeamUltimate getUltimate(MWTeam team) {
        for (TeamUltimate ultimate : ultimates) {
            if (ultimate.getTeam() == team) return ultimate;
        }
        return null;
    }

    private Rocket getRocketOf(Player player) {
        for (TeamUltimate ultimate : ultimates) {
            Rocket rocket = ultimate.getRocket();
            if (rocket != null && player.equals(rocket.getPilot())) return rocket;
        }
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHandItems(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!player.isSneaking()) return;
        TeamUltimate ultimate = getUltimate(MissileWars.getTeam(player));
        if (ultimate == null || !ultimate.getCharge().isReady()) return;

        event.setCancelled(true);
        ultimate.launch(player);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        for (TeamUltimate ultimate : ultimates) {
            Rocket rocket = ultimate.getRocket();
            if (rocket == null || !rocket.isRoot(event.getEntity())) continue;

            event.blockList().removeIf(block -> FlightMath.isPortalProtected(block.getZ(), Config.RedPortalZ) || FlightMath.isPortalProtected(block.getZ(), Config.BluePortalZ));
            rocket.scatterDebris(event.getLocation(), event.blockList());
            return;
        }

        if (event.blockList().isEmpty()) return;
        double z = event.getLocation().getZ();
        for (TeamUltimate ultimate : ultimates) {
            if (FlightMath.isInHalf(z, ultimate.getEnemy().getPortalZ(), ultimate.getTeam().getPortalZ())) {
                ultimate.charge(Config.UltimateChargePerExplosion);
            }
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        TeamUltimate ultimate = getUltimate(MissileWars.getTeam(killer));
        if (ultimate != null && ultimate.getEnemy().hasPlayer(event.getEntity())) ultimate.charge(Config.UltimateChargePerKill);
    }

    @EventHandler
    public void onDismount(EntityDismountEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Rocket rocket = getRocketOf(player);
        if (rocket == null || !rocket.isRoot(event.getDismounted())) return;

        if (event.isCancellable() && !rocket.canEject()) {
            event.setCancelled(true);
            return;
        }
        rocket.onPilotLeft();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // The server removes vehicles together with a leaving passenger
        Rocket rocket = getRocketOf(event.getPlayer());
        if (rocket != null) rocket.releasePilot();
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        if (event.getEntity() instanceof Player player && isPilot(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (isPilot(event.getPlayer())) event.setCancelled(true);
    }
}
