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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manages the full lifecycle of a scrcpy v5.0.1 session over pure-Java ADB TCP/IP:
 * connect -> push server (if needed) -> optional Mode C overlay display setup ->
 * start app_process -> open video (with backpressure) + control -> dual-thread decode.
 */
public final class ScrcpySession {

    public static final class AppEntry {
        public final String label;
        public final String packageName;
        public final boolean isSystem;

        public AppEntry(String label, String packageName, boolean isSystem) {
            this.label = label;
            this.packageName = packageName;
            this.isSystem = isSystem;
        }
    }

    public interface Callback {
        void onLog(String message);
        void onConnected(ControlSender controlSender);
        void onVideoSizeChanged(int width, int height);
        void onStatsUpdated(int fps, int droppedFps, int decodeMs, int codecBufDepth, int maxGapMs, int kbps, int adbQueueDepth);
        void onDisconnected(String reason);
    }

    private static final String ASSET_SERVER_JAR = "scrcpy-server.jar";
    private static final int SOCKET_CONNECT_ATTEMPTS = 60;
    private static final int SOCKET_RETRY_DELAY_MS = 150;
    private static final Pattern DISPLAY_LINE_PATTERN =
            Pattern.compile("--display-id=(\\d+)\\s+\\((\\d+x\\d+)\\)");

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
    private volatile boolean createdOverlayDisplay = false;
    private volatile boolean modifiedFreeformSetting = false;
    private volatile String prevFreeformSetting = null;
    private volatile boolean sentDisplayPowerOff = false;
    private volatile int activeDisplayId = 0;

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
        final boolean shouldRestoreDisplayPower = sentDisplayPowerOff;
        sentDisplayPowerOff = false;
        final boolean shouldDeleteOverlay = createdOverlayDisplay;
        createdOverlayDisplay = false;
        final boolean shouldRestoreFreeform = modifiedFreeformSetting;
        modifiedFreeformSetting = false;
        final String restoreFreeformVal = prevFreeformSetting;
        final AdbConnection activeAdb = adb;
        final AdbStream vs = videoStream;
        final AdbStream cs = controlStream;
        final AdbStream ss = serverShellStream;

        Runnable teardown = () -> {
            // Explicitly restore S10 display power to NORMAL before closing control socket
            if (shouldRestoreDisplayPower && cs != null && !cs.isClosed()) {
                try {
                    cs.write(ScrcpyProtocol.buildSetDisplayPower(true));
                    Thread.sleep(150);
                } catch (Exception ignored) {
                }
            }
            if (activeAdb != null && !activeAdb.isClosed()) {
                if (shouldDeleteOverlay) {
                    try {
                        activeAdb.execShell("settings delete global overlay_display_devices");
                    } catch (Exception ignored) {
                    }
                }
                if (shouldRestoreFreeform) {
                    try {
                        if (restoreFreeformVal == null || restoreFreeformVal.isEmpty() || "null".equals(restoreFreeformVal)) {
                            activeAdb.execShell("settings delete global enable_freeform_support");
                        } else {
                            activeAdb.execShell("settings put global enable_freeform_support " + restoreFreeformVal);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            closeQuietly(vs);
            closeQuietly(cs);
            closeQuietly(ss);
            closeQuietly(activeAdb);
        };

        if (Thread.currentThread() == sessionThread) {
            teardown.run();
        } else {
            new Thread(teardown, "scrcpy-teardown").start();
        }
    }

    /**
     * Safely toggles S10 display power (POWER_MODE_OFF <-> POWER_MODE_NORMAL) via scrcpy control,
     * keeping sentDisplayPowerOff synced so exit always restores the screen cleanly.
     * Returns true if the screen was turned ON, false if turned OFF.
     */
    public boolean toggleDisplayPower() {
        ControlSender sender = controlSender;
        if (sender == null) {
            return !sentDisplayPowerOff;
        }
        boolean turnOn = sentDisplayPowerOff;
        sentDisplayPowerOff = !turnOn;
        sender.sendDisplayPower(turnOn);
        return turnOn;
    }

    /**
     * Queries installed launchable apps from the host over the active ADB connection
     * (used by the in-stream App Launcher toolbar button).
     */
    public List<AppEntry> queryInstalledApps() throws IOException {
        AdbConnection activeAdb = adb;
        if (activeAdb == null || activeAdb.isClosed()) {
            throw new IOException("ADB not connected");
        }
        String output = activeAdb.execShell(
                "CLASSPATH=" + StreamConfig.REMOTE_SERVER_PATH
                        + " app_process / com.genymobile.scrcpy.Server " + StreamConfig.SCRCPY_VERSION
                        + " cleanup=false list_apps=true"
        );
        return parseAppList(output);
    }

    /**
     * Snaps the top app task on the active secondary display to full-screen windowing mode
     * (WINDOWING_MODE_FULLSCREEN = 1) if Android 16 opened it in a constrained freeform box.
     */
    public String maximizeTopTask(int width, int height) throws IOException {
        AdbConnection activeAdb = adb;
        if (activeAdb == null || activeAdb.isClosed()) {
            throw new IOException("ADB not connected");
        }
        int dispId = activeDisplayId;
        String cmd = "sh -c '"
                + "T=$(dumpsys activity containers | awk \"/Display #" + dispId + "/{f=1} /Display #/{if (!/Display #" + dispId + "/) f=0} f && /Task\\{/{print}\" | head -n 1 | sed -n \"s/.*#\\([0-9]*\\).*/\\1/p\"); "
                + "if [ -n \"$T\" ]; then "
                + "  wm set-ignore-orientation-request true -d " + dispId + " 2>/dev/null; "
                + "  cmd activity task set-windowing-mode \"$T\" 1 2>/dev/null || am task resize \"$T\" 0 0 " + width + " " + height + " 2>/dev/null; "
                + "  echo \"Resized task #$T on display " + dispId + "\"; "
                + "else "
                + "  echo \"No resizable task found on display " + dispId + "\"; "
                + "fi'";
        return activeAdb.execShell(cmd).trim();
    }

    public static List<AppEntry> parseAppList(String output) {
        List<AppEntry> apps = new ArrayList<>();
        if (output == null) return apps;
        String[] lines = output.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replace("\r", "");
            boolean isSystem;
            if (line.startsWith(" * ")) {
                isSystem = true;
            } else if (line.startsWith(" - ")) {
                isSystem = false;
            } else {
                continue;
            }
            String rest = line.substring(3).trim();
            if (!rest.contains("  ") && i + 1 < lines.length) {
                String next = lines[i + 1].replace("\r", "").trim();
                if (next.contains(".") && !next.contains(" ")) {
                    apps.add(new AppEntry(rest, next, isSystem));
                    i++;
                    continue;
                }
            }
            int lastSpace = rest.lastIndexOf(' ');
            if (lastSpace > 0) {
                String label = rest.substring(0, lastSpace).trim();
                String pkg = rest.substring(lastSpace + 1).trim();
                if (pkg.contains(".")) {
                    apps.add(new AppEntry(label, pkg, isSystem));
                }
            }
        }
        return apps;
    }

    public static int parseOverlayDisplayId(String listDisplaysOutput, String expectedWxH) {
        int fallbackNonZero = -1;
        if (listDisplaysOutput == null) return -1;
        Matcher m = DISPLAY_LINE_PATTERN.matcher(listDisplaysOutput);
        while (m.find()) {
            int id = Integer.parseInt(m.group(1));
            String size = m.group(2);
            if (id == 0) continue;
            if (expectedWxH != null && expectedWxH.equals(size)) {
                return id;
            }
            fallbackNonZero = id;
        }
        return fallbackNonZero;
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

            // Kill any stale pixi3-scrcpy server process left over from rapid reconnects
            try {
                adb.execShell("pkill -f pixi3-scrcpy-run 2>/dev/null; pkill -f pixi3-scrcpy-server 2>/dev/null || true");
            } catch (Exception ignored) {
            }

            pushServerIfNeeded();
            if (stopped.get()) return;

            if (config.mode == StreamConfig.MODE_OVERLAY_DISPLAY || config.mode == StreamConfig.MODE_VIRTUAL_DISPLAY) {
                applyFullScreenExpansionSettings();
            }

            int resolvedDisplayId = 0;
            if (config.mode == StreamConfig.MODE_OVERLAY_DISPLAY) {
                resolvedDisplayId = setupOverlayDisplay();
                if (stopped.get()) return;
            }
            activeDisplayId = resolvedDisplayId;

            // Run scrcpy-server from a disposable copy so cleanup=true can safely unlink it
            // AND restore display power on unexpected disconnect, while keeping the cached JAR intact.
            adb.execShell("cp " + StreamConfig.REMOTE_SERVER_PATH + " " + StreamConfig.REMOTE_RUN_SERVER_PATH);

            int scid = new SecureRandom().nextInt() & 0x7FFFFFFF;
            String socketName = String.format(Locale.US, "localabstract:scrcpy_%08x", scid);
            String serverCmd = config.buildServerCommand(scid, resolvedDisplayId);
            log("Starting scrcpy-server " + StreamConfig.SCRCPY_VERSION + "...");

            serverShellStream = adb.openStream("shell:" + serverCmd);
            startServerLogReader(serverShellStream);

            videoStream = openWithRetry(socketName);
            videoStream.setMaxBufferedChunks(2);

            controlStream = adb.openStream(socketName);

            if (stopped.get()) return;

            controlSender = new ControlSender(controlStream);
            controlSender.start();

            if (config.turnScreenOff && config.mode == StreamConfig.MODE_CROPPED_MIRROR) {
                sentDisplayPowerOff = true;
                controlSender.sendDisplayPower(false);
            }

            if (callback != null) {
                callback.onConnected(controlSender);
            }

            decoder = new VideoDecoder(videoStream, surface, config.patchSpsZeroReorder, new VideoDecoder.Listener() {
                @Override
                public void onVideoSizeChanged(int width, int height) {
                    if (callback != null) callback.onVideoSizeChanged(width, height);
                }

                @Override
                public void onStatsUpdated(int fps, int droppedFps, int decodeMs, int codecBufDepth, int maxGapMs, int kbps, int adbQueueDepth) {
                    if (callback != null) {
                        callback.onStatsUpdated(fps, droppedFps, decodeMs, codecBufDepth, maxGapMs, kbps, adbQueueDepth);
                    }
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

    private void applyFullScreenExpansionSettings() {
        try {
            adb.execShell("settings put global force_resizable_activities 1; settings put global enable_non_resizable_multi_window 1");
            if (config.fullscreenApps) {
                prevFreeformSetting = adb.execShell("settings get global enable_freeform_support").trim();
                adb.execShell("settings put global enable_freeform_support 0");
                modifiedFreeformSetting = true;
                log("Fullscreen mode: force_resizable=1, freeform=0");
            } else {
                log("Desktop mode: force_resizable=1, non_resizable_mw=1");
            }
        } catch (Exception ignored) {
        }
    }

    private int setupOverlayDisplay() throws IOException, InterruptedException {
        String spec = config.getDisplaySpecOrDefault();
        String expectedWxH = spec.contains("/") ? spec.substring(0, spec.indexOf('/')) : spec;
        log("Creating Android overlay secondary display (" + spec + ")...");
        adb.execShell("settings put global overlay_display_devices \"" + spec + "\"");
        createdOverlayDisplay = true;

        String listCmd = "CLASSPATH=" + StreamConfig.REMOTE_SERVER_PATH
                + " app_process / com.genymobile.scrcpy.Server " + StreamConfig.SCRCPY_VERSION
                + " cleanup=false list_displays=true";

        for (int attempt = 0; attempt < 10 && !stopped.get(); attempt++) {
            Thread.sleep(350);
            String out = adb.execShell(listCmd);
            int id = parseOverlayDisplayId(out, expectedWxH);
            if (id > 0) {
                try {
                    // Force portrait-locked apps to expand full-width across the 1280x800 landscape display
                    adb.execShell("wm set-ignore-orientation-request true -d " + id);
                } catch (Exception ignored) {
                }
                log("Overlay display ready: display_id=" + id + " (" + expectedWxH + ")");
                return id;
            }
        }
        throw new IOException("Overlay display (" + spec + ") did not appear in DisplayManager");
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

    /**
     * Rescue helper 1 (Safe, keeps apps open):
     * 1) Kills stale scrcpy servers and clears leftover overlay displays.
     * 2) Forces an explicit POWER_MODE_OFF (500ms) -> POWER_MODE_NORMAL (300ms) HWC transition
     *    so SurfaceFlinger cannot skip NORMAL->NORMAL as a no-op.
     * 3) Temporarily disables AOD (doze_always_on=0), runs a full 1.5s SLEEP->WAKEUP cycle
     *    so DisplayPowerController reaches real STATE_OFF -> STATE_ON, and restores AOD.
     * 4) Nudges brightness (both system setting + Android 16 cmd display set-brightness).
     * 5) If Magisk root (su) is granted to shell: unblanks backlight sysfs, exits panel ALPM,
     *    restarts android.hardware.light* HAL daemon, and prints panel/display diagnostics.
     */
    public static String restoreHostDisplay(Context context, String host, int port) throws Exception {
        AdbKeyPair pair = AdbKeyPair.loadOrGenerate(context.getApplicationContext().getFilesDir());
        try (AdbConnection conn = AdbConnection.connect(host, port, pair, null)) {
            conn.execShell("pkill -f pixi3-scrcpy-run 2>/dev/null; pkill -f pixi3-scrcpy-server 2>/dev/null; settings delete global overlay_display_devices 2>/dev/null || true");

            // Ensure cached server JAR exists
            byte[] jarBytes;
            try (InputStream in = context.getApplicationContext().getAssets().open(ASSET_SERVER_JAR);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) >= 0) out.write(buf, 0, r);
                jarBytes = out.toByteArray();
            }
            String remoteSize = conn.execShell("stat -c %s " + StreamConfig.REMOTE_SERVER_PATH + " 2>/dev/null").trim();
            if (!String.valueOf(jarBytes.length).equals(remoteSize)) {
                conn.pushFile(new ByteArrayInputStream(jarBytes), StreamConfig.REMOTE_SERVER_PATH);
            }

            int scid = new SecureRandom().nextInt() & 0x7FFFFFFF;
            String socketName = String.format(Locale.US, "localabstract:scrcpy_%08x", scid);
            String cmd = "CLASSPATH=" + StreamConfig.REMOTE_SERVER_PATH
                    + " app_process / com.genymobile.scrcpy.Server " + StreamConfig.SCRCPY_VERSION
                    + " scid=" + String.format(Locale.US, "%08x", scid)
                    + " cleanup=false tunnel_forward=true video=false audio=false control=true"
                    + " display_id=0 power_on=true send_device_meta=false send_dummy_byte=false";

            boolean hwcCycled = false;
            try (AdbStream shell = conn.openStream("shell:" + cmd)) {
                AdbStream ctrl = null;
                for (int i = 0; i < 30; i++) {
                    try {
                        ctrl = conn.openStream(socketName);
                        break;
                    } catch (IOException e) {
                        Thread.sleep(100);
                    }
                }
                if (ctrl != null) {
                    try (AdbStream c = ctrl) {
                        // Force OFF -> ON so SurfaceFlinger does not treat NORMAL->NORMAL as a no-op
                        c.write(ScrcpyProtocol.buildSetDisplayPower(false));
                        Thread.sleep(500);
                        c.write(ScrcpyProtocol.buildSetDisplayPower(true));
                        hwcCycled = true;
                        Thread.sleep(300);
                    }
                }
            }

            String resetScript =
                    "OLD_AOD=$(settings get secure doze_always_on 2>/dev/null); "
                            + "settings put secure doze_always_on 0 2>/dev/null; "
                            + "input keyevent 223; sleep 1.5; input keyevent 224; sleep 0.4; "
                            + "if [ -n \"$OLD_AOD\" ] && [ \"$OLD_AOD\" != \"null\" ]; then "
                            + "  settings put secure doze_always_on \"$OLD_AOD\" 2>/dev/null; "
                            + "else "
                            + "  settings delete secure doze_always_on 2>/dev/null; "
                            + "fi; "
                            + "OLD_BR=$(settings get system screen_brightness 2>/dev/null); "
                            + "if [ -z \"$OLD_BR\" ] || [ \"$OLD_BR\" = \"null\" ]; then OLD_BR=128; fi; "
                            + "NUDGE=$((OLD_BR > 120 ? OLD_BR - 20 : OLD_BR + 20)); "
                            + "settings put system screen_brightness \"$NUDGE\" 2>/dev/null; "
                            + "cmd display set-brightness 0.35 2>/dev/null; "
                            + "sleep 0.15; "
                            + "settings put system screen_brightness \"$OLD_BR\" 2>/dev/null; "
                            + "cmd display set-brightness 0.60 2>/dev/null; "
                            + "if timeout 3 su -c id >/dev/null 2>&1; then "
                            + "  ROOT=yes; "
                            + "  SYSFS=$(su -c '"
                            + "    for p in /sys/class/backlight/*; do "
                            + "      [ -e \"$p/bl_power\" ] && echo 0 > \"$p/bl_power\" 2>/dev/null; "
                            + "      if [ -e \"$p/max_brightness\" ] && [ -e \"$p/brightness\" ]; then "
                            + "        MAX=$(cat \"$p/max_brightness\" 2>/dev/null); "
                            + "        [ -n \"$MAX\" ] && echo $((MAX / 2)) > \"$p/brightness\" 2>/dev/null; "
                            + "      fi; "
                            + "    done; "
                            + "    for a in /sys/class/lcd/panel/alpm /sys/class/lcd/panel/hlpm; do "
                            + "      [ -w \"$a\" ] && echo 0 > \"$a\" 2>/dev/null; "
                            + "    done; "
                            + "    pkill -f \"hardware\\.light\" 2>/dev/null || true; "
                            + "    BL=$(cat /sys/class/backlight/*/brightness 2>/dev/null | head -n 1); "
                            + "    BLMAX=$(cat /sys/class/backlight/*/max_brightness 2>/dev/null | head -n 1); "
                            + "    BLPWR=$(cat /sys/class/backlight/*/bl_power 2>/dev/null | head -n 1); "
                            + "    ALPM=$(cat /sys/class/lcd/panel/alpm 2>/dev/null | head -n 1); "
                            + "    echo \"bl=$BL/$BLMAX pwr=$BLPWR alpm=$ALPM\""
                            + "  '); "
                            + "  sleep 0.3; "
                            + "  settings put system screen_brightness \"$NUDGE\" 2>/dev/null; "
                            + "  sleep 0.1; "
                            + "  settings put system screen_brightness \"$OLD_BR\" 2>/dev/null; "
                            + "else "
                            + "  ROOT=no; "
                            + "  SYSFS=\"bl=$(cat /sys/class/backlight/*/brightness 2>/dev/null | head -n 1)\"; "
                            + "fi; "
                            + "DSTAT=$(dumpsys display 2>/dev/null | grep -E \"mActualState=|mScreenBrightness=|mPendingScreenBrightness=\" | head -n 3 | tr '\\n' ' '); "
                            + "echo \"root=$ROOT $SYSFS | $DSTAT\"";

            String diag = conn.execShell(resetScript).trim();
            return (hwcCycled ? "HWC OFF->ON + AOD-free sleep/wake done.\n" : "AOD-free sleep/wake done (HWC socket skipped).\n")
                    + diag;
        }
    }

    /**
     * Rescue helper 2 (Root, keeps apps open): restarts SystemUI to clear stuck double-lockscreen / AOD overlay.
     */
    public static String restartHostSystemUi(Context context, String host, int port) throws Exception {
        AdbKeyPair pair = AdbKeyPair.loadOrGenerate(context.getApplicationContext().getFilesDir());
        try (AdbConnection conn = AdbConnection.connect(host, port, pair, null)) {
            return conn.execShell(
                    "if timeout 3 su -c id >/dev/null 2>&1; then "
                            + "su -c 'pkill -f com.android.systemui 2>/dev/null || killall com.android.systemui 2>/dev/null || true'; "
                            + "echo 'SystemUI restarted (lockscreen/AOD overlay cleared; apps kept open).'; "
                            + "else echo 'Root (Magisk su for shell) not granted — allow Shell in Magisk first.'; fi"
            ).trim();
        }
    }

    /**
     * Rescue helper 3 (Root, ~10s userspace soft restart): restarts SurfaceFlinger, Exynos HWC,
     * Lights HAL, and Android framework (stop -> start) without a full cold reboot.
     */
    public static String softRestartHostGraphics(Context context, String host, int port) throws Exception {
        AdbKeyPair pair = AdbKeyPair.loadOrGenerate(context.getApplicationContext().getFilesDir());
        try (AdbConnection conn = AdbConnection.connect(host, port, pair, null)) {
            return conn.execShell(
                    "if timeout 3 su -c id >/dev/null 2>&1; then "
                            + "su -c 'nohup sh -c \"sleep 0.3; stop; sleep 1; start\" >/dev/null 2>&1 &'; "
                            + "echo 'Soft-restarting S10 display stack (SurfaceFlinger + HWC + Zygote ~10s)...'; "
                            + "else echo 'Root (Magisk su for shell) not granted — allow Shell in Magisk first.'; fi"
            ).trim();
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
