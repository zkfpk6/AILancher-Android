package chinggu.pcremote;

import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 端到端加密（与Windows e2e.js 同构，逐字段一致）：
 *   P-256 ECDH → HKDF-SHA256(salt = 配对码 UTF-8) → AES-256-GCM
 *   握手：hi(epk,n,bin:1,k) → hi(epk,n,cr) → ok(ci)
 *   数据帧：IV(12B = 4×0x00 ‖ counter BE64) ‖ 密文 ‖ tag(16B)，每方向独立计数器 + 1024 滑动窗口。
 * 内层帧：JSON，或 0x00 | u32 BE headerLen | header JSON | payload（screen 的 JPEG）。
 */
final class E2e {
    static final String PROTOCOL = "ailauncher-direct-e2e/v1";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final SecureRandom RNG = new SecureRandom();

    // SubjectPublicKeyInfo 头：id-ecPublicKey + prime256v1，后面接 65 字节未压缩点
    private static final byte[] SPKI_P256 = new byte[]{
            0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2A, (byte) 0x86, 0x48, (byte) 0xCE, 0x3D, 0x02, 0x01,
            0x06, 0x08, 0x2A, (byte) 0x86, 0x48, (byte) 0xCE, 0x3D, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00
    };

    static final class Inner {
        JSONObject json;
        byte[] payload;
    }

    private KeyPair eph;
    private byte[] myNonce;
    private byte[] c2sKey;
    private byte[] s2cKey;
    private byte[] confirmI;
    private byte[] confirmR;
    private boolean ready;

    private long sendCounter = 0;
    private long recvNext = 0;
    private final long[] recvSeen = new long[16];

    boolean isReady() { return ready; }

    /* ------------------------------------------------------------ 握手 */

    /** 手机侧第一条消息（明文 JSON）。 */
    String hi(String code) throws Exception {
        eph = generate();
        myNonce = random(16);
        JSONObject o = new JSONObject();
        o.put("t", "hi");
        o.put("epk", b64u(pubRaw(eph.getPublic())));
        o.put("n", b64u(myNonce));
        o.put("bin", 1);
        o.put("k", b64u(pairingCheck(code, myNonce)));
        return o.toString();
    }

    /** 处理电脑回的 hi：派生密钥并校验 cr。校验通过后返回要发回的 ok 文本。 */
    String acceptHi(JSONObject msg, String code) throws Exception {
        byte[] peerPub = b64uDecode(msg.getString("epk"));
        byte[] peerNonce = b64uDecode(msg.getString("n"));
        byte[] shared = sharedSecret(eph.getPrivate(), peerPub);
        byte[] transcript = sha256(concat(
                PROTOCOL.getBytes(UTF8), pubRaw(eph.getPublic()), peerPub, myNonce, peerNonce));
        byte[] salt = code.getBytes(UTF8);
        c2sKey = hkdf(shared, salt, concat("c2s|".getBytes(UTF8), transcript));
        s2cKey = hkdf(shared, salt, concat("s2c|".getBytes(UTF8), transcript));
        confirmR = hkdf(shared, salt, concat("confirm-r|".getBytes(UTF8), transcript));
        confirmI = hkdf(shared, salt, concat("confirm-i|".getBytes(UTF8), transcript));

        byte[] cr = b64uDecode(msg.optString("cr", ""));
        if (!timingSafeEqual(cr, confirmR)) {
            throw new IllegalStateException("auth-failed");
        }
        JSONObject ok = new JSONObject();
        ok.put("t", "ok");
        ok.put("ci", b64u(confirmI));
        return ok.toString();
    }

    void markReady() {
        ready = true;
        sendCounter = 0;
        recvNext = 0;
        Arrays.fill(recvSeen, 0L);
    }

    /** 电脑回 err（如 pairing-replaced）：验证 proof 后抛出对应异常。 */
    void handleErr(JSONObject msg, String code) throws Exception {
        String m = msg.optString("message", "");
        if ("pairing-replaced".equals(m) && msg.has("proof")) {
            byte[] expected = proof(code, myNonce);
            if (timingSafeEqual(b64uDecode(msg.optString("proof", "")), expected)) {
                throw new IllegalStateException("pairing-replaced");
            }
        }
        throw new IllegalStateException("对方拒绝握手：" + (m.isEmpty() ? "unknown" : m));
    }

    /* ------------------------------------------------------------ 数据帧 */

    byte[] seal(byte[] plaintext) throws Exception {
        long counter = sendCounter++;
        byte[] nonce = counterNonce(counter);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(c2sKey, "AES"), new GCMParameterSpec(128, nonce));
        byte[] ct = c.doFinal(plaintext);
        byte[] out = new byte[12 + ct.length];
        System.arraycopy(nonce, 0, out, 0, 12);
        System.arraycopy(ct, 0, out, 12, ct.length);
        return out;
    }

    byte[] open(byte[] frame) throws Exception {
        if (frame.length < 28) throw new IllegalArgumentException("E2E 帧太短");
        long counter = readCounter(frame);
        if (!fresh(counter)) return null;
        byte[] nonce = Arrays.copyOfRange(frame, 0, 12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(s2cKey, "AES"), new GCMParameterSpec(128, nonce));
        byte[] pt = c.doFinal(frame, 12, frame.length - 12);
        if (!fresh(counter)) return null;
        accept(counter);
        return pt;
    }

    private boolean fresh(long c) {
        if (c >= recvNext) return true;
        if (recvNext - c > 1024) return false;
        int i = (int) (c & 1023);
        return (recvSeen[i >>> 6] & (1L << (i & 63))) == 0;
    }

    private void accept(long c) {
        if (c >= recvNext) {
            long skipped = c - recvNext;
            if (skipped >= 1024) {
                Arrays.fill(recvSeen, 0L);
            } else {
                int i = (int) (recvNext & 1023);
                for (long n = skipped; n > 0; n--) {
                    recvSeen[i >>> 6] &= ~(1L << (i & 63));
                    i = (i + 1) & 1023;
                }
            }
            recvNext = c + 1;
        }
        int i = (int) (c & 1023);
        recvSeen[i >>> 6] |= 1L << (i & 63);
    }

    static byte[] counterNonce(long counter) {
        byte[] n = new byte[12];
        for (int i = 0; i < 8; i++) n[11 - i] = (byte) ((counter >>> (8 * i)) & 0xFF);
        return n;
    }

    static long readCounter(byte[] frame) {
        long v = 0;
        for (int i = 0; i < 8; i++) v = (v << 8) | (frame[4 + i] & 0xFFL);
        return v;
    }

    /* ------------------------------------------------------------ 内层帧 */

    static byte[] encodeJson(JSONObject o) {
        return o.toString().getBytes(UTF8);
    }

    static Inner decodeInner(byte[] pt) throws Exception {
        Inner out = new Inner();
        if (pt.length >= 5 && pt[0] == 0) {
            int headLen = ((pt[1] & 0xFF) << 24) | ((pt[2] & 0xFF) << 16) | ((pt[3] & 0xFF) << 8) | (pt[4] & 0xFF);
            if (headLen <= 0 || 5 + headLen > pt.length) throw new IllegalArgumentException("内层帧头截断");
            JSONObject head = new JSONObject(new String(pt, 5, headLen, UTF8));
            String bin = head.optString("$", "");
            head.remove("$");
            byte[] payload = Arrays.copyOfRange(pt, 5 + headLen, pt.length);
            if ("s".equals(bin)) head.put("s", new String(payload, UTF8));
            else head.put("b", payload);
            out.json = head;
            out.payload = payload;
            return out;
        }
        JSONObject o = new JSONObject(new String(pt, UTF8));
        if (o.has("b") && o.opt("b") instanceof String) {
            o.put("b", b64uDecode(o.optString("b", "")));
        }
        out.json = o;
        return out;
    }

    /* ------------------------------------------------------------ 派生 / 工具 */

    static String routingToken(String code) {
        try {
            byte[] okm = hkdf(code.getBytes(UTF8), (PROTOCOL + "/routing").getBytes(UTF8), new byte[0]);
            return b64u(Arrays.copyOf(okm, 16));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static byte[] proof(String code, byte[] nonce) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(code.getBytes(UTF8), "HmacSHA256"));
        mac.update("pcremote-pairing-replaced".getBytes(UTF8));
        return mac.doFinal(nonce);
    }

    static byte[] pairingCheck(String code, byte[] nonce) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update("pcremote-pairing-check|".getBytes(UTF8));
        md.update(code.getBytes(UTF8));
        md.update(nonce);
        return md.digest();
    }

    static KeyPair generate() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"), RNG);
        return g.generateKeyPair();
    }

    static byte[] pubRaw(PublicKey pub) {
        java.security.interfaces.ECPublicKey ec = (java.security.interfaces.ECPublicKey) pub;
        byte[] out = new byte[65];
        out[0] = 0x04;
        copyFixed(ec.getW().getAffineX(), out, 1, 32);
        copyFixed(ec.getW().getAffineY(), out, 33, 32);
        return out;
    }

    static PublicKey parseRaw(byte[] raw) throws Exception {
        if (raw.length != 65 || raw[0] != 0x04) throw new IllegalArgumentException("公钥格式不对");
        byte[] spki = new byte[SPKI_P256.length + 65];
        System.arraycopy(SPKI_P256, 0, spki, 0, SPKI_P256.length);
        System.arraycopy(raw, 0, spki, SPKI_P256.length, 65);
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(spki));
    }

    static byte[] sharedSecret(PrivateKey priv, byte[] peerPub) throws Exception {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(priv);
        ka.doPhase(parseRaw(peerPub), true);
        return ka.generateSecret();
    }

    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        byte[] realSalt = (salt == null || salt.length == 0) ? new byte[32] : salt;
        mac.init(new SecretKeySpec(realSalt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        mac.update(info);
        mac.update((byte) 0x01);
        return mac.doFinal();
    }

    static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static byte[] random(int n) {
        byte[] a = new byte[n];
        RNG.nextBytes(a);
        return a;
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    static boolean timingSafeEqual(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        int diff = 0;
        for (int i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
        return diff == 0;
    }

    static String b64u(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    static byte[] b64uDecode(String s) {
        if (s == null) return new byte[0];
        String t = s.replace('-', '+').replace('_', '/');
        int pad = (4 - (t.length() % 4)) % 4;
        for (int i = 0; i < pad; i++) t += "=";
        return Base64.decode(t, Base64.DEFAULT);
    }

    private static void copyFixed(java.math.BigInteger v, byte[] out, int offset, int len) {
        byte[] b = v.toByteArray();
        if (b.length > len) {
            System.arraycopy(b, b.length - len, out, offset, len);
        } else {
            System.arraycopy(b, 0, out, offset + (len - b.length), b.length);
        }
    }
}
