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

package de.steamwar.core.mixin;

import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Redirect;
import de.steamwar.mixin.Self;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.bukkit.craftbukkit.util.CraftVector;
import org.bukkit.util.Vector;

@Mixin(ServerExplosion.class)
public abstract class ServerExplosionMixin {

    /**
     * Paper only calls {@link EntityKnockbackEvent} for living entities pushed by an explosion. This calls it for all
     * other entities (TNT, falling blocks, items, projectiles, ...) as well, with {@link EntityKnockbackEvent.Cause#EXPLOSION}.
     * If the explosion has a source entity (TNT, creeper, wind charge, ...), it is an
     * {@link EntityPushedByEntityAttackEvent} with that entity as {@link EntityPushedByEntityAttackEvent#getPushedBy()}.
     */
    @Redirect.Call(method = "hurtEntities", owner = Entity.class, name = "pushFromExplosion", since = "f7702dfc")
    private static void steamwar$push(Entity entity, Vec3 knockback, @Self ServerExplosion explosion) {
        // Paper already called the event for living entities, explosions push lots of TNT: skip it if nobody listens
        if (entity instanceof LivingEntity || EntityKnockbackEvent.getHandlerList().getRegisteredListeners().length == 0) {
            entity.pushFromExplosion(knockback);
            return;
        }

        Entity source = explosion.getDirectSourceEntity();
        Vector vector = CraftVector.toBukkit(knockback);
        EntityKnockbackEvent event = source == null
                ? new EntityKnockbackEvent(entity.getBukkitEntity(), EntityKnockbackEvent.Cause.EXPLOSION, vector)
                : new EntityPushedByEntityAttackEvent(entity.getBukkitEntity(), EntityKnockbackEvent.Cause.EXPLOSION, source.getBukkitEntity(), vector);
        if (event.callEvent()) entity.pushFromExplosion(CraftVector.toVec3(event.getKnockback()));
    }

    /**
     * Paper calculates the points of an entity it checks for exposure with {@link Math#fma(double, double, double)}.
     * With CRIU support enabled OpenJ9 does not compile that to a CPU instruction and calculates it with BigDecimal,
     * more than 100 times slower than this. The result has to stay exactly the same: {@code a * b + c} rounds twice, that
     * can move a point across a block border and change the exposure and thereby TNT cannons.
     * <p>
     * Algorithm: Boldo and Melquiond, "Emulation of a FMA and correctly rounded sums: proved algorithms using rounding
     * to odd" (2008). Infinite values, overflow, underflow and the sign of a zero result are not handled like fma does,
     * coordinates do not need that.
     */
    @Redirect.Call(method = "getSeenFraction", owner = Math.class, name = "fma", since = "9bac8efe")
    private static double steamwar$fma(double a, double b, double c) {
        // product + productError == a * b
        double product = a * b;
        double scaled = a * 0x8000001p0;
        double aHigh = scaled - (scaled - a);
        double aLow = a - aHigh;
        scaled = b * 0x8000001p0;
        double bHigh = scaled - (scaled - b);
        double bLow = b - bHigh;
        double productError = aHigh * bHigh - product + aHigh * bLow + aLow * bHigh + aLow * bLow;

        // low + lowError == c + productError
        double low = c + productError;
        double part = low - c;
        double lowError = (c - (low - part)) + (productError - part);

        // high + highError == product + low
        double high = product + low;
        part = high - product;
        double highError = (product - (high - part)) + (low - part);

        // rest + restError == highError + lowError
        double rest = highError + lowError;
        part = rest - highError;
        double restError = (highError - (rest - part)) + (lowError - part);

        // Round an inexact rest to the neighbour with an odd last bit, so the final sum rounds like the exact value
        if (restError != 0) {
            long bits = Double.doubleToRawLongBits(rest);
            if ((bits & 1) == 0) rest = Double.longBitsToDouble((restError > 0) == (rest > 0) ? bits + 1 : bits - 1);
        }
        return high + rest;
    }
}
