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

package de.steamwar.lobby.map;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import de.steamwar.lobby.LobbySystem;
import de.steamwar.network.CoreNetworkHandler;
import de.steamwar.network.CoreNetworkHandler.SkinData;
import org.bukkit.Bukkit;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.util.*;
import java.util.logging.Level;

/**
 * Loads the faces of players from their skins.
 */
class PlayerHeads {

    static final int SIZE = 8;

    private static final int MAX_CACHED = 200;
    private static final int TIMEOUT_MILLIS = 5000;
    private static final int HAT_SKIN_PART = 0x40;
    private static final int[] UNKNOWN = new int[SIZE * SIZE];

    static {
        Arrays.fill(UNKNOWN, SlideCanvas.GRAY);
    }

    private final Set<UUID> requested = new HashSet<>();
    private final Map<SkinData, int[]> heads = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<SkinData, int[]> eldest) {
            return size() > MAX_CACHED;
        }
    };

    /**
     * Only call this on the main thread.
     *
     * @return rgb colors row by row, a gray head until the skin is loaded. The same array as long as the head does not change
     */
    int[] get(UUID uuid) {
        SkinData skin = CoreNetworkHandler.getSkin(uuid);
        if (skin.texture().value() == null) {
            // The request is only repeated if someone waits for the skin
            if (requested.add(uuid)) CoreNetworkHandler.onSkinReceived(uuid, () -> requested.remove(uuid));
            return UNKNOWN;
        }

        int[] head = heads.get(skin);
        if (head != null) return head;

        heads.put(skin, UNKNOWN);
        Bukkit.getScheduler().runTaskAsynchronously(LobbySystem.getInstance(), () -> load(uuid, skin));
        return UNKNOWN;
    }

    private void load(UUID uuid, SkinData skin) {
        try {
            PlayerProfile profile = Bukkit.createProfile(uuid);
            profile.setProperty(new ProfileProperty("textures", skin.texture().value()));
            URL url = profile.getTextures().getSkin();
            if (url == null) return;

            int[] head = head(download(url), (skin.skinParts() & HAT_SKIN_PART) != 0);
            Bukkit.getScheduler().runTask(LobbySystem.getInstance(), () -> heads.put(skin, head));
        } catch (IOException e) {
            LobbySystem.getInstance().getLogger().log(Level.WARNING, "Could not load the skin of " + uuid, e);
        }
    }

    private static BufferedImage download(URL url) throws IOException {
        URLConnection connection = url.openConnection();
        connection.setConnectTimeout(TIMEOUT_MILLIS);
        connection.setReadTimeout(TIMEOUT_MILLIS);
        try (InputStream in = connection.getInputStream()) {
            BufferedImage image = ImageIO.read(in);
            if (image == null) throw new IOException("Not an image");
            return image;
        }
    }

    static int[] head(BufferedImage skin, boolean hat) {
        int[] head = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int hatColor = skin.getRGB(40 + x, 8 + y);
                boolean hatVisible = hat && hatColor >>> 24 >= 128;
                head[y * SIZE + x] = (hatVisible ? hatColor : skin.getRGB(8 + x, 8 + y)) & 0xFFFFFF;
            }
        }
        return head;
    }
}
