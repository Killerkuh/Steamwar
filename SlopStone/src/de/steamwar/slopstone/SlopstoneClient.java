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

package de.steamwar.slopstone;

import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Blocking client of the SlopStone service, one request per connection (PROTOCOL.md).
 * Never call it on the main thread. Requests for a job the service does not know return an empty Optional or false.
 */
public final class SlopstoneClient {

    private static final UnixDomainSocketAddress ADDRESS = UnixDomainSocketAddress.of(System.getProperty("slopstone.socket", "/run/slopstone/" + Bukkit.getMinecraftVersion() + ".sock"));

    private static final int OP_SUBMIT = 1;
    private static final int OP_STATUS = 2;
    private static final int OP_FETCH = 3;
    private static final int OP_CANCEL = 4;

    private static final int CODE_OK = 0;
    private static final int CODE_ERROR = 1;
    private static final int CODE_UNKNOWN_JOB = 2;

    public static final int STATE_QUEUED = 0;
    public static final int STATE_DONE = 2;
    public static final int STATE_FAILED = 3;

    // Whether the last request got an answer. Tab completion reads it on the main thread, which must not wait for the socket.
    private static volatile boolean reachable;

    private SlopstoneClient() {
    }

    // Gate for CRIU: a checkpoint fails while a connection is open
    private static final Object GATE = new Object();
    private static final long PAUSE_WAIT_MILLIS = 2_000;
    private static boolean paused;
    private static int active;

    /**
     * Waits up to two seconds for running requests and holds back new ones until {@link #resume()}. Returns false if
     * a request is still running, the checkpoint will then fail.
     */
    public static boolean pause() {
        synchronized (GATE) {
            paused = true;
            long deadline = System.currentTimeMillis() + PAUSE_WAIT_MILLIS;
            long left;
            while (active > 0 && (left = deadline - System.currentTimeMillis()) > 0) {
                try {
                    GATE.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return active == 0;
        }
    }

    public static void resume() {
        synchronized (GATE) {
            paused = false;
            GATE.notifyAll();
        }
    }

    public static boolean reachable() {
        return reachable;
    }

    /** Asks for the status of a job that cannot exist, the answer only updates {@link #reachable()} */
    public static void probe() {
        try {
            status(new UUID(0, 0));
        } catch (IOException e) {
            // reachable is already updated
        }
    }

    /**
     * queuePosition (1-based) is only set for {@link #STATE_QUEUED}, error only for {@link #STATE_FAILED}, unsupported
     * is empty unless {@link #STATE_DONE}
     */
    public record Status(int state, long ticksDone, long ticksTotal, int queuePosition, String error, List<Unsupported> unsupported) {
    }

    public record Result(long ticksRun, List<Unsupported> unsupported, Snapshot snapshot) {
    }

    /**
     * One kind of behaviour the service does not simulate that the job ran into, so the result may differ from the
     * server: a short English description, how often, and where and at which game time it happened first
     */
    public record Unsupported(String what, long count, BlockPos firstPos, long firstTick) {
    }

    /** A request the service answered with an error */
    public static final class ServiceException extends IOException {

        ServiceException(String message) {
            super(message);
        }
    }

    public static UUID submit(long ticks, Snapshot snapshot) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(body);
        out.writeByte(OP_SUBMIT);
        out.writeLong(ticks);
        snapshot.write(out);
        out.flush();
        DataInputStream response = request(body.toByteArray());
        if (response == null) throw new ServiceException("Unknown job on submit");
        return Snapshot.readUuid(response);
    }

    public static Optional<Status> status(UUID job) throws IOException {
        DataInputStream response = request(jobRequest(OP_STATUS, job));
        if (response == null) return Optional.empty();
        int state = response.readUnsignedByte();
        long done = response.readLong();
        long total = response.readLong();
        int queuePosition = state == STATE_QUEUED ? response.readInt() : 0;
        List<Unsupported> unsupported = state == STATE_DONE ? readUnsupported(response) : List.of();
        String error = state == STATE_FAILED ? Snapshot.readString(response) : null;
        return Optional.of(new Status(state, done, total, queuePosition, error, unsupported));
    }

    public static Optional<Result> fetch(UUID job) throws IOException {
        DataInputStream response = request(jobRequest(OP_FETCH, job));
        if (response == null) return Optional.empty();
        long ticksRun = response.readLong();
        List<Unsupported> unsupported = readUnsupported(response);
        return Optional.of(new Result(ticksRun, unsupported, Snapshot.read(response)));
    }

    private static List<Unsupported> readUnsupported(DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size < 0) throw new IOException("Negative list length");
        List<Unsupported> list = new ArrayList<>(Math.min(size, 64));
        for (int i = 0; i < size; i++) {
            list.add(new Unsupported(Snapshot.readString(in), in.readLong(), Snapshot.readPos(in), in.readLong()));
        }
        return list;
    }

    /** Stops the job and removes it with its result, false if the service does not know it */
    public static boolean cancel(UUID job) throws IOException {
        return request(jobRequest(OP_CANCEL, job)) != null;
    }

    private static byte[] jobRequest(int op, UUID job) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream(17);
        DataOutputStream out = new DataOutputStream(body);
        out.writeByte(op);
        Snapshot.writeUuid(out, job);
        out.flush();
        return body.toByteArray();
    }

    /** Sends one frame and reads the answer: the OK response, null for an unknown job */
    private static DataInputStream request(byte[] body) throws IOException {
        if (Bukkit.isPrimaryThread()) Bukkit.getLogger().log(Level.WARNING, "Avoid doing network requests on the main thread", new Throwable());
        synchronized (GATE) {
            // A waiting thread holds no socket, so it does not block the checkpoint and continues after restore
            while (paused) {
                try {
                    GATE.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("Interrupted while paused for a checkpoint");
                }
            }
            active++;
        }
        try {
            return exchange(body);
        } finally {
            synchronized (GATE) {
                active--;
                GATE.notifyAll();
            }
        }
    }

    private static DataInputStream exchange(byte[] body) throws IOException {
        byte[] responseBody;
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(ADDRESS);
            DataOutputStream out = new DataOutputStream(Channels.newOutputStream(channel));
            out.writeInt(body.length);
            out.write(body);
            out.flush();

            DataInputStream in = new DataInputStream(Channels.newInputStream(channel));
            int length = in.readInt();
            if (length < 1) throw new IOException("Invalid response length " + length);
            responseBody = in.readNBytes(length);
            if (responseBody.length != length) throw new IOException("Response ended early");
        } catch (IOException e) {
            reachable = false;
            throw e;
        }
        reachable = true;

        DataInputStream response = new DataInputStream(new ByteArrayInputStream(responseBody));
        int code = response.readUnsignedByte();
        return switch (code) {
            case CODE_OK -> response;
            case CODE_ERROR -> throw new ServiceException(Snapshot.readString(response));
            case CODE_UNKNOWN_JOB -> null;
            default -> throw new IOException("Unknown response code " + code);
        };
    }
}
