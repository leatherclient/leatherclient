package com.leatherclient.mod.dcp;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.EdECPrivateKeySpec;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.security.spec.XECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;

// Wire-compatible port of DogeGage Chat's web crypto (web/src/lib/crypto.ts), using only JDK
// primitives: X25519 + HKDF-SHA256 -> ChaCha20-Poly1305 for DMs, Ed25519 message signatures.
// Pure (no Minecraft classes) so it can be tested standalone against vectors from the TS code.
public final class DcpCrypto {
    private DcpCrypto() {}

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] INFO_CHAT = "dogegage-chat-v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] INFO_SIGNING = "dogegage-signing-v1".getBytes(StandardCharsets.UTF_8);

    // DM encryption

    // X25519(my private, their public) -> HKDF-SHA256(salt = none, info = "dogegage-chat-v1") -> 32 bytes
    public static byte[] deriveSharedSecret(String myPrivateKeyB64, String theirPublicKeyB64) throws Exception {
        byte[] priv = Base64.getDecoder().decode(myPrivateKeyB64);
        byte[] pub = Base64.getDecoder().decode(theirPublicKeyB64);
        KeyFactory kf = KeyFactory.getInstance("X25519");
        KeyAgreement ka = KeyAgreement.getInstance("X25519");
        ka.init(kf.generatePrivate(new XECPrivateKeySpec(NamedParameterSpec.X25519, priv)));
        ka.doPhase(kf.generatePublic(new XECPublicKeySpec(NamedParameterSpec.X25519, decodeU(pub))), true);
        return hkdf(ka.generateSecret(), INFO_CHAT, 32);
    }

    // base64(nonce[12] || ciphertext || tag[16])
    public static String encryptMessage(String plaintext, byte[] sharedSecret) throws Exception {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        Cipher cipher = Cipher.getInstance("ChaCha20-Poly1305");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sharedSecret, "ChaCha20"), new IvParameterSpec(nonce));
        byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[nonce.length + ct.length];
        System.arraycopy(nonce, 0, out, 0, nonce.length);
        System.arraycopy(ct, 0, out, nonce.length, ct.length);
        return Base64.getEncoder().encodeToString(out);
    }

    // Returns null when the message can't be decrypted (wrong key, tampered, malformed).
    public static String decryptMessage(String encryptedB64, byte[] sharedSecret) {
        try {
            byte[] combined = Base64.getDecoder().decode(encryptedB64);
            if (combined.length < 12 + 16) return null;
            Cipher cipher = Cipher.getInstance("ChaCha20-Poly1305");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(sharedSecret, "ChaCha20"),
                    new IvParameterSpec(Arrays.copyOfRange(combined, 0, 12)));
            return new String(cipher.doFinal(combined, 12, combined.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    // Signatures

    public static final class Signed {
        public final String signature;          // base64, 64 bytes
        public final String signingPublicKey;   // base64, 32 bytes
        Signed(String s, String k) { signature = s; signingPublicKey = k; }
    }

    // Signing key = HKDF(my X25519 private key, info = "dogegage-signing-v1") used as an Ed25519 seed.
    // Signed payload = JSON.stringify(['dogegage-message-v1', chatId, content, type, replyToId, clientMessageId]).
    public static Signed signMessage(String myPrivateKeyB64, String chatId, String content, String type,
                                     String replyToId, String clientMessageId) throws Exception {
        byte[] seed = hkdf(Base64.getDecoder().decode(myPrivateKeyB64), INFO_SIGNING, 32);
        String payload = "[" + jsonString("dogegage-message-v1") + "," + jsonString(chatId) + "," + jsonString(content) + ","
                + jsonString(type) + "," + (replyToId == null ? "null" : jsonString(replyToId)) + "," + jsonString(clientMessageId) + "]";
        Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(KeyFactory.getInstance("Ed25519").generatePrivate(new EdECPrivateKeySpec(NamedParameterSpec.ED25519, seed)));
        sig.update(payload.getBytes(StandardCharsets.UTF_8));
        return new Signed(Base64.getEncoder().encodeToString(sig.sign()),
                Base64.getEncoder().encodeToString(ed25519PublicKey(seed)));
    }

    // Minimal JSON string escaping matching JS JSON.stringify for the characters that can occur.
    static String jsonString(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                case '\b': b.append("\\b"); break;
                case '\f': b.append("\\f"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    // primitives

    // RFC 5869 with an empty salt (= 32 zero bytes for SHA-256), same as noble's hkdf(sha256, ikm, undefined, info, len).
    static byte[] hkdf(byte[] ikm, byte[] info, int length) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] out = new byte[length];
        byte[] t = new byte[0];
        int pos = 0;
        for (int counter = 1; pos < length; counter++) {
            mac.update(t);
            mac.update(info);
            mac.update((byte) counter);
            t = mac.doFinal();
            int n = Math.min(t.length, length - pos);
            System.arraycopy(t, 0, out, pos, n);
            pos += n;
        }
        return out;
    }

    // X25519 public keys are little-endian u-coordinates with the top bit masked (RFC 7748).
    private static BigInteger decodeU(byte[] pub) {
        byte[] le = pub.clone();
        le[31] &= 0x7F;
        return new BigInteger(1, reverse(le));
    }

    private static byte[] reverse(byte[] a) {
        byte[] r = new byte[a.length];
        for (int i = 0; i < a.length; i++) r[i] = a[a.length - 1 - i];
        return r;
    }

    // The JDK signs with an Ed25519 seed but can't derive its public key, and DCP wants the
    // signing public key alongside each signature, so compute A = a*B on edwards25519 directly.
    private static final BigInteger P = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger D = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger BX = new BigInteger("15112221349535400772501151409588531511454012693041857206046113283949847762202");
    private static final BigInteger BY = new BigInteger("46316835694926478169428394003475163141307993866256225615783033603165251855960");

    static byte[] ed25519PublicKey(byte[] seed) throws Exception {
        byte[] h = MessageDigest.getInstance("SHA-512").digest(seed);
        byte[] a = Arrays.copyOfRange(h, 0, 32);
        a[0] &= (byte) 248;
        a[31] &= 127;
        a[31] |= 64;
        BigInteger scalar = new BigInteger(1, reverse(a));

        BigInteger[] result = {BigInteger.ZERO, BigInteger.ONE}; // neutral element
        BigInteger[] addend = {BX, BY};
        for (int i = 0; i < 255; i++) {
            if (scalar.testBit(i)) result = add(result, addend);
            addend = add(addend, addend);
        }
        byte[] enc = reverse(toFixed(result[1], 32));
        if (result[0].testBit(0)) enc[31] |= (byte) 0x80;
        return enc;
    }

    private static BigInteger[] add(BigInteger[] p, BigInteger[] q) {
        BigInteger x1 = p[0], y1 = p[1], x2 = q[0], y2 = q[1];
        BigInteger dxy = D.multiply(x1).multiply(x2).multiply(y1).multiply(y2).mod(P);
        BigInteger x3 = x1.multiply(y2).add(x2.multiply(y1)).multiply(BigInteger.ONE.add(dxy).modInverse(P)).mod(P);
        BigInteger y3 = y1.multiply(y2).add(x1.multiply(x2)).multiply(BigInteger.ONE.subtract(dxy).mod(P).modInverse(P)).mod(P);
        return new BigInteger[]{x3, y3};
    }

    private static byte[] toFixed(BigInteger v, int len) {
        byte[] raw = v.toByteArray(); // big-endian, may have a leading 0 byte
        byte[] out = new byte[len];
        int copy = Math.min(raw.length, len);
        System.arraycopy(raw, raw.length - copy, out, len - copy, copy);
        return out;
    }
}
