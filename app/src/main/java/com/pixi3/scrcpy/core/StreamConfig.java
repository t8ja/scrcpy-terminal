package com.pixi3.scrcpy.core;

import java.io.Serializable;
import java.util.Locale;

/**
 * Configuration for a Pixi 3 -> Samsung S10 scrcpy v5.0.1 session.
 */
public final class StreamConfig implements Serializable {

    public static final String SCRCPY_VERSION = "5.0.1";
    public static final String REMOTE_SERVER_PATH = "/data/local/tmp/pixi3-scrcpy-server-" + SCRCPY_VERSION + ".jar";
    public static final String REMOTE_RUN_SERVER_PATH = "/data/local/tmp/pixi3-scrcpy-run.jar";

    public static final int MODE_VIRTUAL_DISPLAY = 0; // Mode B: new_display=1280x800/200
    public static final int MODE_CROPPED_MIRROR = 1;  // Mode A: crop=1440:2304:0:0 + max_size
    public static final int MODE_OVERLAY_DISPLAY = 2; // Mode C: overlay_display_devices (fixes Android 16 app launch!)

    public String host = "192.168.43.1";
    public int port = 5555;
    public int mode = MODE_OVERLAY_DISPLAY;
    public String virtualDisplaySpec = "1280x800/200";
    public String cropSpec = "1440:2304:0:0";
    public int maxSize = 1024;
    public int bitRate = 3_000_000;
    public int maxFps = 30;
    public String videoCodecOptions = ""; // Blank avoids frequent IDR spikes & Exynos profile/level quirks
    public String videoEncoder = "";
    public boolean turnScreenOff = false; // Default OFF: Exynos Android 16 AOD can glitch if woken while POWER_MODE_OFF
    public boolean lockLandscape = true;
    public boolean showHud = false;
    public boolean fullscreenApps = true;
    public boolean patchSpsZeroReorder = true;

    public String getDisplaySpecOrDefault() {
        return (virtualDisplaySpec != null && !virtualDisplaySpec.trim().isEmpty())
                ? virtualDisplaySpec.trim()
                : "1280x800/200";
    }

    public String buildServerCommand(int scid) {
        return buildServerCommand(scid, 0);
    }

    public String buildServerCommand(int scid, int resolvedDisplayId) {
        StringBuilder cmd = new StringBuilder();
        cmd.append("CLASSPATH=").append(REMOTE_RUN_SERVER_PATH)
                .append(" app_process / com.genymobile.scrcpy.Server ").append(SCRCPY_VERSION)
                .append(" scid=").append(String.format(Locale.US, "%08x", scid))
                .append(" log_level=info")
                .append(" cleanup=true")
                .append(" tunnel_forward=true")
                .append(" video=true")
                .append(" audio=false")
                .append(" control=true")
                .append(" video_codec=h264")
                .append(" video_bit_rate=").append(bitRate)
                .append(" max_fps=").append(maxFps)
                .append(" clipboard_autosync=false")
                .append(" send_device_meta=false")
                .append(" send_dummy_byte=false")
                .append(" send_stream_meta=true")
                .append(" send_frame_meta=true");

        if (videoCodecOptions != null && !videoCodecOptions.trim().isEmpty()) {
            cmd.append(" video_codec_options=").append(videoCodecOptions.trim());
        }
        if (videoEncoder != null && !videoEncoder.trim().isEmpty()) {
            cmd.append(" video_encoder=").append(videoEncoder.trim());
        }

        if (mode == MODE_OVERLAY_DISPLAY) {
            cmd.append(" display_id=").append(resolvedDisplayId)
                    .append(" display_ime_policy=local")
                    .append(" power_on=true");
        } else if (mode == MODE_VIRTUAL_DISPLAY) {
            cmd.append(" new_display=").append(getDisplaySpecOrDefault())
                    .append(" vd_system_decorations=true")
                    .append(" vd_destroy_content=true")
                    .append(" display_ime_policy=local")
                    .append(" power_on=false");
        } else {
            if (cropSpec != null && !cropSpec.trim().isEmpty()) {
                cmd.append(" crop=").append(cropSpec.trim());
            }
            if (maxSize > 0) {
                cmd.append(" max_size=").append(maxSize);
            }
            cmd.append(" power_on=true");
        }

        return cmd.toString();
    }
}
