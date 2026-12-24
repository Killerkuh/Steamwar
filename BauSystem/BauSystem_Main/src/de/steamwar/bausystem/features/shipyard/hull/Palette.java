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

package de.steamwar.bausystem.features.shipyard.hull;

import org.bukkit.Material;

/**
 * Only consists of blocks with a low blast resistance, as they end up in the design of a schematic.
 * New palettes have to be appended, the ordinal is part of the {@link Blueprint} code.
 */
public enum Palette {
    NAVY(Material.LIGHT_GRAY_CONCRETE, Material.GRAY_CONCRETE, Material.RED_TERRACOTTA, Material.SPRUCE_PLANKS, Material.WHITE_CONCRETE, Material.LIGHT_BLUE_STAINED_GLASS, Material.BLACK_CONCRETE, Material.SEA_LANTERN),
    ARCTIC(Material.WHITE_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.BLUE_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.WHITE_TERRACOTTA, Material.CYAN_STAINED_GLASS, Material.GRAY_CONCRETE, Material.SEA_LANTERN),
    DESERT(Material.WHITE_TERRACOTTA, Material.BROWN_TERRACOTTA, Material.TERRACOTTA, Material.BIRCH_PLANKS, Material.YELLOW_TERRACOTTA, Material.ORANGE_STAINED_GLASS, Material.BROWN_CONCRETE, Material.OCHRE_FROGLIGHT),
    JUNGLE(Material.GREEN_TERRACOTTA, Material.GREEN_CONCRETE, Material.BROWN_TERRACOTTA, Material.JUNGLE_PLANKS, Material.LIME_TERRACOTTA, Material.LIME_STAINED_GLASS, Material.BLACK_TERRACOTTA, Material.VERDANT_FROGLIGHT),
    INFERNO(Material.BLACK_CONCRETE, Material.RED_CONCRETE, Material.RED_NETHER_BRICKS, Material.CRIMSON_PLANKS, Material.GRAY_CONCRETE, Material.ORANGE_STAINED_GLASS, Material.ORANGE_CONCRETE, Material.SHROOMLIGHT),
    ROYAL(Material.BLUE_CONCRETE, Material.YELLOW_CONCRETE, Material.BLUE_TERRACOTTA, Material.DARK_OAK_PLANKS, Material.WHITE_CONCRETE, Material.YELLOW_STAINED_GLASS, Material.ORANGE_TERRACOTTA, Material.OCHRE_FROGLIGHT),
    PIRATE(Material.DARK_OAK_PLANKS, Material.BLACK_CONCRETE, Material.BROWN_TERRACOTTA, Material.OAK_PLANKS, Material.SPRUCE_PLANKS, Material.YELLOW_STAINED_GLASS, Material.RED_CONCRETE, Material.OCHRE_FROGLIGHT),
    NEON(Material.BLACK_CONCRETE, Material.CYAN_CONCRETE, Material.PURPLE_CONCRETE, Material.GRAY_CONCRETE, Material.CYAN_TERRACOTTA, Material.MAGENTA_STAINED_GLASS, Material.MAGENTA_CONCRETE, Material.PEARLESCENT_FROGLIGHT),
    SUNSET(Material.ORANGE_CONCRETE, Material.MAGENTA_CONCRETE, Material.PURPLE_CONCRETE, Material.ACACIA_PLANKS, Material.YELLOW_CONCRETE, Material.PINK_STAINED_GLASS, Material.PURPLE_TERRACOTTA, Material.PEARLESCENT_FROGLIGHT),
    TOXIC(Material.GRAY_CONCRETE, Material.LIME_CONCRETE, Material.GREEN_CONCRETE, Material.WARPED_PLANKS, Material.LIGHT_GRAY_CONCRETE, Material.LIME_STAINED_GLASS, Material.YELLOW_CONCRETE, Material.VERDANT_FROGLIGHT),
    CANDY(Material.PINK_CONCRETE, Material.WHITE_CONCRETE, Material.MAGENTA_CONCRETE, Material.CHERRY_PLANKS, Material.LIGHT_BLUE_CONCRETE, Material.PINK_STAINED_GLASS, Material.PURPLE_CONCRETE, Material.PEARLESCENT_FROGLIGHT),
    GHOST(Material.GRAY_TERRACOTTA, Material.CYAN_TERRACOTTA, Material.BLACK_TERRACOTTA, Material.PALE_OAK_PLANKS, Material.LIGHT_GRAY_TERRACOTTA, Material.GREEN_STAINED_GLASS, Material.BLACK_CONCRETE, Material.VERDANT_FROGLIGHT);

    private final Material[] materials;

    Palette(Material hull, Material accent, Material keel, Material deck, Material structure, Material glass, Material detail, Material light) {
        this.materials = new Material[]{Material.AIR, hull, accent, keel, deck, structure, glass, detail, light};
    }

    public Material material(HullPart part) {
        return materials[part.ordinal()];
    }
}
