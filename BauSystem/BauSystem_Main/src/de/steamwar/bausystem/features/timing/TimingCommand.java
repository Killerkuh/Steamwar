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

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.SWUtils;
import de.steamwar.bausystem.features.timing.model.Measurement;
import de.steamwar.bausystem.utils.ItemUtils;
import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Arrays;

@Linked
public class TimingCommand extends SWCommand {

    private static final String WAND_TAG = "timing";

    public TimingCommand() {
        super("timing", "taktdiagramm");
        addDefaultHelpMessage("TIMING_HELP");
    }

    static boolean isWand(ItemStack item) {
        return ItemUtils.isItem(item, WAND_TAG);
    }

    @Register(value = "wand", description = "TIMING_HELP_WAND")
    public void wand(@Validator Player player) {
        ItemStack wand = new ItemStack(Material.CLOCK);
        ItemMeta meta = wand.getItemMeta();
        meta.setDisplayName(BauSystem.MESSAGE.parse("TIMING_WAND_NAME", player));
        meta.setLore(Arrays.asList(
                BauSystem.MESSAGE.parse("TIMING_WAND_LORE_1", player),
                BauSystem.MESSAGE.parse("TIMING_WAND_LORE_2", player),
                BauSystem.MESSAGE.parse("TIMING_WAND_LORE_3", player)
        ));
        wand.setItemMeta(meta);
        ItemUtils.setItem(wand, WAND_TAG);
        SWUtils.giveItemToPlayer(player, wand);
    }

    @Register(value = "diagram", description = "TIMING_HELP_DIAGRAM")
    public void diagram(@Validator Player player) {
        TimingRegion timing = getMeasured(player);
        if (timing == null) return;
        TimingView view = TimingView.show(player, timing);
        if (view.isDiagramOpen()) {
            view.closeDiagram();
        } else {
            view.openDiagram();
        }
    }

    @Register(value = "reference", description = "TIMING_HELP_REFERENCE")
    public void reference(@Validator Player player) {
        TimingRegion timing = getMeasured(player);
        if (timing == null) return;
        Measurement measurement = timing.getMeasurement();
        if (timing.getReference() == measurement) {
            timing.setReference(null);
            BauSystem.MESSAGE.send("TIMING_REFERENCE_REMOVED", player);
        } else {
            timing.setReference(measurement);
            BauSystem.MESSAGE.send("TIMING_REFERENCE_SET", player);
        }
        TimingManager.instance.updateViews(timing);
    }

    @Register(value = "toggle", description = "TIMING_HELP_TOGGLE")
    public void toggle(@Validator Player player) {
        if (TimingView.get(player).isPresent()) {
            TimingView.hide(player);
            return;
        }
        TimingManager.instance.get(player).ifPresentOrElse(
                timing -> TimingView.show(player, timing),
                () -> BauSystem.MESSAGE.send("TIMING_NO_PROBES", player)
        );
    }

    @Register(value = "clear", description = "TIMING_HELP_CLEAR")
    public void clear(@Validator Player player) {
        BauSystem.MESSAGE.send(TimingManager.instance.clear(player) ? "TIMING_CLEARED" : "TIMING_NO_PROBES", player);
    }

    /**
     * Tells the player what is missing if nothing was measured in their region yet.
     */
    private TimingRegion getMeasured(Player player) {
        TimingRegion timing = TimingManager.instance.get(player).orElse(null);
        if (timing == null) {
            BauSystem.MESSAGE.send("TIMING_NO_PROBES", player);
            return null;
        }
        if (timing.getMeasurement() == null) {
            BauSystem.MESSAGE.send("TIMING_NO_MEASUREMENT", player);
            return null;
        }
        return timing;
    }
}
