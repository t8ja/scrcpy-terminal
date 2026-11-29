package com.pixi3.scrcpy.core;

import java.io.Serializable;
import java.util.Locale;

/**
 * Immutable-style configuration for a Pixi 3 -> Samsung S10 scrcpy v5.0.1 session.
 */
public final class StreamConfig implements Serializable {

    public static final String SCRCPY_VERSION = "5.0.1";
    public static final String REMOTE_SERVER_PATH = "/data/local/tmp/scrcpy-server-" + SCRCPY_VERSION + ".jar";

    public static final int MODE_VIRTUAL_DISPLAY = 0; // Mode B: new_display=1280x800/200 (default)
    public static final int MODE_CROPPED_MIRROR = 1;  // Mode A: crop=1440:2304:0:0 + max_size=1280

    public String host = "192.168.43.1";
    public int port = 5555;
    public int mode = MODE_VIRTUAL_DISPLAY;
    public String virtualDisplaySpec = "1280x800/200";
    public String cropSpec = "1440:2304:0:0";
    public int maxSize = 1280;
    public int bitRate = 3_000_000;
    public int maxFps = 40;
    public String videoCodecOptions = "profile=1,i-frame-interval=2";
    public String videoEncoder = "";
    public boolean turnScreenOffInMirrorMode = true;
    public boolean lockLandscape = true;

    public String buildServerCommand(int scid) {
        StringBuilder cmd = new StringBuilder();
        cmd.append("CLASSPATH=").append(REMOTE_SERVER_PATH)
                .append(" app_process / com.genymobile.scrcpy.Server ").append(SCRCPY_VERSION)
                .append(" scid=").append(String.format(Locale.US, "%08x", scid))
                .append(" log_level=info")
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

        if (mode == MODE_VIRTUAL_DISPLAY) {
            String vd = (virtualDisplaySpec != null && !virtualDisplaySpec.trim().isEmpty())
                    ? virtualDisplaySpec.trim()
                    : "1280x800/200";
            cmd.append(" new_display=").append(vd)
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
