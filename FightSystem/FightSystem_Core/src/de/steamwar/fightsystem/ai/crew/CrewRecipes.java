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

import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.sql.NodeData;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SchematicType;
import lombok.experimental.UtilityClass;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

/**
 * The {@link CrewRecipe}s from {@code crews/<schematic id>} fitting to the current game mode.
 */
@UtilityClass
public class CrewRecipes {

    private final Map<Integer, CrewRecipe> recipes = load();

    public boolean isEmpty() {
        return recipes.isEmpty();
    }

    public CrewRecipe get(int schematicId) {
        return recipes.get(schematicId);
    }

    public SchematicNode randomSchematic() {
        List<Integer> ids = new ArrayList<>(recipes.keySet());
        return SchematicNode.getSchematicNode(ids.get(new Random().nextInt(ids.size())));
    }

    private Map<Integer, CrewRecipe> load() {
        Map<Integer, CrewRecipe> loaded = new HashMap<>();
        File[] directories = new File(FightSystem.getPlugin().getDataFolder(), "crews").listFiles((parent, name) -> name.matches("\\d{1,9}"));
        if (directories == null) return loaded;

        for (File directory : directories) {
            int id = Integer.parseInt(directory.getName());
            SchematicNode schematic = SchematicNode.getSchematicNode(id);
            if (schematic == null || schematic.isDir() || !isPlayable(schematic.getSchemtype())) continue;

            try {
                CrewRecipe recipe = CrewRecipe.read(directory.toPath());
                if (recipe.disabled()) {
                    FightSystem.getPlugin().getLogger().info(() -> "Crew recipe " + id + " is disabled");
                    continue;
                }
                int revision = NodeData.getRevisions(schematic);
                if (recipe.revision() == revision) {
                    loaded.put(id, recipe);
                } else {
                    FightSystem.getPlugin().getLogger().log(Level.WARNING, () -> "Crew recipe " + id + " is for revision " + recipe.revision() + " but the schematic is at " + revision);
                }
            } catch (IOException | IllegalArgumentException e) {
                FightSystem.getPlugin().getLogger().log(Level.WARNING, e, () -> "Could not load crew recipe " + id);
            }
        }
        return loaded;
    }

    private boolean isPlayable(SchematicType type) {
        return type.equals(Config.GameModeConfig.Schematic.Type) || Config.GameModeConfig.Schematic.SubTypes.contains(type);
    }
}
