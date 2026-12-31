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

package de.steamwar.bausystem.features.slaves.laufbau;

import de.steamwar.bausystem.config.VersionedConfig;
import de.steamwar.bausystem.config.legacy.YapionReader;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * The legacy laufbau config that was stored as JSON. Before that it was stored as Base64
 * of the gzipped YAPION, an object with the deactivated identifiers as keys, see {@link #parse(String)}.
 */
@Getter
@Setter
@Deprecated
public class LaufbauConfigV2 implements VersionedConfig {

    public static final int VERSION = 2;

    @Setter(AccessLevel.NONE)
    protected int version = VERSION;

    /**
     * Name of the block and its states, for example {@code END_ROD[FACING_UP,FACING_DOWN]}
     */
    protected Set<String> deactivated = new HashSet<>();

    public static LaufbauConfigV2 parse(String base64) {
        String yapion;
        try (InputStream inputStream = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64)))) {
            yapion = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        LaufbauConfigV2 config = new LaufbauConfigV2();
        config.deactivated.addAll(YapionReader.parse(yapion).keySet());
        return config;
    }
}
