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

package de.steamwar.overlay

import de.steamwar.detection.CannonStorage
import de.steamwar.detection.ElementStorage
import de.steamwar.detection.IndexedCannon
import de.steamwar.detection.SchematicElements
import de.steamwar.sql.SchematicNode
import de.steamwar.sql.SchematicViolation
import kotlin.math.abs

/** What the overlay can show of a schematic. */
sealed interface OverlayContent {

    /** Why there is nothing to show */
    enum class Missing : OverlayContent {
        /** The version was neither self checked nor seen in a monitored fight */
        INDEX,
        VERSION,
        SCHEMATIC,
    }

    /**
     * Everything known about one version of a schematic, relative to the schematic.
     *
     * @param cannons by the id of their row in the `SchematicIndex`
     */
    data class Index(
        val cannons: Map<Int, IndexedCannon>,
        val elements: SchematicElements,
        val exceededLimits: List<ExceededLimit>,
    ) : OverlayContent {

        internal val isEmpty
            get() = cannons.isEmpty() && exceededLimits.isEmpty() &&
                    elements.run { lights.isEmpty() && shields.isEmpty() && bridge == null && lookout == null }
    }

    companion object {

        /**
         * Accesses the database, so it must not run on the main thread.
         *
         * @param version the revision of the `NodeData`
         * @param fight only shows the limits exceeded in this fight, null for those of all fights
         */
        @JvmStatic
        fun load(node: SchematicNode, version: Int, fight: Int?): OverlayContent {
            val violations = SchematicViolation.get(node, version).filter { fight == null || it.fight == fight }
            val index = Index(CannonStorage.loadById(node, version), ElementStorage.load(node, version), worst(violations))
            return if (index.isEmpty) Missing.INDEX else index
        }

        /** The same limit is stored again in every fight */
        private fun worst(violations: List<SchematicViolation>) = violations.groupBy { it.cannon to it.kind }.values.map { same ->
            val worst = same.maxBy { abs(it.measured - it.limit) }
            ExceededLimit(worst.kind, worst.cannon, worst.measured, worst.limit)
        }
    }
}

/** @param cannon the key of [OverlayContent.Index.cannons], null if the limit is not about a single cannon */
data class ExceededLimit(val kind: SchematicViolation.Kind, val cannon: Int?, val measured: Int, val limit: Int)
