package com.pixi3.scrcpy.core;

import com.pixi3.scrcpy.adb.AdbProtocol;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Exact wire-protocol parser and serializer for scrcpy-server v5.0.1.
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

    public static byte[] buildSetDisplayPower(boolean on) {
        return new byte[]{(byte) TYPE_SET_DISPLAY_POWER, (byte) (on ? 1 : 0)};
    }

    public static byte[] buildSimpleCommand(int type) {
        return new byte[]{(byte) type};
    }

    public static short floatToU16FixedPoint(float value) {
        if (value <= 0f) return 0;
        if (value >= 1f) return (short) 0xFFFF;
        int scaled = (int) (value * 65536f);
        if (scaled >= 0xFFFF) return (short) 0xFFFF;
        return (short) scaled;
    }
}
