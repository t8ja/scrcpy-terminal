package com.pixi3.scrcpy.core;

import android.content.Context;
import android.view.Surface;

import com.pixi3.scrcpy.adb.AdbConnection;
import com.pixi3.scrcpy.adb.AdbKeyPair;
import com.pixi3.scrcpy.adb.AdbStream;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages the full lifecycle of a scrcpy v5.0.1 session over pure-Java ADB TCP/IP.
 */
public final class ScrcpySession {

    public interface Callback {
        void onLog(String message);
        void onConnected(ControlSender controlSender);
        void onVideoSizeChanged(int width, int height);
        void onStatsUpdated(int fps, int droppedFps);
        void onDisconnected(String reason);
    }

    private static final String ASSET_SERVER_JAR = "scrcpy-server.jar";
    private static final int SOCKET_CONNECT_ATTEMPTS = 60;
    private static final int SOCKET_RETRY_DELAY_MS = 150;

    private final Context appContext;
    private final StreamConfig config;
    private final Surface surface;
    private final Callback callback;

    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private volatile AdbConnection adb;
    private volatile AdbStream serverShellStream;
    private volatile AdbStream videoStream;
    private volatile AdbStream controlStream;
    private volatile VideoDecoder decoder;
    private volatile ControlSender controlSender;

    private Thread sessionThread;

    public ScrcpySession(Context context, StreamConfig config, Surface surface, Callback callback) {
        this.appContext = context.getApplicationContext();
        this.config = config;
        this.surface = surface;
        this.callback = callback;
    }

    public void start() {
        sessionThread = new Thread(this::runSession, "scrcpy-session");
        sessionThread.start();
    }

    public void stop() {
        if (!stopped.compareAndSet(false, true)) {
            return;
        }
        if (decoder != null) {
            decoder.stop();
        }
        if (controlSender != null) {
            controlSender.stop();
        }
        closeQuietly(videoStream);
        closeQuietly(controlStream);
        closeQuietly(serverShellStream);
        closeQuietly(adb);
    }

    private void runSession() {
        String disconnectReason = "Disconnected";
        try {
            log("Loading RSA ADB keypair...");
            AdbKeyPair keyPair = AdbKeyPair.loadOrGenerate(appContext.getFilesDir());

            log("Connecting ADB to " + config.host + ":" + config.port + "...");
            adb = AdbConnection.connect(config.host, config.port, keyPair, () ->
                    log("Waiting for ADB authorization on host (tap Allow or pre-add adbkey.pub)..."));
            log("ADB connected (" + adb.getDeviceBanner() + ", maxPayload=" + adb.getMaxPayload() + ")");

            if (stopped.get()) return;

            pushServerIfNeeded();
            if (stopped.get()) return;

            int scid = new SecureRandom().nextInt() & 0x7FFFFFFF;
            String socketName = String.format(Locale.US, "localabstract:scrcpy_%08x", scid);
            String serverCmd = config.buildServerCommand(scid);
            log("Starting scrcpy-server " + StreamConfig.SCRCPY_VERSION + "...");

            serverShellStream = adb.openStream("shell:" + serverCmd);
            startServerLogReader(serverShellStream);

            videoStream = openWithRetry(socketName);
            controlStream = adb.openStream(socketName);

            if (stopped.get()) return;

            controlSender = new ControlSender(controlStream);
            controlSender.start();

            if (config.mode == StreamConfig.MODE_CROPPED_MIRROR && config.turnScreenOffInMirrorMode) {
                controlSender.sendDisplayPower(false);
            }

            if (callback != null) {
                callback.onConnected(controlSender);
            }

            decoder = new VideoDecoder(videoStream.getInputStream(), surface, new VideoDecoder.Listener() {
                @Override
                public void onVideoSizeChanged(int width, int height) {
                    if (callback != null) callback.onVideoSizeChanged(width, height);
                }

                @Override
                public void onStatsUpdated(int fps, int droppedFps) {
                    if (callback != null) callback.onStatsUpdated(fps, droppedFps);
                }

                @Override
                public void onLog(String message) {
                    log(message);
                }

                @Override
                public void onDecoderError(Exception e) {
                    log("Decoder error: " + e.getMessage());
                }
            });

            decoder.runLoop();
        } catch (Exception e) {
            if (!stopped.get()) {
                disconnectReason = "Error: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                log(disconnectReason);
            }
        } finally {
            stop();
            if (callback != null) {
                callback.onDisconnected(disconnectReason);
            }
        }
    }

    private void pushServerIfNeeded() throws IOException {
        byte[] jarBytes = readAsset(ASSET_SERVER_JAR);
        String remoteSize = "";
        try {
            remoteSize = adb.execShell("stat -c %s " + StreamConfig.REMOTE_SERVER_PATH + " 2>/dev/null").trim();
        } catch (Exception ignored) {
        }

        if (String.valueOf(jarBytes.length).equals(remoteSize)) {
            log("scrcpy-server already cached on host (" + jarBytes.length + " B)");
            return;
        }

        log("Pushing scrcpy-server (" + (jarBytes.length / 1024) + " KB)...");
        adb.pushFile(new ByteArrayInputStream(jarBytes), StreamConfig.REMOTE_SERVER_PATH);
        log("Server push complete");
    }

    private AdbStream openWithRetry(String destination) throws IOException, InterruptedException {
        IOException lastError = null;
        for (int attempt = 0; attempt < SOCKET_CONNECT_ATTEMPTS && !stopped.get(); attempt++) {
            if (serverShellStream != null && serverShellStream.isClosed()) {
                throw new IOException("scrcpy-server exited before opening video socket");
            }
            try {
                return adb.openStream(destination);
            } catch (IOException e) {
                lastError = e;
                Thread.sleep(SOCKET_RETRY_DELAY_MS);
            }
        }
        throw new IOException("Timed out waiting for scrcpy-server socket", lastError);
    }

    private void startServerLogReader(AdbStream shellStream) {
        Thread logThread = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(shellStream.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        log("[server] " + trimmed);
                    }
                }
            } catch (IOException ignored) {
            }
        }, "scrcpy-server-log");
        logThread.start();
    }

    private byte[] readAsset(String name) throws IOException {
        try (InputStream in = appContext.getAssets().open(name);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) >= 0) {
                out.write(buf, 0, r);
            }
            return out.toByteArray();
        }
    }

    private void log(String msg) {
        if (callback != null) {
            callback.onLog(msg);
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }
}
