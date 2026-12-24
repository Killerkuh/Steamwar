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

/**
 * Finds the cannons of one team from its TNT. Use a new instance for every fight or self-check. All positions passed in
 * are world positions, the results are relative to the schematic.
 *
 * Every event costs constant time, only [sightings] evaluates what was collected.
 *
 * @param ownRegion region in which TNT of this team is ignited, including the extension
 * @param projectileZone TNT exploding in here is a projectile, see [CannonDetector.projectileZone]
 */
class CannonDetector @JvmOverloads constructor(
    private val frame: SchematicFrame,
    private val ownRegion: Box,
    private val projectileZone: Box,
    private val settings: CannonSettings = CannonSettings()
) {

    private class Ignition(val point: BlockPosition, val tick: Long)

    private val flying = HashMap<Int, Ignition>()
    private val projectiles = mutableListOf<Ignition>()
    private val inputs = LinkedHashSet<Pair<BlockPosition, Long>>()

    /**
     * @param ignitedByExplosion TNT blocks blown up by a bounced projectile or an enemy hit are no cannon. Minecraft
     * shortens their fuse before spawning them, so this is true if the fuse is below 80 ticks in the spawn event.
     */
    fun tntSpawned(entityId: Int, position: BlockPosition, tick: Long, ignitedByExplosion: Boolean) {
        if (ignitedByExplosion || position !in ownRegion) return
        flying[entityId] = Ignition(frame.toRelative(position), tick)
    }

    fun tntExploded(entityId: Int, position: BlockPosition) {
        val ignition = flying.remove(entityId) ?: return
        if (position in projectileZone) projectiles += ignition
    }

    /** A player of the team loaded TNT or used a button, lever or similar. Without these every cannon looks automatic. */
    fun playerInput(position: BlockPosition, tick: Long) {
        if (position in ownRegion) inputs += frame.toRelative(position) to tick
    }

    /** All cannons seen so far. TNT still flying is not included, so call this once the last shot has exploded. */
    fun sightings(): List<CannonSighting> {
        val clusters = projectiles.mapTo(LinkedHashSet()) { it.point }
            .groupConnected { a, b -> a.distance(b) <= settings.cannonDistance }
        if (clusters.isEmpty()) return emptyList()

        val clusterOfPoint = clusters.flatMap { cluster -> cluster.map { it to cluster } }.toMap()
        val projectilesOfCluster = projectiles.groupBy { clusterOfPoint.getValue(it.point) }
        val inputsOfCluster = inputs.groupBy({ (position, _) -> nearestCluster(position, clusters) }, { it.second })

        return clusters.map { cluster ->
            val shots = shots(projectilesOfCluster.getValue(cluster))
            val bursts = bursts(shots, inputsOfCluster[cluster].orEmpty().sorted())
            CannonSighting(measure(cluster, shots, bursts), bursts)
        }
    }

    private fun nearestCluster(position: BlockPosition, clusters: List<Set<BlockPosition>>) = clusters
        .map { it to it.distance(listOf(position)) }
        .filter { (_, distance) -> distance <= settings.inputDistance }
        .minByOrNull { (_, distance) -> distance }
        ?.first

    private fun shots(projectiles: List<Ignition>): List<Shot> {
        val shots = mutableListOf<Shot>()
        for (tick in projectiles.map { it.tick }.sorted()) {
            val current = shots.lastOrNull()
            if (current != null && tick - current.firstTick <= settings.shotWindowTicks) {
                shots[shots.lastIndex] = Shot(current.firstTick, tick, current.projectiles + 1)
            } else {
                shots += Shot(tick, tick, 1)
            }
        }
        return shots
    }

    private fun bursts(shots: List<Shot>, inputTicks: List<Long>): List<Burst> {
        val bursts = mutableListOf(mutableListOf(shots.first()))
        var nextInput = 0
        for ((previous, shot) in shots.zipWithNext()) {
            while (nextInput < inputTicks.size && inputTicks[nextInput] <= previous.firstTick) nextInput++
            if (nextInput < inputTicks.size && inputTicks[nextInput] <= shot.firstTick) {
                bursts += mutableListOf(shot)
            } else {
                bursts.last() += shot
            }
        }
        return bursts.map { Burst(it, it.size > settings.maxManualShots) }
    }

    private fun measure(ignitionPoints: Set<BlockPosition>, shots: List<Shot>, bursts: List<Burst>) = Cannon(
        ignitionPoints,
        shots.size,
        shots.maxOf { it.projectiles },
        bursts.maxOf { it.shots.size },
        bursts.any { it.automatic },
        bursts.filter { it.automatic }.minOfOrNull { burst -> burst.shots.zipWithNext { a, b -> b.ticksSince(a) }.min() }
    )

    companion object {

        /**
         * Everything beyond the enemy side of the own region. Under the MiniWarGear rules TNT is a projectile once it
         * leaves the own half, so the neutral blocks between the ships count like the enemy half.
         *
         * @param ownRegion region of the team including the extension
         */
        @JvmStatic
        fun projectileZone(ownRegion: Box, toEnemy: Direction): Box {
            val everywhere = Box(Int.MIN_VALUE, Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
            return when (toEnemy) {
                Direction.NORTH -> everywhere.copy(maxZ = ownRegion.minZ)
                Direction.SOUTH -> everywhere.copy(minZ = ownRegion.maxZ)
                Direction.WEST -> everywhere.copy(maxX = ownRegion.minX)
                Direction.EAST -> everywhere.copy(minX = ownRegion.maxX)
            }
        }
    }
}
