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

import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.ai.AI;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.fightsystem.utils.DevWatchers;
import de.steamwar.linkage.Linked;
import net.md_5.bungee.api.ChatMessageType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.HashMap;
import java.util.Map;

/**
 * Those who look at what the bots do, see {@link CrewView}. That tells a lot about both machines, so it is only for watchers.
 */
@Linked
public class CrewViewers implements Listener {

    private static final int UPDATE_TICKS = 2;

    private static final Map<Player, CrewView> views = new HashMap<>();

    static CrewView get(Player player) {
        return views.get(player);
    }

    static CrewView open(Player player) {
        return views.computeIfAbsent(player, CrewView::new);
    }

    static void close(Player player) {
        CrewView view = views.remove(player);
        if (view != null) view.close();
    }

    static void toggle(Player player, CrewAI bot) {
        String message = open(player).toggle(bot) ? "CREW_VIEW_SELECTED" : "CREW_VIEW_DESELECTED";
        FightSystem.getMessage().sendPrefixless(message, player, ChatMessageType.ACTION_BAR, bot.getEntity().getName());
    }

    private static void update() {
        views.entrySet().removeIf(entry -> {
            if (DevWatchers.isWatching(entry.getKey())) return false;
            entry.getValue().close();
            return true;
        });
        views.values().forEach(view -> view.update(Bukkit.getCurrentTick()));
    }

    public CrewViewers() {
        if (!DevWatchers.ENABLED) return;

        new StateDependentListener(true, FightState.All, this);
        Bukkit.getScheduler().runTaskTimer(FightSystem.getPlugin(), CrewViewers::update, UPDATE_TICKS, UPDATE_TICKS);
    }

    // Clicks of spectators can already be cancelled
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !views.containsKey(event.getPlayer())) return;
        if (!(AI.getAI(event.getRightClicked().getUniqueId()) instanceof CrewAI bot)) return;

        event.setCancelled(true);
        toggle(event.getPlayer(), bot);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        close(event.getPlayer());
    }
}
