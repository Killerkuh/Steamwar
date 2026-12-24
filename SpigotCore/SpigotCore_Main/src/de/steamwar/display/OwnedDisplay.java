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

package de.steamwar.display;

import de.steamwar.entity.REntityServer;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Something made of display entities that everybody in its world or only the owner sees until it is closed or its owner leaves.
 * Only for the main thread.
 */
abstract class OwnedDisplay {

    private static final Set<OwnedDisplay> open = new HashSet<>();

    final Player owner;
    private final World world;
    private final boolean onlyForOwner;
    private REntityServer server = null;

    OwnedDisplay(Player owner, World world, boolean onlyForOwner) {
        this.owner = owner;
        this.world = Objects.requireNonNull(world, "The location of a display needs a world");
        this.onlyForOwner = onlyForOwner;
    }

    /**
     * Shows the created entities instead of the current ones. Players are added after all entities are set up,
     * so they get every entity with a single update.
     */
    void show(Consumer<REntityServer> createEntities) {
        // The owner may have left while the display was prepared, so nothing would close it anymore
        if (!owner.isConnected()) return;

        REntityServer newServer = new REntityServer();
        try {
            createEntities.accept(newServer);
        } catch (RuntimeException e) {
            newServer.close();
            throw e;
        }

        REntityServer previous = server;
        server = newServer;
        world.getPlayers().stream().filter(this::isVisibleFor).forEach(server::addPlayer);
        open.add(this);
        if (previous != null) previous.close();
    }

    private boolean isVisibleFor(Player player) {
        return world.equals(player.getWorld()) && (!onlyForOwner || owner.equals(player));
    }

    boolean isOpen() {
        return open.contains(this);
    }

    public void close() {
        if (open.remove(this)) server.close();
    }

    abstract void tick();

    static void tickAll() {
        open.forEach(OwnedDisplay::tick);
    }

    /**
     * Has to be called whenever a player enters a world or respawns, as the client may forget all entities then.
     */
    static void updateWorld(Player player) {
        open.forEach(display -> {
            display.server.removePlayer(player);
            if (display.isVisibleFor(player)) display.server.addPlayer(player);
        });
    }

    static void closeAllOf(Player owner) {
        open.stream().filter(display -> display.owner.equals(owner)).toList().forEach(OwnedDisplay::close);
    }
}
