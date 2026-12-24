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

package de.steamwar.fightsystem.highlight;

import com.comphenix.tinyprotocol.TinyProtocol;
import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntityServer;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * An invisible display the clients look through. Displays interpolate their movement, so the camera moves smoothly.
 */
public class HighlightCamera extends RBlockDisplay {

    private static final int INTERPOLATION_TICKS = 3;

    public HighlightCamera(REntityServer server, Location location) {
        super(server, location);
        setInterpolationDuration(INTERPOLATION_TICKS);
        setViewRange(HighlightShow.VIEW_RANGE);
    }

    public void look(Vector position, Vector target) {
        if (getInterpolationDuration() != INTERPOLATION_TICKS) setInterpolationDuration(INTERPOLATION_TICKS);
        send(position, target);
    }

    /**
     * Without interpolation, otherwise the clients would fly through everything in between.
     */
    public void cut(Vector position, Vector target) {
        setInterpolationDuration(0);
        send(position, target);
    }

    /**
     * Does not use {@link #move(Location)}, as its rotation is too coarse for a smooth camera.
     */
    private void send(Vector position, Vector target) {
        Location location = position.toLocation(null).setDirection(target.clone().subtract(position));
        x = position.getX();
        y = position.getY();
        z = position.getZ();
        PositionMoveRotation movement = new PositionMoveRotation(new Vec3(x, y, z), Vec3.ZERO, location.getYaw(), location.getPitch());
        updatePacketSink.accept(new ClientboundEntityPositionSyncPacket(entityId, movement, false));
    }

    public void attach(Player player) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeVarInt(entityId);
        TinyProtocol.instance.sendPacket(player, ClientboundSetCameraPacket.STREAM_CODEC.decode(buffer));
    }

    public static void detach(Player player) {
        TinyProtocol.instance.sendPacket(player, new ClientboundSetCameraPacket(((CraftPlayer) player).getHandle()));
    }
}
