package com.pixi3.scrcpy;

import com.pixi3.scrcpy.adb.AdbKeyPair;
import com.pixi3.scrcpy.adb.AdbProtocol;
import com.pixi3.scrcpy.adb.Base64Util;
import com.pixi3.scrcpy.core.ScrcpyProtocol;
import com.pixi3.scrcpy.core.StreamConfig;
import com.pixi3.scrcpy.ui.GatewayUtil;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.*;

public class ProtocolAndAdbTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void testBase64RoundTrip() {
        byte[] raw = new byte[]{0, 1, 2, (byte) 0xFF, (byte) 0xAB, 0x42, 0x7F};
        String encoded = Base64Util.encodeNoWrap(raw);
        assertFalse(encoded.contains("\n"));
        assertArrayEquals(raw, Base64Util.decode(encoded));
    }

    @Test
    public void testAdbProtocolRoundTrip() throws Exception {
        byte[] openPkt = AdbProtocol.buildOpen(7, "localabstract:scrcpy_01234567");
        AdbProtocol.Message msg = AdbProtocol.Message.readFrom(new ByteArrayInputStream(openPkt));
        assertEquals(AdbProtocol.CMD_OPEN, msg.command);
        assertEquals(7, msg.arg0);
        assertEquals(0, msg.arg1);
        assertEquals(AdbProtocol.CMD_OPEN ^ 0xFFFFFFFF, msg.magic);
        assertEquals(0, msg.payload[msg.payload.length - 1]);
        assertEquals("localabstract:scrcpy_01234567", new String(msg.payload, 0, msg.payload.length - 1));
    }

    @Test
    public void testAdbKeyPairGenerationAndPersistence() throws Exception {
        File dir = tmp.newFolder();
        AdbKeyPair pair = AdbKeyPair.loadOrGenerate(dir);
        assertNotNull(pair.getPublicKeyString());
        assertTrue(pair.getPublicKeyString().endsWith(" pixi3@scrcpy"));

        String b64Part = pair.getPublicKeyString().split(" ")[0];
        byte[] rawPub = Base64Util.decode(b64Part);
        assertEquals(524, rawPub.length);
        int lenWords = ByteBuffer.wrap(rawPub, 0, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        assertEquals(64, lenWords);

        // Reload from disk and sign a 20-byte SHA-1 token
        AdbKeyPair reloaded = AdbKeyPair.loadOrGenerate(dir);
        assertEquals(pair.getPublicKeyString(), reloaded.getPublicKeyString());
        byte[] sig = reloaded.signToken(new byte[20]);
        assertEquals(256, sig.length);
    }

    @Test
    public void testScrcpyV5VideoStreamHeaders() throws Exception {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        ByteBuffer b = ByteBuffer.allocate(4 + 12 + 12 + 12).order(ByteOrder.BIG_ENDIAN);
        // 1. Codec ID
        b.putInt(ScrcpyProtocol.CODEC_ID_H264);
        // 2. Session Meta (1280 x 800, clientResize=false)
        b.putInt((int) (ScrcpyProtocol.PACKET_FLAG_SESSION >>> 32));
        b.putInt(1280);
        b.putInt(800);
        // 3. Config packet (size = 24)
        b.putLong(ScrcpyProtocol.PACKET_FLAG_CONFIG);
        b.putInt(24);
        // 4. Keyframe packet (pts = 123456, size = 4096)
        b.putLong(ScrcpyProtocol.PACKET_FLAG_KEY_FRAME | 123456L);
        b.putInt(4096);
        wire.write(b.array());

        ByteArrayInputStream in = new ByteArrayInputStream(wire.toByteArray());
        assertEquals(ScrcpyProtocol.CODEC_ID_H264, ScrcpyProtocol.readVideoCodecId(in));

        byte[] scratch = new byte[12];
        ScrcpyProtocol.PacketHeader hdr = new ScrcpyProtocol.PacketHeader();

        ScrcpyProtocol.readPacketHeader(in, scratch, hdr);
        assertTrue(hdr.isSessionMeta);
        assertEquals(1280, hdr.width);
        assertEquals(800, hdr.height);

        ScrcpyProtocol.readPacketHeader(in, scratch, hdr);
        assertFalse(hdr.isSessionMeta);
        assertTrue(hdr.isConfig);
        assertFalse(hdr.isKeyFrame);
        assertEquals(24, hdr.packetSize);

        ScrcpyProtocol.readPacketHeader(in, scratch, hdr);
        assertFalse(hdr.isSessionMeta);
        assertFalse(hdr.isConfig);
        assertTrue(hdr.isKeyFrame);
        assertEquals(123456L, hdr.ptsUs);
        assertEquals(4096, hdr.packetSize);
    }

    @Test
    public void testScrcpyV5ControlSerialization() {
        byte[] touch = ScrcpyProtocol.buildInjectTouchEvent(0, 42L, 640, 400, 1280, 800, 1.0f, 0, 0);
        assertEquals(32, touch.length);
        ByteBuffer bb = ByteBuffer.wrap(touch).order(ByteOrder.BIG_ENDIAN);
        assertEquals(ScrcpyProtocol.TYPE_INJECT_TOUCH_EVENT, bb.get() & 0xFF);
        assertEquals(0, bb.get() & 0xFF);
        assertEquals(42L, bb.getLong());
        assertEquals(640, bb.getInt());
        assertEquals(400, bb.getInt());
        assertEquals(1280, bb.getShort() & 0xFFFF);
        assertEquals(800, bb.getShort() & 0xFFFF);
        assertEquals(0xFFFF, bb.getShort() & 0xFFFF);
        assertEquals(0, bb.getInt());
        assertEquals(0, bb.getInt());

        byte[] key = ScrcpyProtocol.buildInjectKeycode(0, 4, 0, 0);
        assertEquals(14, key.length);
        ByteBuffer kb = ByteBuffer.wrap(key).order(ByteOrder.BIG_ENDIAN);
        assertEquals(ScrcpyProtocol.TYPE_INJECT_KEYCODE, kb.get() & 0xFF);
        assertEquals(0, kb.get() & 0xFF);
        assertEquals(4, kb.getInt());
        byte[] startApp = ScrcpyProtocol.buildStartApp("org.mozilla.firefox");
        assertEquals(2 + "org.mozilla.firefox".length(), startApp.length);
        assertEquals(ScrcpyProtocol.TYPE_START_APP, startApp[0] & 0xFF);
        assertEquals("org.mozilla.firefox".length(), startApp[1] & 0xFF);
    }

    @Test
    public void testStreamConfigCommandsAndParsers() {
        StreamConfig cfg = new StreamConfig();
        // Default is Mode C (Overlay Display) with blank codec options, 30 fps, and OLED Off unchecked
        assertEquals("", cfg.videoCodecOptions);
        assertFalse(cfg.turnScreenOff);
        String cmdC = cfg.buildServerCommand(0x12345678, 3);
        assertTrue(cmdC.contains("CLASSPATH=" + StreamConfig.REMOTE_RUN_SERVER_PATH));
        assertTrue(cmdC.contains("cleanup=true"));
        assertTrue(cmdC.contains("display_id=3"));
        assertFalse(cmdC.contains("video_codec_options="));

        cfg.mode = StreamConfig.MODE_VIRTUAL_DISPLAY;
        String cmdB = cfg.buildServerCommand(0x12345678);
        assertTrue(cmdB.contains("com.genymobile.scrcpy.Server 5.0.1"));
        assertTrue(cmdB.contains("cleanup=true"));
        assertTrue(cmdB.contains("scid=12345678"));
        assertTrue(cmdB.contains("new_display=1280x800/200"));
        assertTrue(cmdB.contains("display_ime_policy=local"));
        assertTrue(cmdB.contains("power_on=false"));

        cfg.mode = StreamConfig.MODE_CROPPED_MIRROR;
        String cmdA = cfg.buildServerCommand(0x000000ff);
        assertTrue(cmdA.contains("cleanup=true"));
        assertTrue(cmdA.contains("scid=000000ff"));
        assertTrue(cmdA.contains("crop=1440:2304:0:0"));
        assertTrue(cmdA.contains("max_size=1024"));

        // Overlay display ID parser
        String displayList = "List of displays:\n    --display-id=0    (1440x3040)\n    --display-id=4    (1280x800)\n";
        assertEquals(4, com.pixi3.scrcpy.core.ScrcpySession.parseOverlayDisplayId(displayList, "1280x800"));

        // App list parser
        String appList = "List of apps:\n * Settings                       com.android.settings\n - Firefox                        org.mozilla.firefox\n";
        java.util.List<com.pixi3.scrcpy.core.ScrcpySession.AppEntry> apps =
                com.pixi3.scrcpy.core.ScrcpySession.parseAppList(appList);
        assertEquals(2, apps.size());
        assertEquals("com.android.settings", apps.get(0).packageName);
        assertEquals("org.mozilla.firefox", apps.get(1).packageName);

        // 192.168.43.1 in little-endian int = 0x012BA8C0
        assertEquals("192.168.43.1", GatewayUtil.formatLittleEndianIpv4(0x012BA8C0));
    }
}
