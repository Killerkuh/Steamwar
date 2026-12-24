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

package de.steamwar.core.worldedit;

import de.steamwar.core.PlayerVersion;
import de.steamwar.entity.CBox;
import de.steamwar.entity.CWireframe;
import de.steamwar.entity.REntityServer;
import org.bukkit.Location;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;

public class WorldEditRendererWrapper {
    public static final WorldEditRendererFallback fallback = new WorldEditRendererFallback();
    public static final WorldEditRendererWrapper impl = new WorldEditRendererWrapper();

    static void safeDraw(Player player, boolean scheduled, boolean clipboard, Vector pos1, Vector pos2) {
        if (PlayerVersion.isBedrock(player) || PlayerVersion.getVersion(player) < 20) {
            fallback.draw(player, scheduled, clipboard, pos1, pos2);
        } else {
            impl.draw(player, clipboard, pos1, pos2);
        }
    }

    private static final class Shape {

        private CWireframe lines;
        private CBox faces;

        private void hide() {
            if (lines != null) lines.hide(true);
            if (faces != null) faces.hide(true);
        }

        private void die() {
            if (lines != null) lines.die();
            if (faces != null) faces.die();
        }
    }

    private static final Map<Player, REntityServer> servers = new HashMap<>();
    private static final Map<Player, Shape> regions = new HashMap<>();
    private static final Map<Player, Shape> clipboards = new HashMap<>();

    private static Map<Player, Shape> shapes(boolean clipboard) {
        return clipboard ? clipboards : regions;
    }

    public void draw(Player player, boolean clipboard, Vector pos1, Vector pos2) {
        WorldEditRendererCUIEditor.Type type = clipboard ? WorldEditRendererCUIEditor.Type.CLIPBOARD : WorldEditRendererCUIEditor.Type.SELECTION;
        REntityServer server = servers.computeIfAbsent(player, __ -> {
            REntityServer entityServer = new REntityServer();
            entityServer.addPlayer(player);
            return entityServer;
        });
        Shape shape = shapes(clipboard).computeIfAbsent(player, __ -> new Shape());
        BlockData block = type.getMaterial(player).createBlockData();
        Location location1 = pos1.toLocation(player.getWorld());
        Location location2 = pos2.toLocation(player.getWorld());

        if (type.hasLines(player)) {
            if (shape.lines == null) shape.lines = new CWireframe(server);
            shape.lines.setPos1And2(location1, location2);
            shape.lines.setWidth(type.getWidth(player).width);
            shape.lines.setBlock(block);
            shape.lines.hide(false);
        } else if (shape.lines != null) {
            shape.lines.hide(true);
        }

        if (type.hasFaces(player)) {
            if (shape.faces == null) shape.faces = new CBox(server);
            shape.faces.setColor(block.getMapColor().setAlpha(type.getOpacity(player).alpha()));
            shape.faces.setPos1And2(location1, location2);
            shape.faces.hide(false);
        } else if (shape.faces != null) {
            shape.faces.hide(true);
        }
    }

    public void tick(Player player) {
        REntityServer server = servers.get(player);
        if (server != null) server.tick();
    }

    public void hide(Player player, boolean clipboard) {
        Shape shape = shapes(clipboard).get(player);
        if (shape != null) shape.hide();
    }

    public void remove(Player player) {
        for (boolean clipboard : new boolean[]{true, false}) {
            Shape shape = shapes(clipboard).remove(player);
            if (shape != null) shape.die();
        }
        REntityServer server = servers.remove(player);
        if (server != null) server.close();
    }
}
