package kat.respect.b2.auth;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;

public final class NativeGuard {

    private static volatile boolean loaded = false;
    private static volatile boolean active = false;

    private NativeGuard() {}

    public static synchronized void init() {
        if (!AuthConfig.isDrmEnabled()) return;
        if (active) return;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("linux")) {
            // Native HotSpot ELF verification is tailored for Linux x86_64
            return;
        }

        try {
            loadNativeLibrary();
            loaded = true;
            boolean ok = verifyHotSpotIntegrity();
            if (!ok) {
                EntanglementCore.poison();
                DrmProtection.halt();
            }
            active = true;
        } catch (Throwable t) {
            System.err.println("[respect-native] Native guard failed to initialize: " + t.getMessage());
        }
    }

    private static void loadNativeLibrary() throws Exception {
        // 1. Try extracting from bundled resources
        String resourcePath = "/assets/respect/natives/librespect_guard.so";
        try (InputStream in = NativeGuard.class.getResourceAsStream(resourcePath)) {
            if (in != null) {
                Path tmpDir = Path.of(System.getProperty("java.io.tmpdir"), ".respect-guard");
                Files.createDirectories(tmpDir);
                Path tmpLib = tmpDir.resolve("librespect_guard.so");
                if (Files.exists(tmpLib)) {
                    try {
                        Files.setPosixFilePermissions(tmpLib, PosixFilePermissions.fromString("rwx------"));
                        Files.deleteIfExists(tmpLib);
                    } catch (Throwable ignored) {}
                }
                try (OutputStream out = Files.newOutputStream(tmpLib)) {
                    in.transferTo(out);
                }
                try {
                    Files.setPosixFilePermissions(tmpLib, PosixFilePermissions.fromString("r-x------"));
                } catch (Throwable ignored) {}
                System.load(tmpLib.toAbsolutePath().toString());
                return;
            }
        }

        // 2. Fallback to local dev build
        Path devLib = Path.of("native/build/librespect_guard.so");
        if (Files.exists(devLib)) {
            System.load(devLib.toAbsolutePath().toString());
            return;
        }

        Path altDevLib = Path.of("../native/build/librespect_guard.so");
        if (Files.exists(altDevLib)) {
            System.load(altDevLib.toAbsolutePath().toString());
            return;
        }

        throw new IllegalStateException("Native library librespect_guard.so not found in resources or dev paths");
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static native boolean verifyHotSpotIntegrity();
}
