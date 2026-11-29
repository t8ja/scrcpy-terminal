package com.pixi3.scrcpy.adb;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure-Java ADB TCP/IP client tuned for low-latency Wi-Fi streaming on API 21.
 */
public final class AdbConnection implements Closeable {

    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int OPEN_TIMEOUT_MS = 5000;
    private static final int SYNC_CHUNK_SIZE = 32 * 1024;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final Object writeLock = new Object();

    private final ConcurrentHashMap<Integer, AdbStream> streams = new ConcurrentHashMap<>();
    private final AtomicInteger localIdSeq = new AtomicInteger(1);

    private volatile int maxPayload = AdbProtocol.DEFAULT_MAX_PAYLOAD;
    private volatile boolean closed = false;
    private volatile String deviceBanner = "";

    private Thread readerThread;

    public interface AuthStatusListener {
        void onAuthPromptRequired();
    }

    private AdbConnection(Socket socket) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
    }

    public static AdbConnection connect(
            String host,
            int port,
            AdbKeyPair keyPair,
            AuthStatusListener authListener
    ) throws Exception {
        Socket socket = new Socket();
        // Low-latency socket tuning for 2.4 GHz Wi-Fi
        socket.setTcpNoDelay(true);
        try {
            socket.setTrafficClass(0x10); // IPTOS_LOWDELAY
        } catch (Exception ignored) {
        }
        try {
            socket.setReceiveBufferSize(65536);
            socket.setSendBufferSize(32768);
        } catch (Exception ignored) {
        }

        socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        AdbConnection conn = new AdbConnection(socket);
        try {
            conn.handshake(keyPair, authListener);
            conn.startReader();
            return conn;
        } catch (Exception e) {
            conn.close();
            throw e;
        }
    }

    private void handshake(AdbKeyPair keyPair, AuthStatusListener authListener) throws Exception {
        sendRaw(AdbProtocol.buildConnect());
        boolean sentSignature = false;
        boolean sentPublicKey = false;

        while (true) {
            AdbProtocol.Message msg = AdbProtocol.Message.readFrom(in);
            if (msg.command == AdbProtocol.CMD_CNXN) {
                maxPayload = Math.min(AdbProtocol.DEFAULT_MAX_PAYLOAD, Math.max(4096, msg.arg1));
                deviceBanner = new String(msg.payload, StandardCharsets.UTF_8).trim();
                return;
            } else if (msg.command == AdbProtocol.CMD_AUTH && msg.arg0 == AdbProtocol.AUTH_TYPE_TOKEN) {
                if (!sentSignature) {
                    sentSignature = true;
                    byte[] signature = keyPair.signToken(msg.payload);
                    sendRaw(AdbProtocol.buildAuth(AdbProtocol.AUTH_TYPE_SIGNATURE, signature));
                } else if (!sentPublicKey) {
                    sentPublicKey = true;
                    if (authListener != null) {
                        authListener.onAuthPromptRequired();
                    }
                    sendRaw(AdbProtocol.buildAuth(AdbProtocol.AUTH_TYPE_RSA_PUBLIC, keyPair.getPublicKeyPayload()));
                } else {
                    throw new IOException("ADB authentication rejected by host");
                }
            } else {
                throw new IOException(String.format("Unexpected ADB handshake command: 0x%08x", msg.command));
            }
        }
    }

    private void startReader() {
        readerThread = new Thread(this::readerLoop, "adb-reader");
        readerThread.setPriority(Thread.MAX_PRIORITY);
        readerThread.start();
    }

    private void readerLoop() {
        try {
            // Boost Android thread priority when running on device
            trySetUrgentDisplayPriority();
            while (!closed) {
                AdbProtocol.Message msg = AdbProtocol.Message.readFrom(in);
                int localId = msg.arg1;
                AdbStream stream = streams.get(localId);

                switch (msg.command) {
                    case AdbProtocol.CMD_OKAY:
                        if (stream != null) {
                            stream.onOkay(msg.arg0);
                        }
                        break;
                    case AdbProtocol.CMD_WRTE:
                        if (stream != null) {
                            if (stream.onWrite(msg.payload, msg.arg0)) {
                                sendRaw(AdbProtocol.buildOkay(localId, msg.arg0));
                            }
                        } else {
                            sendRaw(AdbProtocol.buildClose(localId, msg.arg0));
                        }
                        break;
                    case AdbProtocol.CMD_CLSE:
                        if (stream != null) {
                            streams.remove(localId);
                            stream.onRemoteClose();
                        }
                        break;
                    default:
                        break;
                }
            }
        } catch (IOException ignored) {
        } finally {
            close();
        }
    }

    private static void trySetUrgentDisplayPriority() {
        try {
            Class<?> proc = Class.forName("android.os.Process");
            proc.getMethod("setThreadPriority", int.class).invoke(null, -8); // THREAD_PRIORITY_URGENT_DISPLAY
        } catch (Throwable ignored) {
        }
    }

    public int getMaxPayload() {
        return maxPayload;
    }

    public String getDeviceBanner() {
        return deviceBanner;
    }

    public boolean isClosed() {
        return closed;
    }

    void sendOkayQuietly(int localId, int remoteId) {
        try {
            sendRaw(AdbProtocol.buildOkay(localId, remoteId));
        } catch (IOException ignored) {
        }
    }

    void sendRaw(byte[] packet) throws IOException {
        synchronized (writeLock) {
            if (closed) {
                throw new IOException("ADB connection closed");
            }
            out.write(packet);
            out.flush();
        }
    }

    void removeStream(int localId) {
        streams.remove(localId);
    }

    public AdbStream openStream(String destination) throws IOException {
        if (closed) {
            throw new IOException("ADB connection closed");
        }
        int localId = localIdSeq.getAndIncrement();
        AdbStream stream = new AdbStream(this, localId);
        streams.put(localId, stream);
        try {
            sendRaw(AdbProtocol.buildOpen(localId, destination));
            stream.waitForOpen(OPEN_TIMEOUT_MS);
            return stream;
        } catch (IOException e) {
            streams.remove(localId);
            stream.onRemoteClose();
            throw e;
        }
    }

    /**
     * Executes a shell command and returns its complete stdout/stderr text.
     */
    public String execShell(String command) throws IOException {
        try (AdbStream stream = openStream("shell:" + command);
             InputStream sin = stream.getInputStream()) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = sin.read(buf)) >= 0) {
                baos.write(buf, 0, r);
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Pushes a stream to remotePath via ADB sync: protocol (mode 0644 = 33188).
     */
    public void pushFile(InputStream fileStream, String remotePath) throws IOException {
        try (AdbStream sync = openStream("sync:")) {
            String spec = remotePath + ",33188";
            byte[] specBytes = spec.getBytes(StandardCharsets.UTF_8);
            sync.write(AdbProtocol.buildSyncHeader("SEND", specBytes.length));
            sync.write(specBytes);

            int chunkCap = Math.min(SYNC_CHUNK_SIZE, Math.max(4096, maxPayload - 8));
            byte[] buf = new byte[chunkCap];
            int read;
            while ((read = fileStream.read(buf)) > 0) {
                byte[] pkt = new byte[8 + read];
                System.arraycopy(AdbProtocol.buildSyncHeader("DATA", read), 0, pkt, 0, 8);
                System.arraycopy(buf, 0, pkt, 8, read);
                sync.write(pkt);
            }

            int mtime = (int) (System.currentTimeMillis() / 1000L);
            sync.write(AdbProtocol.buildSyncHeader("DONE", mtime));

            // Wait for OKAY or FAIL from adbd before QUIT
            byte[] resp = new byte[8];
            AdbProtocol.readFully(sync.getInputStream(), resp, 0, 8);
            String status = new String(resp, 0, 4, StandardCharsets.US_ASCII);
            int arg = ByteBuffer.wrap(resp, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (!"OKAY".equals(status)) {
                String reason = status;
                if ("FAIL".equals(status) && arg > 0 && arg < 4096) {
                    byte[] msg = new byte[arg];
                    AdbProtocol.readFully(sync.getInputStream(), msg, 0, arg);
                    reason = "FAIL: " + new String(msg, StandardCharsets.UTF_8);
                }
                throw new IOException("ADB sync push failed: " + reason);
            }
            sync.write(AdbProtocol.buildSyncHeader("QUIT", 0));
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (AdbStream stream : streams.values()) {
            stream.onRemoteClose();
        }
        streams.clear();
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
