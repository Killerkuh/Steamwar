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

package de.steamwar.bausystem.features.slaves.laufbau.converter;

import de.steamwar.bausystem.config.ConfigConverter;
import de.steamwar.bausystem.features.slaves.laufbau.BlockBoundingBox;
import de.steamwar.bausystem.features.slaves.laufbau.LaufbauConfig;
import de.steamwar.bausystem.features.slaves.laufbau.LaufbauConfigV2;

import java.util.List;

/**
 * Block states can no longer be deactivated on their own, a material
 * is deactivated if at least one of its states was.
 */
@Deprecated
public class LaufbauConfigV2ToV3Converter implements ConfigConverter<LaufbauConfigV2, LaufbauConfig> {

    @Override
    public int version() {
        return LaufbauConfigV2.VERSION;
    }

    @Override
    public LaufbauConfig convert(LaufbauConfigV2 old) {
        LaufbauConfig config = new LaufbauConfig();
        old.getDeactivated().forEach(identifier -> {
            config.getDeactivated().addAll(getMaterials(identifier.split("\\[", 2)[0]));
        });
        return config;
    }

    /**
     * Only one material per shape is used now, see {@link BlockBoundingBox}. Blocks replaced by
     * another material with the same shape deactivate that one, it can depend on the Minecraft version.
     */
    private List<String> getMaterials(String name) {
        return switch (name) {
            case "GRASS_PATH" -> List.of("DIRT_PATH");
            case "BIG_DRIP_LEAF" -> List.of("BIG_DRIPLEAF");
            case "IRON_TRAPDOOR" -> List.of("COPPER_TRAPDOOR");
            case "PLAYER_HEAD" -> List.of("SKELETON_SKULL");
            case "CHAIN" -> List.of("CHAIN", "IRON_CHAIN");
            case "CHEST" -> List.of("CHEST", "COPPER_CHEST");
            default -> List.of(name);
        };
    }
}
