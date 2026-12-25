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

import de.steamwar.lobby.LobbySystem;
import org.bukkit.Bukkit;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Loads image files and reloads them when they change.
 */
class ImageSlides {

    private static final long REFRESH_TICKS = 200;

    private final Supplier<List<File>> files;
    private Map<File, Image> images = Map.of();
    private volatile List<Slide> slides = List.of();

    ImageSlides(Supplier<List<File>> files) {
        this.files = files;
        Bukkit.getScheduler().runTaskAsynchronously(LobbySystem.getInstance(), this::refresh);
    }

    List<Slide> get() {
        return slides;
    }

    private void refresh() {
        try {
            List<File> currentFiles = files.get();
            Map<File, Image> currentImages = new HashMap<>();
            for (File file : currentFiles) {
                Image image = images.get(file);
                long lastModified = file.lastModified();
                currentImages.put(file, image != null && image.lastModified() == lastModified ? image : new Image(lastModified, load(file)));
            }
            images = currentImages;
            slides = currentFiles.stream().map(file -> currentImages.get(file).slide()).filter(Objects::nonNull).toList();
        } finally {
            // Loading may take longer than the period, so a timer could run twice at the same time
            Bukkit.getScheduler().runTaskLaterAsynchronously(LobbySystem.getInstance(), this::refresh, REFRESH_TICKS);
        }
    }

    private static Slide load(File file) {
        try {
            return new Slide(file.getPath(), CustomMap.loadImage(file));
        } catch (IOException e) {
            LobbySystem.getInstance().getLogger().log(Level.WARNING, "Could not load banner " + file, e);
            return null;
        }
    }

    /**
     * @param slide {@code null} if the file could not be read
     */
    private record Image(long lastModified, Slide slide) {
    }
}
