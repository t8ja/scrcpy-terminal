package com.pixi3.scrcpy.adb;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * RSA-2048 ADB authentication keypair generator, serializer, and signer.
 * Formats the public key in Android's 524-byte little-endian Montgomery RSAPublicKey structure.
 */
public final class AdbKeyPair {

    private static final int KEY_LENGTH_BITS = 2048;
    private static final int KEY_LENGTH_BYTES = KEY_LENGTH_BITS / 8;
    private static final int KEY_LENGTH_WORDS = KEY_LENGTH_BYTES / 4;

    // PKCS#1 v1.5 DigestInfo padding prefix for a 20-byte SHA-1 ADB auth token (256 - 20 = 236 bytes)
    public static final byte[] SIGNATURE_PADDING = new byte[]{
            (byte) 0x00, (byte) 0x01, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0x00, (byte) 0x30, (byte) 0x21, (byte) 0x30,
            (byte) 0x09, (byte) 0x06, (byte) 0x05, (byte) 0x2b, (byte) 0x0e, (byte) 0x03, (byte) 0x02, (byte) 0x1a,
            (byte) 0x05, (byte) 0x00, (byte) 0x04, (byte) 0x14
    };

    private final PrivateKey privateKey;
    private final String publicKeyString;

    public AdbKeyPair(PrivateKey privateKey, String publicKeyString) {
        this.privateKey = privateKey;
        this.publicKeyString = publicKeyString.trim();
    }

    public String getPublicKeyString() {
        return publicKeyString;
    }

    /**
     * Null-terminated ADB RSA public key payload sent in AUTH_TYPE_RSA_PUBLIC.
     */
    public byte[] getPublicKeyPayload() {
        byte[] raw = publicKeyString.getBytes(StandardCharsets.UTF_8);
        byte[] withNull = new byte[raw.length + 1];
        System.arraycopy(raw, 0, withNull, 0, raw.length);
        withNull[raw.length] = 0;
        return withNull;
    }

    public byte[] signToken(byte[] token) throws Exception {
        if (token == null || token.length == 0) {
            return new byte[]{0};
        }
        Cipher cipher = Cipher.getInstance("RSA/ECB/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, privateKey);
        cipher.update(SIGNATURE_PADDING);
        return cipher.doFinal(token);
    }

    public static AdbKeyPair loadOrGenerate(File dir) throws Exception {
        File privFile = new File(dir, "adbkey");
        File pubFile = new File(dir, "adbkey.pub");
        if (privFile.exists() && pubFile.exists()) {
            return read(pubFile, privFile);
        }
        AdbKeyPair generated = generate("pixi3@scrcpy");
        write(generated, pubFile, privFile);
        return generated;
    }

    public static AdbKeyPair generate(String comment) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(KEY_LENGTH_BITS);
        KeyPair pair = gen.generateKeyPair();
        byte[] adbPub = convertRsaPublicKeyToAdbFormat((RSAPublicKey) pair.getPublic());
        String pubStr = Base64Util.encodeNoWrap(adbPub) + " " + comment;
        return new AdbKeyPair(pair.getPrivate(), pubStr);
    }

    public static void write(AdbKeyPair pair, File pubFile, File privFile) throws IOException {
        try (FileOutputStream out = new FileOutputStream(pubFile)) {
            out.write((pair.publicKeyString + "\n").getBytes(StandardCharsets.UTF_8));
        }
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64Util.encodeNoWrap(pair.privateKey.getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        try (FileOutputStream out = new FileOutputStream(privFile)) {
            out.write(pem.getBytes(StandardCharsets.UTF_8));
        }
    }

    public static AdbKeyPair read(File pubFile, File privFile) throws Exception {
        String pubStr = new String(readAllBytes(pubFile), StandardCharsets.UTF_8).trim();
        String privPem = new String(readAllBytes(privFile), StandardCharsets.UTF_8)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] pkcs8 = Base64Util.decode(privPem);
        PrivateKey privateKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        return new AdbKeyPair(privateKey, pubStr);
    }

    private static byte[] readAllBytes(File file) throws IOException {
        byte[] data = new byte[(int) file.length()];
        try (FileInputStream in = new FileInputStream(file)) {
            int offset = 0;
            while (offset < data.length) {
                int r = in.read(data, offset, data.length - offset);
                if (r < 0) break;
                offset += r;
            }
        }
        return data;
    }

    /**
     * Converts an RSA-2048 public key into Android ADB's 524-byte RSAPublicKey struct:
     * uint32 len (64), uint32 n0inv, uint32 n[64], uint32 rr[64], uint32 exponent.
     */
    public static byte[] convertRsaPublicKeyToAdbFormat(RSAPublicKey pubkey) {
        BigInteger r32 = BigInteger.ZERO.setBit(32);
        BigInteger n = pubkey.getModulus();
        BigInteger r = BigInteger.ZERO.setBit(KEY_LENGTH_WORDS * 32);
        BigInteger rr = r.modPow(BigInteger.valueOf(2), n);
        BigInteger rem = n.remainder(r32);
        BigInteger n0inv = rem.modInverse(r32);

        int[] myN = new int[KEY_LENGTH_WORDS];
        int[] myRr = new int[KEY_LENGTH_WORDS];
        for (int i = 0; i < KEY_LENGTH_WORDS; i++) {
            BigInteger[] rrDiv = rr.divideAndRemainder(r32);
            rr = rrDiv[0];
            myRr[i] = rrDiv[1].intValue();

            BigInteger[] nDiv = n.divideAndRemainder(r32);
            n = nDiv[0];
            myN[i] = nDiv[1].intValue();
        }

        ByteBuffer bbuf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        bbuf.putInt(KEY_LENGTH_WORDS);
        bbuf.putInt(n0inv.negate().intValue());
        for (int w : myN) bbuf.putInt(w);
        for (int w : myRr) bbuf.putInt(w);
        bbuf.putInt(pubkey.getPublicExponent().intValue());
        return bbuf.array();
    }
}
