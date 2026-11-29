package com.pixi3.scrcpy.adb;

import java.io.ByteArrayOutputStream;

/**
 * Pure-Java Base64 encoder/decoder safe on Android API 21 (where java.util.Base64 does not exist)
 * and in plain JVM unit tests without android.util.Base64 stubs.
 */
public final class Base64Util {

    private static final char[] ENCODE_TABLE =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private static final int[] DECODE_TABLE = new int[128];

    static {
        for (int i = 0; i < DECODE_TABLE.length; i++) {
            DECODE_TABLE[i] = -1;
        }
        for (int i = 0; i < ENCODE_TABLE.length; i++) {
            DECODE_TABLE[ENCODE_TABLE[i]] = i;
        }
    }

    private Base64Util() {}

    public static String encodeNoWrap(byte[] data) {
        StringBuilder sb = new StringBuilder(((data.length + 2) / 3) * 4);
        int i = 0;
        while (i < data.length) {
            int b0 = data[i++] & 0xFF;
            int hasB1 = i < data.length ? 1 : 0;
            int b1 = hasB1 == 1 ? (data[i++] & 0xFF) : 0;
            int hasB2 = i < data.length ? 1 : 0;
            int b2 = hasB2 == 1 ? (data[i++] & 0xFF) : 0;

            int triple = (b0 << 16) | (b1 << 8) | b2;
            sb.append(ENCODE_TABLE[(triple >>> 18) & 0x3F]);
            sb.append(ENCODE_TABLE[(triple >>> 12) & 0x3F]);
            sb.append(hasB1 == 1 ? ENCODE_TABLE[(triple >>> 6) & 0x3F] : '=');
            sb.append(hasB2 == 1 ? ENCODE_TABLE[triple & 0x3F] : '=');
        }
        return sb.toString();
    }

    public static byte[] decode(String input) {
        ByteArrayOutputStream out = new ByteArrayOutputStream((input.length() * 3) / 4);
        int buf = 0;
        int bits = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '=' || c == '\n' || c == '\r' || c == ' ' || c == '\t') {
                continue;
            }
            if (c >= 128 || DECODE_TABLE[c] < 0) {
                throw new IllegalArgumentException("Invalid Base64 character: " + c);
            }
            buf = (buf << 6) | DECODE_TABLE[c];
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buf >>> bits) & 0xFF);
            }
        }
        return out.toByteArray();
    }
}
