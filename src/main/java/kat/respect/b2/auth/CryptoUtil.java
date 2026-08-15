package kat.respect.b2.auth;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * JDK-only crypto: AES-256-GCM, HKDF-SHA256 (manual RFC 5869), SHA-256,
 * Ed25519 verification, base64url.
 */
public final class CryptoUtil {

    public static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    public static final Base64.Decoder UNB64 = Base64.getUrlDecoder();

    public static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] sha256(String data) {
        return sha256(data.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(String data) {
        byte[] d = sha256(data);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // HMAC / HKDF
    // ------------------------------------------------------------------

    public static byte[] hmacSha256(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** HKDF-SHA256 per RFC 5869. */
    public static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) {
        byte[] prk = hmacSha256(salt.length == 0 ? new byte[32] : salt, ikm);
        byte[] t = new byte[0];
        byte[] out = new byte[length];
        int offset = 0;
        for (int i = 1; offset < length; i++) {
            byte[] block = new byte[t.length + info.length + 1];
            System.arraycopy(t, 0, block, 0, t.length);
            System.arraycopy(info, 0, block, t.length, info.length);
            block[block.length - 1] = (byte) i;
            t = hmacSha256(prk, block);
            int copy = Math.min(t.length, length - offset);
            System.arraycopy(t, 0, out, offset, copy);
            offset += copy;
        }
        return out;
    }

    // ------------------------------------------------------------------
    // AES-256-GCM (client side of the module delivery channel)
    // ------------------------------------------------------------------

    public static byte[] aesGcmDecrypt(byte[] key, byte[] iv, byte[] ciphertext) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, iv));
            cipher.updateAAD("respect-modules-v1".getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(ciphertext);
        } catch (Exception e) {
            throw new IllegalStateException("decrypt failed", e);
        }
    }

    public static byte[] aesGcmEncrypt(byte[] key, byte[] plaintext) {
        try {
            byte[] iv = new byte[12];
            new java.security.SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, iv));
            cipher.updateAAD("respect-modules-v1".getBytes(StandardCharsets.UTF_8));
            byte[] ct = cipher.doFinal(plaintext);
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("encrypt failed", e);
        }
    }

    // ------------------------------------------------------------------
    // Ed25519 verification (server authenticity)
    // ------------------------------------------------------------------

    private static final byte[] ED25519_SPKI_PREFIX = {
            0x30, 0x2A, 0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70, 0x03, 0x21, 0x00
    };

    public static PublicKey ed25519PublicKey(byte[] raw32) {
        try {
            byte[] spki = new byte[ED25519_SPKI_PREFIX.length + 32];
            System.arraycopy(ED25519_SPKI_PREFIX, 0, spki, 0, ED25519_SPKI_PREFIX.length);
            System.arraycopy(raw32, 0, spki, ED25519_SPKI_PREFIX.length, 32);
            return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(spki));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean verifyEd25519(PublicKey key, byte[] data, byte[] signature) {
        try {
            Signature sig = Signature.getInstance("Ed25519");
            sig.initVerify(key);
            sig.update(data);
            return sig.verify(signature);
        } catch (Exception e) {
            return false;
        }
    }

    private CryptoUtil() {
    }
}
