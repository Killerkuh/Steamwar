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

package de.steamwar.visibility;

import de.steamwar.hullhider.HullRegion;
import org.bukkit.Bukkit;

import java.util.logging.Level;

/**
 * Available {@link VisibilitySolver} backends ({@code Techhider.Solver} config).
 */
public enum SolverType {
    /** 26-direction ray flood ({@link RaySolver}). */
    RAYS("Hull") {
        @Override
        public VisibilitySolver create(HullRegion region, boolean groundVisible) {
            return new RaySolver(region, groundVisible);
        }
    },
    /** Native {@code voxelvis} solver ({@link VoxelVisSolver}), falls back to {@link #RAYS} if unavailable. */
    VOXELVIS("VoxelVis") {
        @Override
        public VisibilitySolver create(HullRegion region, boolean groundVisible) {
            if (!VoxelVisSolver.isAvailable()) return RAYS.create(region, groundVisible);

            try {
                return new VoxelVisSolver(region, groundVisible);
            } catch (RuntimeException | LinkageError e) {
                // E.g. a region too large for the library, or a library build that does not match this class
                Bukkit.getLogger().log(Level.WARNING, e, () -> "[Visibility] VoxelVis cannot solve " + region + ", using " + RAYS.configName + " instead");
                return RAYS.create(region, groundVisible);
            }
        }
    };

    private final String configName;

    SolverType(String configName) {
        this.configName = configName;
    }

    /**
     * @param groundVisible whether rays may enter through the bottom face
     */
    public abstract VisibilitySolver create(HullRegion region, boolean groundVisible);

    public String getConfigName() {
        return configName;
    }

    /**
     * Case-insensitive lookup by {@code Techhider.Solver} name; falls back to {@link #RAYS}.
     */
    public static SolverType of(String configName) {
        for (SolverType type : values()) {
            if (type.configName.equalsIgnoreCase(configName)) return type;
        }

        Bukkit.getLogger().log(Level.WARNING, () -> "[Visibility] Unknown Techhider.Solver '" + configName + "', using " + RAYS.configName);
        return RAYS;
    }
}
