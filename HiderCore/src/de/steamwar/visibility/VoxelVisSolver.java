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

package de.steamwar.visibility;

import de.steamwar.hullhider.HullRegion;
import org.bukkit.Bukkit;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.BitSet;
import java.util.function.IntConsumer;
import java.util.logging.Level;

/**
 * Native {@code voxelvis} solver over JNI ({@code HiderCore/native}).
 * Configured via {@code -Dsteamwar.voxelvis.library} (or {@code java.library.path})
 * and {@code -Dsteamwar.voxelvis.threads} (default 1, 0 = all cores).
 */
public final class VoxelVisSolver implements VisibilitySolver {

    private static final VarHandle LONG_ARRAY = MethodHandles.arrayElementVarHandle(long[].class);
    private static final boolean AVAILABLE = load();
    private static final int THREADS = Integer.getInteger("steamwar.voxelvis.threads", 1);

    private static boolean load() {
        String path = System.getProperty("steamwar.voxelvis.library");
        try {
            if (path != null) {
                System.load(path);
            } else {
                System.loadLibrary("voxelvis_jni");
            }
            return true;
        } catch (UnsatisfiedLinkError | SecurityException e) {
            Bukkit.getLogger().log(Level.WARNING, "[Visibility] VoxelVis library not available, using the hull solver instead", e);
            return false;
        }
    }

    public static boolean isAvailable() {
        return AVAILABLE;
    }

    private final HullRegion region;
    private long handle;
    // Bitset words in index order, replaced by every solve. Read on netty threads.
    private volatile long[] visible;

    VoxelVisSolver(HullRegion region, boolean groundVisible) {
        this.region = region;
        int closedSides = groundVisible ? Faces.NONE : Faces.NEG_Y;
        this.handle = nativeCreate(region.getSizeX(), region.getSizeY(), region.getSizeZ(), closedSides, THREADS);
        this.visible = new long[(region.volume() + 63) >> 6];
    }

    @Override
    public void solve(OcclusionGrid grid, BitSet targets) {
        checkOpen();
        long[] allowed = targets == null ? null : toWords(targets);
        visible = nativeSolve(handle, grid.raw(), allowed);
    }

    private long[] toWords(BitSet targets) {
        long[] targetWords = targets.toLongArray();
        long[] words = new long[(region.volume() + 63) >> 6];
        System.arraycopy(targetWords, 0, words, 0, Math.min(targetWords.length, words.length));
        return words;
    }

    @Override
    public void update(OcclusionGrid grid, int[] opened, IntConsumer newlyVisible) {
        checkOpen();
        byte[] faces = new byte[opened.length];
        for (int i = 0; i < opened.length; i++) {
            faces[i] = (byte) grid.get(opened[i]);
        }

        long[] words = visible;
        for (int index : nativeUpdate(handle, opened, faces)) {
            int word = index >> 6;
            // Only bits are set, so readers never see a visible block hidden again
            LONG_ARRAY.setRelease(words, word, words[word] | (1L << index));
            newlyVisible.accept(index);
        }
    }

    @Override
    public boolean isVisible(int index) {
        return ((long) LONG_ARRAY.getAcquire(visible, index >> 6) & (1L << index)) != 0;
    }

    @Override
    public int visibleCount() {
        long[] words = visible;
        int count = 0;
        for (int i = 0; i < words.length; i++) {
            count += Long.bitCount((long) LONG_ARRAY.getAcquire(words, i));
        }
        return count;
    }

    @Override
    public void close() {
        if (handle != 0) {
            nativeDestroy(handle);
            handle = 0;
        }
    }

    private void checkOpen() {
        if (handle == 0) throw new IllegalStateException("VoxelVis solver already closed");
    }

    private static native long nativeCreate(int sizeX, int sizeY, int sizeZ, int closedSides, int threads);

    private static native void nativeDestroy(long handle);

    private static native long[] nativeSolve(long handle, byte[] faces, long[] allowed);

    private static native int[] nativeUpdate(long handle, int[] cells, byte[] faces);
}
