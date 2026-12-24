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

package de.steamwar.detection

import com.google.gson.Gson
import de.steamwar.sql.GameModeConfig
import de.steamwar.sql.SchematicIndex
import de.steamwar.sql.SchematicNode
import de.steamwar.sql.SchematicNodeTable
import de.steamwar.sql.internal.useDb
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select

/**
 * Keeps the [CannonIndex] of a schematic version in the `SchematicIndex` table, one row per cannon. The only class of
 * this module that needs the database.
 */
object CannonStorage {

    /** @param version the revision of the `NodeData` */
    @JvmStatic
    fun load(node: SchematicNode, version: Int): CannonIndex = useDb { toIndex(rows(node, version)) }

    /** @return the cannons by the id of their row */
    @JvmStatic
    fun loadById(node: SchematicNode, version: Int): Map<Int, IndexedCannon> = useDb {
        val rows = rows(node, version)
        rows.map { it.id.value }.zip(toIndex(rows).cannons).toMap()
    }

    /** @return the id of the row the [cannon] was recorded in, null if it was not recorded */
    @JvmStatic
    fun findId(node: SchematicNode, version: Int, cannon: Cannon): Int? = useDb {
        val rows = rows(node, version)
        rows.getOrNull(toIndex(rows).indexOf(cannon))?.id?.value
    }

    /**
     * Adds the cannons seen in one self-check, see [CannonIndex.record].
     *
     * @return the updated index
     */
    @JvmStatic
    fun recordSelfCheck(node: SchematicNode, version: Int, sightings: List<CannonSighting>): CannonIndex =
        record(node, version, sightings, DetectionSource.SELF_CHECK) { region, measurements ->
            SchematicIndex.createFromSelfCheck(node, version, SchematicIndex.Element.CANNON, region, measurements)
        }

    /**
     * Adds the cannons seen in one fight, see [CannonIndex.record]. Call it once per fight and version.
     *
     * @return the updated index
     */
    @JvmStatic
    fun recordFight(node: SchematicNode, version: Int, sightings: List<CannonSighting>, fight: Int): CannonIndex =
        record(node, version, sightings, DetectionSource.FIGHT) { region, measurements ->
            SchematicIndex.createFromFight(node, version, SchematicIndex.Element.CANNON, region, measurements, fight)
        }

    @JvmStatic
    fun limits(config: GameModeConfig.SelfCheckConfig.LimitsConfig) = CannonLimits(
        config.Cannons,
        config.AutoCannons,
        config.Projectiles,
        config.MainCannonProjectiles,
        config.AutoCannonMinShots,
        config.AutoCannonMinTicks
    )

    private fun record(
        node: SchematicNode,
        version: Int,
        sightings: List<CannonSighting>,
        source: DetectionSource,
        create: (SchematicIndex.Region, String) -> Unit
    ): CannonIndex = useDb {
        // Public schematics can be played on several servers at once, the lock keeps them from adding a cannon twice
        SchematicNodeTable.select(SchematicNodeTable.id).where { SchematicNodeTable.id eq node.id }.forUpdate().toList()

        val rows = rows(node, version)
        val known = toIndex(rows)
        val updated = known.record(sightings, source)
        updated.cannons.forEachIndexed { index, (cannon, sightings) ->
            val region = cannon.region()
            if (index >= rows.size) {
                create(region, cannon.toMeasurements())
            } else if (sightings > known.cannons[index].sightings) {
                SchematicIndex.addSighting(rows[index].id.value, region, cannon.toMeasurements())
            }
        }
        updated
    }

    /** In the order they were added, because [CannonIndex.record] keeps the position of known cannons. */
    private fun rows(node: SchematicNode, version: Int) = SchematicIndex.get(node, version)
        .filter { it.element == SchematicIndex.Element.CANNON }
        .sortedBy { it.id.value }

    private fun toIndex(rows: List<SchematicIndex>) =
        CannonIndex(rows.map { IndexedCannon(cannonFromMeasurements(it.measurements), it.sightings, it.fixed) })

    private fun Cannon.region() = SchematicIndex.Region(
        ignitionPoints.minOf { it.x },
        ignitionPoints.minOf { it.y },
        ignitionPoints.minOf { it.z },
        ignitionPoints.maxOf { it.x } + 1,
        ignitionPoints.maxOf { it.y } + 1,
        ignitionPoints.maxOf { it.z } + 1
    )
}

private val gson = Gson()

/** The property names of [Cannon] and [BlockPosition] are the stored format, renaming one makes old rows unreadable. */
internal fun Cannon.toMeasurements(): String = gson.toJson(this)

internal fun cannonFromMeasurements(measurements: String): Cannon = gson.fromJson(measurements, Cannon::class.java)
