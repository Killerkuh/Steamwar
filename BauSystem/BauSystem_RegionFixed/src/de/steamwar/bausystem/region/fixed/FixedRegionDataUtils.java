/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.bausystem.region.fixed;

import de.steamwar.bausystem.region.RegionData;
import de.steamwar.bausystem.region.flags.Flag;
import de.steamwar.bausystem.worlddata.WorldData;
import de.steamwar.sql.SchematicNode;
import lombok.NonNull;
import lombok.experimental.UtilityClass;

@UtilityClass
public class FixedRegionDataUtils {

    private static final String TESTBLOCK_SCHEMATIC = "testblockSchematic";

    public void saveRegionData(@NonNull WorldData.RegionEntry entry, @NonNull RegionData regionData) {
        entry.getFlags().clear();
        regionData.getBackedMap().forEach((flag, value) -> {
            if (value == null || !regionData.has((Flag) flag).isWritable()) return;
            entry.getFlags().put(flag.name(), value.name());
        });
        SchematicNode testblock = regionData.getTestblockSchematic();
        entry.setTestblockSchematic(testblock == null ? null : testblock.getId());
        WorldData.STORE.save();
    }

    /**
     * Called by the constructor of {@link RegionData}, so the region does not reference the regionData yet.
     */
    public void loadRegionData(@NonNull WorldData.RegionEntry entry, @NonNull RegionData regionData) {
        for (final Flag flag : Flag.getFlags()) {
            if (!regionData.has(flag).isWritable()) continue;
            try {
                regionData.getBackedMap().put(flag, flag.valueOfValue(entry.getFlags().get(flag.name())));
            } catch (Exception e) {
                regionData.getBackedMap().put(flag, (Flag.Value<?>) flag.getDefaultValue());
            }
        }
        Integer testblock = entry.getTestblockSchematic();
        regionData.getBackedProperties().forEach(property -> {
            if (!property.field.equals(TESTBLOCK_SCHEMATIC)) return;
            property.set(testblock == null ? null : property.loader.apply(testblock));
        });
    }
}
