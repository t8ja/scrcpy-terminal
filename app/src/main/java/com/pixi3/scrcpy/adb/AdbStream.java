package com.pixi3.scrcpy.adb;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Bidirectional ADB multiplexed stream with flow-controlled writes and optional
 * receive-window backpressure (deferred OKAY) to prevent video frame bufferbloat.
 */
public final class AdbStream implements Closeable {

    private static final byte[] EOF_MARKER = new byte[0];

    private final AdbConnection connection;
    private final int localId;
    private volatile int remoteId = 0;

    private final Object stateLock = new Object();
    private boolean opened = false;
    private boolean closed = false;
    private boolean readyToWrite = false;

    private final Object rxLock = new Object();
    private volatile int maxBufferedChunks = 0; // 0 = unlimited
    private boolean pendingOkay = false;
    private int pendingOkayRemoteId = 0;

    private final LinkedBlockingQueue<byte[]> readQueue = new LinkedBlockingQueue<>();
    private final StreamInputStream inputStream = new StreamInputStream();

    AdbStream(AdbConnection connection, int localId) {
        this.connection = connection;
        this.localId = localId;
    }

    public int getLocalId() {
        return localId;
    }

    public InputStream getInputStream() {
        return inputStream;
    }

    /**
     * Limits how many incoming WRTE chunks can queue before deferring ADB OKAY.
     * For video streaming, setting this to 2 prevents multi-second bufferbloat when
     * the decoder momentarily falls behind the host encoder.
     */
    public void setMaxBufferedChunks(int maxChunks) {
        int okayRemoteId = 0;
        synchronized (rxLock) {
            this.maxBufferedChunks = Math.max(0, maxChunks);
            if (pendingOkay && !closed && (maxBufferedChunks == 0 || readQueue.size() < maxBufferedChunks)) {
                pendingOkay = false;
                okayRemoteId = pendingOkayRemoteId;
            }
        }
        if (okayRemoteId != 0) {
            connection.sendOkayQuietly(localId, okayRemoteId);
        }
    }

    public int getQueuedChunkCount() {
        return readQueue.size();
    }

    void waitForOpen(long timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (stateLock) {
            while (!opened && !closed) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    throw new IOException("Timed out waiting for ADB stream open");
                }
                try {
                    stateLock.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted waiting for ADB stream open", e);
                }
            }
            if (!opened) {
                throw new IOException("ADB stream rejected by peer");
            }
        }
    }

    void onOkay(int peerRemoteId) {
        synchronized (stateLock) {
            if (!opened) {
                this.remoteId = peerRemoteId;
                this.opened = true;
            }
            this.readyToWrite = true;
            stateLock.notifyAll();
        }
    }

    /**
     * Enqueues incoming WRTE payload. Returns true if the caller should send CMD_OKAY
     * immediately, or false if CMD_OKAY is deferred for backpressure until a chunk is read.
     */
    boolean onWrite(byte[] payload, int peerRemoteId) {
        synchronized (rxLock) {
            if (closed) return false;
            if (payload != null && payload.length > 0) {
                readQueue.offer(payload);
            }
            if (maxBufferedChunks > 0 && readQueue.size() >= maxBufferedChunks) {
                pendingOkay = true;
                pendingOkayRemoteId = peerRemoteId;
                return false;
            }
            return true;
        }
    }

    void onRemoteClose() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            readyToWrite = false;
            stateLock.notifyAll();
        }
        synchronized (rxLock) {
            pendingOkay = false;
        }
        readQueue.offer(EOF_MARKER);
    }

    public void write(byte[] data) throws IOException {
        write(data, 0, data.length);
    }

    public void write(byte[] data, int offset, int length) throws IOException {
        int maxChunk = Math.max(1024, connection.getMaxPayload());
        int pos = offset;
        int remaining = length;
        while (remaining > 0) {
            int chunk = Math.min(remaining, maxChunk);
            int targetRemoteId;
            synchronized (stateLock) {
                while (!readyToWrite && !closed) {
                    try {
                        stateLock.wait();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted waiting for ADB OKAY", e);
                    }
                }
                if (closed) {
                    throw new IOException("ADB stream closed");
                }
                readyToWrite = false;
                targetRemoteId = remoteId;
            }
            connection.sendRaw(AdbProtocol.buildWrite(localId, targetRemoteId, data, pos, chunk));
            pos += chunk;
            remaining -= chunk;
        }
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        int targetRemoteId;
        boolean shouldSendClose;
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            readyToWrite = false;
            shouldSendClose = opened;
            targetRemoteId = remoteId;
            stateLock.notifyAll();
        }
        synchronized (rxLock) {
            pendingOkay = false;
        }
        readQueue.offer(EOF_MARKER);
        connection.removeStream(localId);
        if (shouldSendClose) {
            try {
                connection.sendRaw(AdbProtocol.buildClose(localId, targetRemoteId));
            } catch (IOException ignored) {
            }
        }
    }

    private void maybeReleaseDeferredOkay() {
        int okayRemoteId = 0;
        synchronized (rxLock) {
            if (pendingOkay && !closed && (maxBufferedChunks == 0 || readQueue.size() < maxBufferedChunks)) {
                pendingOkay = false;
                okayRemoteId = pendingOkayRemoteId;
            }
        }
        if (okayRemoteId != 0) {
            connection.sendOkayQuietly(localId, okayRemoteId);
        }
    }

    private final class StreamInputStream extends InputStream {
        private byte[] current;
        private int pos;
        private boolean eof;

        @Override
        public int read() throws IOException {
            byte[] single = new byte[1];
            int r = read(single, 0, 1);
            return r < 0 ? -1 : (single[0] & 0xFF);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) return 0;
            if (eof) return -1;
            while (current == null || pos >= current.length) {
                try {
                    byte[] next = readQueue.take();
                    if (next == EOF_MARKER) {
                        eof = true;
                        return -1;
                    }
                    current = next;
                    pos = 0;
                    maybeReleaseDeferredOkay();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted reading ADB stream", e);
                }
            }
            int avail = current.length - pos;
            int toCopy = Math.min(avail, len);
            System.arraycopy(current, pos, b, off, toCopy);
            pos += toCopy;
            return toCopy;
        }

        @Override
        public void close() {
            AdbStream.this.close();
        }
    }
}
