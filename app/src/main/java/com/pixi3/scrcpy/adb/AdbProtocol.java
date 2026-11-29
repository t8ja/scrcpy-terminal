package com.pixi3.scrcpy.adb;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * ADB wire protocol framing and SYNC sub-protocol helpers.
 */
public final class AdbProtocol {

    public static final int HEADER_LENGTH = 24;

    public static final int A_VERSION = 0x01000000;
    public static final int DEFAULT_MAX_PAYLOAD = 256 * 1024;

    public static final int CMD_SYNC = 0x434e5953;
    public static final int CMD_CNXN = 0x4e584e43;
    public static final int CMD_AUTH = 0x48545541;
    public static final int CMD_OPEN = 0x4e45504f;
    public static final int CMD_OKAY = 0x59414b4f;
    public static final int CMD_CLSE = 0x45534c43;
    public static final int CMD_WRTE = 0x45545257;

    public static final int AUTH_TYPE_TOKEN = 1;
    public static final int AUTH_TYPE_SIGNATURE = 2;
    public static final int AUTH_TYPE_RSA_PUBLIC = 3;

    public static final byte[] CONNECT_PAYLOAD = "host::\0".getBytes(StandardCharsets.UTF_8);

    private AdbProtocol() {}

    public static int computeChecksum(byte[] data, int offset, int length) {
        int sum = 0;
        for (int i = offset; i < offset + length; i++) {
            sum += (data[i] & 0xFF);
        }
        return sum;
    }

    public static byte[] buildMessage(int command, int arg0, int arg1, byte[] payload, int offset, int length) {
        byte[] packet = new byte[HEADER_LENGTH + length];
        ByteBuffer buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(command);
        buf.putInt(arg0);
        buf.putInt(arg1);
        buf.putInt(length);
        buf.putInt(length > 0 ? computeChecksum(payload, offset, length) : 0);
        buf.putInt(command ^ 0xFFFFFFFF);
        if (length > 0) {
            System.arraycopy(payload, offset, packet, HEADER_LENGTH, length);
        }
        return packet;
    }

    public static byte[] buildMessage(int command, int arg0, int arg1, byte[] payload) {
        if (payload == null) {
            return buildMessage(command, arg0, arg1, null, 0, 0);
        }
        return buildMessage(command, arg0, arg1, payload, 0, payload.length);
    }

    public static byte[] buildConnect() {
        return buildMessage(CMD_CNXN, A_VERSION, DEFAULT_MAX_PAYLOAD, CONNECT_PAYLOAD);
    }

    public static byte[] buildAuth(int type, byte[] data) {
        return buildMessage(CMD_AUTH, type, 0, data);
    }

    public static byte[] buildOpen(int localId, String destination) {
        byte[] destBytes = destination.getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[destBytes.length + 1];
        System.arraycopy(destBytes, 0, payload, 0, destBytes.length);
        payload[destBytes.length] = 0;
        return buildMessage(CMD_OPEN, localId, 0, payload);
    }

    public static byte[] buildOkay(int localId, int remoteId) {
        return buildMessage(CMD_OKAY, localId, remoteId, null);
    }

    public static byte[] buildClose(int localId, int remoteId) {
        return buildMessage(CMD_CLSE, localId, remoteId, null);
    }

    public static byte[] buildWrite(int localId, int remoteId, byte[] data, int offset, int length) {
        return buildMessage(CMD_WRTE, localId, remoteId, data, offset, length);
    }

    public static byte[] buildSyncHeader(String id, int arg) {
        byte[] hdr = new byte[8];
        byte[] idBytes = id.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(idBytes, 0, hdr, 0, 4);
        ByteBuffer.wrap(hdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(arg);
        return hdr;
    }

    public static void readFully(InputStream in, byte[] dst, int offset, int length) throws IOException {
        int remaining = length;
        int pos = offset;
        while (remaining > 0) {
            int read = in.read(dst, pos, remaining);
            if (read < 0) {
                throw new EOFException("Unexpected EOF while reading " + length + " bytes");
            }
            pos += read;
            remaining -= read;
        }
    }

    public static final class Message {
        public final int command;
        public final int arg0;
        public final int arg1;
        public final int dataLength;
        public final int dataCheck;
        public final int magic;
        public final byte[] payload;

        public Message(int command, int arg0, int arg1, int dataLength, int dataCheck, int magic, byte[] payload) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.dataLength = dataLength;
            this.dataCheck = dataCheck;
            this.magic = magic;
            this.payload = payload;
        }

        public static Message readFrom(InputStream in) throws IOException {
            byte[] header = new byte[HEADER_LENGTH];
            readFully(in, header, 0, HEADER_LENGTH);
            ByteBuffer buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            int cmd = buf.getInt();
            int arg0 = buf.getInt();
            int arg1 = buf.getInt();
            int dataLen = buf.getInt();
            int dataCheck = buf.getInt();
            int magic = buf.getInt();

            if (magic != (cmd ^ 0xFFFFFFFF)) {
                throw new IOException(String.format("Invalid ADB magic: cmd=0x%08x magic=0x%08x", cmd, magic));
            }
            if (dataLen < 0 || dataLen > 4 * 1024 * 1024) {
                throw new IOException("Invalid ADB payload length: " + dataLen);
            }

            byte[] payload = dataLen > 0 ? new byte[dataLen] : new byte[0];
            if (dataLen > 0) {
                readFully(in, payload, 0, dataLen);
            }
            return new Message(cmd, arg0, arg1, dataLen, dataCheck, magic, payload);
        }
    }
}
