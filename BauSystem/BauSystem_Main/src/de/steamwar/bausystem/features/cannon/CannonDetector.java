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

package de.steamwar.bausystem.features.cannon;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.features.cannon.depth.Depth;
import de.steamwar.bausystem.features.cannon.depth.DepthManager;
import de.steamwar.bausystem.region.Region;
import de.steamwar.linkage.Linked;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.util.Vector;

import java.util.*;

@Linked
public class CannonDetector implements Listener {

    private static final double RANGE = 8;
    // The search only finds hitboxes that overlap the box, TNT exactly RANGE above the explosion would merely touch it
    private static final double SEARCH_RANGE = RANGE + 0.1;

    private Map<TNTPrimed, Vector> velocities = new HashMap<>();
    private Map<TNTPrimed, Propulsions> propulsionOfProjectile = new HashMap<>();
    private final Propulsions noPropulsions = new Propulsions();

    @EventHandler(priority = EventPriority.LOW)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed)) {
            return;
        }

        TNTPrimed tnt = (TNTPrimed) event.getEntity();
        propulsionOfProjectile.remove(tnt);

        DepthManager.update(tnt, event.blockList());

        // This runs for every exploding TNT: only look at the entities around it, never at all TNT of the world
        Location explosion = event.getLocation();
        Collection<Entity> nearby = explosion.getWorld().getNearbyEntities(explosion, SEARCH_RANGE, SEARCH_RANGE, SEARCH_RANGE,
                entity -> entity instanceof TNTPrimed && entity != tnt && ((TNTPrimed) entity).getFuseTicks() > 1);

        boolean wasEmpty = velocities.isEmpty();
        Location location = explosion.clone();
        for (Entity entity : nearby) {
            if (entity.getLocation(location).distanceSquared(explosion) > RANGE * RANGE) continue;
            TNTPrimed tntPrimed = (TNTPrimed) entity;
            velocities.put(tntPrimed, tntPrimed.getVelocity());
            propulsionOfProjectile.compute(tntPrimed, (__, propulsions) -> (propulsions == null ? noPropulsions : propulsions).with(tnt));
        }

        if (!wasEmpty || velocities.isEmpty()) {
            return;
        }

        BauSystem.runTaskLater(BauSystem.getInstance(), () -> {
            Map<CannonKey, List<TNTPrimed>> grouped = new HashMap<>();
            velocities.forEach((tntPrimed, vector) -> {
                boolean xBiggest = Math.abs(vector.getX()) > Math.abs(vector.getZ());
                boolean zBiggest = Math.abs(vector.getZ()) > Math.abs(vector.getX());
                Vector vec = new Vector(xBiggest ? Math.signum(vector.getX()) : 0, Math.round(vector.getY() * 100), zBiggest ? Math.signum(vector.getZ()) : 0);
                grouped.computeIfAbsent(new CannonKey(propulsionOfProjectile.get(tntPrimed), vec), ignored -> new ArrayList<>()).add(tntPrimed);
            });
            grouped.forEach((cannonKey, tntPrimeds) -> {
                if (tntPrimeds.size() <= 5) return;
                Region region = Region.getRegion(tntPrimeds.get(0).getLocation());
                if (region.getType().isGlobal()) return;
                if (region.getTestblockArea().isEmpty()) return;
                Depth depth = new Depth(region);
                DepthManager.init(tntPrimeds, depth);
            });
            velocities.clear();
        }, 1);
    }

    /**
     * The explosions that pushed a projectile. Projectiles pushed by the same explosions share the same instance, so
     * neither storing nor comparing them depends on the number of explosions. Remembering the last explosion is enough
     * because explosions are handled one after another and every TNT only explodes once.
     */
    static final class Propulsions {

        private UUID lastAdded;
        private Propulsions withLastAdded;

        private Propulsions with(TNTPrimed tnt) {
            if (!tnt.getUniqueId().equals(lastAdded)) {
                lastAdded = tnt.getUniqueId();
                withLastAdded = new Propulsions();
            }
            return withLastAdded;
        }
    }
}
