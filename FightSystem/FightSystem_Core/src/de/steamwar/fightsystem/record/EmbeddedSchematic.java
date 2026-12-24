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

package de.steamwar.fightsystem.record;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.core.worldedit.WorldEditWrapper;
import de.steamwar.sql.NodeData;
import org.enginehub.linbus.stream.LinBinaryIO;
import org.enginehub.linbus.stream.LinStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * A schematic embedded in a replay.
 *
 * @param contentHash identifies the version of the schematic, a replay contains its data but not the revision
 */
public record EmbeddedSchematic(Clipboard clipboard, byte[] contentHash) {

    public static EmbeddedSchematic read(InputStream in) throws IOException {
        byte[] data = readNbt(in);
        Clipboard clipboard = WorldEditWrapper.impl.getClipboard(new ByteArrayInputStream(data));
        return new EmbeddedSchematic(clipboard, digest().digest(data));
    }

    /**
     * FAWE reads ahead in blocks of 8 KiB. On the replay stream it would swallow the packets after the schematic.
     */
    private static byte[] readNbt(InputStream in) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        LinStream nbt = LinBinaryIO.read(new DataInputStream(new FilterInputStream(in) {
            @Override
            public int read() throws IOException {
                int value = super.read();
                if (value >= 0) {
                    data.write(value);
                }
                return value;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                int count = super.read(buffer, offset, length);
                if (count > 0) {
                    data.write(buffer, offset, count);
                }
                return count;
            }
        }));
        while (nbt.nextOrNull() != null) {
            // The end of the schematic is only known after reading all of its tags
        }
        return data.toByteArray();
    }

    /**
     * @return if data is the version that was embedded with this hash
     */
    public static boolean matches(byte[] contentHash, NodeData data) throws IOException {
        MessageDigest digest = digest();
        try (InputStream in = new DigestInputStream(data.schemData(true), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return Arrays.equals(contentHash, digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
