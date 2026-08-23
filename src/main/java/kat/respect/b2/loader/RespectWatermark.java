package kat.respect.b2.loader;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Strips the server's per-account watermark trailer from a module jar.
 *
 * <p>The server appends a {@code \n-----BEGIN RESPECT WATERMARK-----…END-----}
 * block to every jar before per-session encryption. It is invisible to
 * {@code ZipInputStream} (trailing bytes after the end-of-central-directory
 * record) and is removed here before the manifest hash is verified, so the
 * hash check still covers the original jar bytes exactly.
 */
final class RespectWatermark {

    private static final byte[] BEGIN = "\n-----BEGIN RESPECT WATERMARK-----".getBytes(StandardCharsets.UTF_8);
    private static final byte[] END = "-----END RESPECT WATERMARK-----\n".getBytes(StandardCharsets.UTF_8);

    private RespectWatermark() {
    }

    /** Returns the jar without the watermark trailer, or the input unchanged if none is present. */
    static byte[] strip(byte[] jar) {
        if (jar == null || jar.length < BEGIN.length + END.length) return jar;
        int endIdx = lastIndexOf(jar, END);
        if (endIdx < 0) return jar;
        int beginIdx = lastIndexOf(jar, BEGIN, endIdx);
        if (beginIdx < 0) return jar;
        return Arrays.copyOf(jar, beginIdx);
    }

    /** Extracts the watermark trailer text (for leak tracing), or null. */
    static String extract(byte[] jar) {
        if (jar == null) return null;
        int endIdx = lastIndexOf(jar, END);
        if (endIdx < 0) return null;
        int beginIdx = lastIndexOf(jar, BEGIN, endIdx);
        if (beginIdx < 0) return null;
        return new String(jar, beginIdx, endIdx + END.length - beginIdx, StandardCharsets.UTF_8);
    }

    private static int lastIndexOf(byte[] haystack, byte[] needle) {
        return lastIndexOf(haystack, needle, haystack.length);
    }

    private static int lastIndexOf(byte[] haystack, byte[] needle, int limit) {
        int maxStart = Math.min(limit, haystack.length) - needle.length;
        for (int i = maxStart; i >= 0; i--) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) return i;
        }
        return -1;
    }
}