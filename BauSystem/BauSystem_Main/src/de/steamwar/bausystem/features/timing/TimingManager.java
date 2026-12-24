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

package de.steamwar.bausystem.features.timing;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.SWUtils;
import de.steamwar.bausystem.features.timing.model.Probe;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.utils.TickManager;
import de.steamwar.core.SWPlayer;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Linked
public class TimingManager implements Listener {

    @LinkedInstance
    public static TimingManager instance;

    /** Only regions with at least one probe */
    private final Map<Region, TimingRegion> regions = new HashMap<>();

    Optional<TimingRegion> get(Player player) {
        return Optional.ofNullable(regions.get(Region.getRegion(player.getLocation())));
    }

    void toggleProbe(Player player, Block block) {
        Region region = Region.getRegion(block.getLocation());
        TimingRegion timing = regions.computeIfAbsent(region, r -> new TimingRegion(block.getWorld()));

        Optional<Probe> existing = timing.probeAt(block);
        if (existing.isPresent()) {
            timing.removeProbe(existing.get());
            SWUtils.sendToActionbar(player, BauSystem.MESSAGE.parse("TIMING_PROBE_REMOVED", player, existing.get().number()));
            if (timing.getProbes().isEmpty()) {
                remove(region);
                return;
            }
        } else if (timing.isFull()) {
            SWUtils.sendToActionbar(player, BauSystem.MESSAGE.parse("TIMING_PROBE_LIMIT", player, TimingRegion.MAX_PROBES));
            return;
        } else {
            Probe probe = timing.addProbe(block);
            SWUtils.sendToActionbar(player, BauSystem.MESSAGE.parse("TIMING_PROBE_ADDED", player, probe.number(), probe.name()));
        }

        TimingView.show(player, timing);
        updateViews(timing);
    }

    /**
     * @return whether there were probes
     */
    boolean clear(Player player) {
        return remove(Region.getRegion(player.getLocation()));
    }

    private boolean remove(Region region) {
        TimingRegion timing = regions.remove(region);
        if (timing == null) return false;
        TimingView.of(timing).forEach(TimingView::hide);
        return true;
    }

    void updateViews(TimingRegion timing) {
        TimingView.of(timing).forEach(viewer -> TimingView.get(viewer).ifPresent(TimingView::update));
    }

    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        if (regions.isEmpty() || !TickManager.impl.isGameRunning()) return;
        regions.values().forEach(timing -> {
            if (!timing.tick()) return;
            updateViews(timing);
            List<Player> viewers = TimingView.of(timing);
            viewers.forEach(viewer -> SWPlayer.of(viewer).using(BauSystem.MESSAGE).sendActionBar("TIMING_MEASURED", timing.getMeasurement().length()));
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (regions.isEmpty()) return;
        TimingRegion timing = regions.get(Region.getRegion(event.getBlock().getLocation()));
        if (timing != null) timing.onDispense(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent event) {
        if (regions.isEmpty() || !(event.getEntity() instanceof TNTPrimed tnt)) return;
        TimingRegion timing = regions.get(Region.getRegion(event.getLocation()));
        if (timing != null) timing.onPrimed(tnt);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onExplode(EntityExplodeEvent event) {
        if (regions.isEmpty() || !(event.getEntity() instanceof TNTPrimed tnt)) return;
        regions.values().forEach(timing -> timing.onExplode(tnt));
    }
}
