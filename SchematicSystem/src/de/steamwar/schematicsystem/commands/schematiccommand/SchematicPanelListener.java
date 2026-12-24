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

package de.steamwar.schematicsystem.commands.schematiccommand;

import de.steamwar.core.SWPlayer;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedTimer;
import de.steamwar.schematicsystem.SchematicSystem;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;

@Linked
public class SchematicPanelListener implements Listener {

    @LinkedTimer(delay = 1, period = 1, unit = LinkedTimer.Unit.SECONDS)
    private void closeLeftPanels() {
        SWPlayer.allWithSingleComponent(SchematicPanel.class)
                .filter(entry -> entry.getComponent().isTooFarAway())
                .toList()
                .forEach(entry -> entry.getSwPlayer().removeComponent(SchematicPanel.class));
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        SWPlayer.of((Player) event.getPlayer()).getComponent(SchematicPanel.class).ifPresent(panel ->
                // The buttons of an inventory change the schematic after closing it
                Bukkit.getScheduler().runTask(SchematicSystem.getInstance(), panel::refreshAfterManaging));
    }
}
