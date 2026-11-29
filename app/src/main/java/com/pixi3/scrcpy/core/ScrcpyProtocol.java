package com.pixi3.scrcpy.core;

import com.pixi3.scrcpy.adb.AdbProtocol;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Exact wire-protocol parser and serializer for scrcpy-server v5.0.1.
 *
 * Video stream (send_device_meta=false, send_dummy_byte=false, send_stream_meta=true, send_frame_meta=true):
 *   1. Once at stream start: 4-byte big-endian codecId (0x68323634 = "h264", 0 = disabled, 1 = error).
 *   2. Repeating 12-byte big-endian packet headers:
 *      - If bit 63 (PACKET_FLAG_SESSION) is set:
 *          int flags (high 32 bits, bit 31 = 1, bit 0 = isClientResize)
 *          int width
 *          int height
 *          (NO payload bytes follow.)
 *      - Else:
 *          long ptsAndFlags:
 *            bit 62 (PACKET_FLAG_CONFIG)    -> MediaCodec BUFFER_FLAG_CODEC_CONFIG (SPS/PPS)
 *            bit 61 (PACKET_FLAG_KEY_FRAME) -> MediaCodec BUFFER_FLAG_KEY_FRAME
 *            bits 0..60                     -> presentation timestamp in microseconds
 *          int packetSize                   -> exact number of H.264 bytes following
 */
public final class ScrcpyProtocol {

    public static final int CODEC_ID_H264 = 0x68323634; // "h264"

    public static final long PACKET_FLAG_SESSION = 1L << 63;
    public static final long PACKET_FLAG_CONFIG = 1L << 62;
    public static final long PACKET_FLAG_KEY_FRAME = 1L << 61;
    public static final long PTS_MASK = ~(PACKET_FLAG_SESSION | PACKET_FLAG_CONFIG | PACKET_FLAG_KEY_FRAME);

    public static final int TYPE_INJECT_KEYCODE = 0;
    public static final int TYPE_INJECT_TOUCH_EVENT = 2;
    public static final int TYPE_EXPAND_NOTIFICATION_PANEL = 5;
    public static final int TYPE_COLLAPSE_PANELS = 7;
    public static final int TYPE_SET_DISPLAY_POWER = 10;
    public static final int TYPE_ROTATE_DEVICE = 11;
    public static final int TYPE_START_APP = 16;
    public static final int TYPE_RESET_VIDEO = 17;

    private ScrcpyProtocol() {}

    public static int readVideoCodecId(InputStream in) throws IOException {
        byte[] buf = new byte[4];
        AdbProtocol.readFully(in, buf, 0, 4);
        return ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN).getInt();
    }

    public static final class PacketHeader {
        public boolean isSessionMeta;
        public boolean isClientResize;
        public int width;
        public int height;

        public boolean isConfig;
        public boolean isKeyFrame;
        public long ptsUs;
        public int packetSize;
    }

    public static void readPacketHeader(InputStream in, byte[] scratch12, PacketHeader out) throws IOException {
        AdbProtocol.readFully(in, scratch12, 0, 12);
        ByteBuffer bb = ByteBuffer.wrap(scratch12, 0, 12).order(ByteOrder.BIG_ENDIAN);
        int word0 = bb.getInt();
        int word1 = bb.getInt();
        int word2 = bb.getInt();

        if ((word0 & 0x80000000) != 0) {
            out.isSessionMeta = true;
            out.isClientResize = (word0 & 1) != 0;
            out.width = word1;
            out.height = word2;
            out.isConfig = false;
            out.isKeyFrame = false;
            out.ptsUs = 0L;
            out.packetSize = 0;
        } else {
            long ptsAndFlags = (((long) word0) << 32) | (word1 & 0xFFFFFFFFL);
            out.isSessionMeta = false;
            out.isClientResize = false;
            out.isConfig = (ptsAndFlags & PACKET_FLAG_CONFIG) != 0;
            out.isKeyFrame = (ptsAndFlags & PACKET_FLAG_KEY_FRAME) != 0;
            out.ptsUs = out.isConfig ? 0L : (ptsAndFlags & PTS_MASK);
            out.packetSize = word2;
        }
    }

    /**
     * Serializes a 32-byte big-endian TYPE_INJECT_TOUCH_EVENT packet.
     */
    public static byte[] buildInjectTouchEvent(
            int action,
            long pointerId,
            int x,
            int y,
            int screenWidth,
            int screenHeight,
            float pressure,
            int actionButton,
            int buttons
    ) {
        byte[] pkt = new byte[32];
        ByteBuffer bb = ByteBuffer.wrap(pkt).order(ByteOrder.BIG_ENDIAN);
        bb.put((byte) TYPE_INJECT_TOUCH_EVENT);
        bb.put((byte) (action & 0xFF));
        bb.putLong(pointerId);
        bb.putInt(x);
        bb.putInt(y);
        bb.putShort((short) (screenWidth & 0xFFFF));
        bb.putShort((short) (screenHeight & 0xFFFF));
        bb.putShort(floatToU16FixedPoint(pressure));
        bb.putInt(actionButton);
        bb.putInt(buttons);
        return pkt;
    }

    /**
     * Serializes a 14-byte big-endian TYPE_INJECT_KEYCODE packet.
     */
    public static byte[] buildInjectKeycode(int action, int keycode, int repeat, int metaState) {
        byte[] pkt = new byte[14];
        ByteBuffer bb = ByteBuffer.wrap(pkt).order(ByteOrder.BIG_ENDIAN);
        bb.put((byte) TYPE_INJECT_KEYCODE);
        bb.put((byte) (action & 0xFF));
        bb.putInt(keycode);
        bb.putInt(repeat);
        bb.putInt(metaState);
        return pkt;
    }

    /**
     * Serializes a 2-byte TYPE_SET_DISPLAY_POWER packet.
     */
    public static byte[] buildSetDisplayPower(boolean on) {
        return new byte[]{(byte) TYPE_SET_DISPLAY_POWER, (byte) (on ? 1 : 0)};
    }

    /**
     * Serializes a 1-byte parameterless control command (e.g., TYPE_ROTATE_DEVICE).
     */
    public static byte[] buildSimpleCommand(int type) {
        return new byte[]{(byte) type};
    }

    /**
     * Serializes a TYPE_START_APP packet: 1B type (16) + 1B UTF-8 length + UTF-8 app/package name.
     */
    public static byte[] buildStartApp(String name) {
        byte[] nameBytes = name.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int len = Math.min(255, nameBytes.length);
        byte[] pkt = new byte[2 + len];
        pkt[0] = (byte) TYPE_START_APP;
        pkt[1] = (byte) (len & 0xFF);
        System.arraycopy(nameBytes, 0, pkt, 2, len);
        return pkt;
    }

    public static short floatToU16FixedPoint(float value) {
        if (value <= 0f) return 0;
        if (value >= 1f) return (short) 0xFFFF;
        int scaled = (int) (value * 65536f);
        if (scaled >= 0xFFFF) return (short) 0xFFFF;
        return (short) scaled;
    }
}
