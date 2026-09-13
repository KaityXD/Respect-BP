package kat.respect.b2.auth;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public final class DrmProtection {

    private static volatile boolean watchdogStarted = false;
    private static volatile boolean authorizedInjector = false;
    private static final Random RND = new Random();

    private DrmProtection() {}

    public static void setAuthorizedInjector(boolean auth) {
        authorizedInjector = auth;
    }

    public static void init() {
        applyJvmLockdowns();
        NativeGuard.init();
        checkOrHalt();
        startDispersedWatchdogs();
    }

    public static void checkOrHalt() {
        if (isSecurityViolationDetected()) {
            halt();
        }
    }

    private static void applyJvmLockdowns() {
        try {
            System.setProperty("jdk.attach.allowAttachSelf", "false");
        } catch (Throwable ignored) {}
    }

    public static boolean isSecurityViolationDetected() {
        try {
            if (NativeGuard.isLoaded() && !NativeGuard.verifyHotSpotIntegrity()) return true;
            if (isJvmDebugOrAgentPresent()) return true;
            if (isNativeDebuggerAttached()) return true;
            if (isInjectedLibraryPresent()) return true;
            if (isEnvironmentCompromised()) return true;
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isJvmDebugOrAgentPresent() {
        if (authorizedInjector) return false;
        try {
            RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
            List<String> args = runtime.getInputArguments();
            for (String arg : args) {
                String lower = arg.toLowerCase(Locale.ROOT);
                if (lower.contains("-agentlib:jdwp") ||
                    lower.contains("-xrunjdwp") ||
                    lower.contains("jdwp") ||
                    lower.contains("-xdebug") ||
                    lower.contains("-javaagent:") ||
                    lower.contains("bytebuddy") ||
                    lower.contains("recaf") ||
                    lower.contains("javassist") ||
                    lower.contains("instrument") ||
                    lower.contains("debugger")) {
                    return true;
                }
            }

            for (Thread t : Thread.getAllStackTraces().keySet()) {
                String name = t.getName().toLowerCase(Locale.ROOT);
                if (name.contains("jdwp") || name.contains("attach listener") || name.contains("instrumentation")) {
                    return true;
                }
            }

            // Check if Instrumentation class was loaded
            try {
                Class<?> inst = Class.forName("sun.instrument.InstrumentationImpl", false, ClassLoader.getSystemClassLoader());
                if (inst != null) return true;
            } catch (ClassNotFoundException ignored) {}

        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isNativeDebuggerAttached() {
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("linux")) {
                File status = new File("/proc/self/status");
                if (status.exists() && status.canRead()) {
                    try (BufferedReader reader = new BufferedReader(new FileReader(status))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (line.startsWith("TracerPid:")) {
                                String pidStr = line.substring(10).trim();
                                int pid = Integer.parseInt(pidStr);
                                if (pid > 0) return true; // Debugger attached (gdb, lldb, ptrace)
                                break;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isInjectedLibraryPresent() {
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("linux")) {
                Path maps = Path.of("/proc/self/maps");
                if (Files.exists(maps)) {
                    List<String> lines = Files.readAllLines(maps);
                    for (String line : lines) {
                        String lower = line.toLowerCase(Locale.ROOT);
                        if (lower.contains("frida") ||
                            lower.contains("gadget") ||
                            lower.contains("xposed") ||
                            lower.contains("libmemdump") ||
                            lower.contains("injector")) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isEnvironmentCompromised() {
        try {
            String ldPreload = System.getenv("LD_PRELOAD");
            if (ldPreload != null && !ldPreload.isBlank()) return true;

            String dyld = System.getenv("DYLD_INSERT_LIBRARIES");
            if (dyld != null && !dyld.isBlank()) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    public static void wipe(byte[] array) {
        if (array != null) {
            Arrays.fill(array, (byte) 0);
        }
    }

    public static void wipe(char[] array) {
        if (array != null) {
            Arrays.fill(array, '\0');
        }
    }

    public static void halt() {
        try {
            // Unhookable termination
            ProcessHandle.current().destroyForcibly();
        } catch (Throwable ignored) {}
        Runtime.getRuntime().halt(137);
    }

    private static synchronized void startDispersedWatchdogs() {
        if (watchdogStarted) return;
        watchdogStarted = true;

        // Thread 1: periodic check
        Thread w1 = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(3000 + RND.nextInt(2000));
                    if (isSecurityViolationDetected()) {
                        halt();
                    }
                } catch (InterruptedException e) {
                    halt();
                    break;
                } catch (Throwable ignored) {}
            }
        }, "Worker-Pool-Net-" + (RND.nextInt(8) + 1));
        w1.setDaemon(true);
        w1.setPriority(Thread.MIN_PRIORITY);
        w1.start();

        // Thread 2: alternate interval check
        Thread w2 = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(6000 + RND.nextInt(4000));
                    if (isSecurityViolationDetected()) {
                        halt();
                    }
                } catch (InterruptedException e) {
                    halt();
                    break;
                } catch (Throwable ignored) {}
            }
        }, "Worker-Pool-IO-" + (RND.nextInt(8) + 1));
        w2.setDaemon(true);
        w2.setPriority(Thread.MIN_PRIORITY);
        w2.start();
    }
}
