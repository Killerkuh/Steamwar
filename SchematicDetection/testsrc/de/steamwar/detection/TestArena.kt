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

/** MiniWarGear sized arena with the enemy to the south, or to the north for the rotated team. */
class TestArena(rotated: Boolean = false) {

    val dimensions = if (rotated) Box(0, 0, 100, 37, 26, 122) else Box(0, 0, 0, 37, 26, 22)
    val ownRegion = if (rotated) Box(-7, 0, 93, 44, 33, 129) else Box(-7, 0, -7, 44, 33, 29)
    private val enemyHalf = if (rotated) Box(-7, 0, -7, 44, 33, 61) else Box(-7, 0, 61, 44, 33, 129)

    val frame = SchematicFrame(dimensions, rotated, if (rotated) Direction.NORTH else Direction.SOUTH)
    val detector = CannonDetector(frame, ownRegion, CannonDetector.projectileZone(ownRegion, frame.toEnemy))

    private val hit = BlockPosition(18, 10, (enemyHalf.minZ + enemyHalf.maxZ) / 2)
    private var nextEntityId = 0

    /** Spawns a TNT at the relative position that explodes at the world position. */
    fun tnt(tick: Long, ignition: BlockPosition, explosion: BlockPosition = hit, ignitedByExplosion: Boolean = false) {
        val entityId = nextEntityId++
        detector.tntSpawned(entityId, frame.toWorld(ignition), tick, ignitedByExplosion)
        detector.tntExploded(entityId, explosion)
    }

    /** Fires projectiles together with propellant that explodes where it was ignited. */
    fun shot(tick: Long, cannon: BlockPosition, projectiles: Int = 8) {
        repeat(projectiles) { tnt(tick + it % 3, cannon.copy(y = cannon.y + it % 2)) }
        val propellant = cannon.copy(z = cannon.z - 1)
        repeat(12) { tnt(tick, propellant, frame.toWorld(propellant)) }
    }

    fun load(tick: Long, cannon: BlockPosition) = detector.playerInput(frame.toWorld(cannon), tick)

    fun manualShot(tick: Long, cannon: BlockPosition, projectiles: Int = 8) {
        load(tick - 20, cannon)
        shot(tick, cannon, projectiles)
    }
}

/** Blocks not listed are air. */
class TestBlocks : BlockView {

    val solid = HashSet<BlockPosition>()
    val lights = HashSet<BlockPosition>()

    override fun isLightSource(position: BlockPosition) = position in lights

    override fun isTransparent(position: BlockPosition) = position !in solid && position !in lights
}
