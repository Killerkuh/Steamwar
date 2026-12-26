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

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.ai.nav.Cell;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.linkage.Linked;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;

/**
 * Lets bots notice what players of their own team load and unload, and TNT igniting and damage next to them.
 */
@Linked
public class CrewTeammates implements Listener {

    public CrewTeammates() {
        new StateDependentListener(ArenaMode.AntiReplay, FightState.Running, this);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event.getBlockPlaced().getType() != Material.TNT) return;

        Cell cell = Cell.of(event.getBlockPlaced().getLocation());
        CrewAI.crewOf(event.getPlayer()).ifPresent(crew -> crew.getStations().forEach(station -> station.loadedByPlayer(cell, Bukkit.getCurrentTick())));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getBlock().getType() != Material.TNT) return;

        Cell cell = Cell.of(event.getBlock().getLocation());
        CrewAI.crewOf(event.getPlayer()).ifPresent(crew -> crew.getStations().forEach(station -> station.unloadedByPlayer(cell)));
    }

    /**
     * Some of the blocks are already removed by later listeners.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onExplode(EntityExplodeEvent event) {
        CrewAI.crews().forEach(crew -> crew.getRepairs().exploded(event.blockList()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(EntitySpawnEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed)) return;

        Cell cell = Cell.of(event.getLocation());
        CrewAI.crews().forEach(crew -> crew.ignited(cell, Bukkit.getCurrentTick()));
    }
}
