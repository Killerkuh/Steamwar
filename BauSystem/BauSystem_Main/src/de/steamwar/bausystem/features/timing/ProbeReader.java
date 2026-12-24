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

import de.steamwar.bausystem.features.timing.model.Reading;
import lombok.experimental.UtilityClass;
import org.bukkit.block.Block;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Comparator;
import org.bukkit.block.data.type.Repeater;

@UtilityClass
class ProbeReader {

    Reading read(Block block) {
        BlockData data = block.getBlockData();
        return new Reading(data.getMaterial(), state(data));
    }

    /**
     * Leaves out what players change while building: the delay of repeaters, the mode of comparators and the connections of redstone dust.
     */
    private Object state(BlockData data) {
        if (data instanceof Repeater repeater) return repeater.isPowered();
        if (data instanceof Comparator comparator) return comparator.isPowered();
        if (data instanceof AnaloguePowerable powerable) return powerable.getPower();
        return data;
    }
}
