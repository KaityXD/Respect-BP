package kat.respect.b2.auth;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.Arrays;
import java.util.List;

public final class DrmProtection {

    private static volatile boolean watchdogStarted = false;

    private DrmProtection() {}

    public static void init() {
        checkOrHalt();
        startWatchdog();
    }

    public static void checkOrHalt() {
        if (isDebuggerOrAgentPresent()) {
            halt();
        }
    }

    public static boolean isDebuggerOrAgentPresent() {
        try {
            RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
            List<String> args = runtime.getInputArguments();
            for (String arg : args) {
                String lower = arg.toLowerCase();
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
                String name = t.getName().toLowerCase();
                if (name.contains("jdwp") || name.contains("attach listener")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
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
            System.err.println("[respect-drm] Security violation detected. Process terminated.");
        } catch (Throwable ignored) {}
        Runtime.getRuntime().halt(1);
    }

    private static synchronized void startWatchdog() {
        if (watchdogStarted) return;
        watchdogStarted = true;

        Thread watchdog = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(5000);
                    if (isDebuggerOrAgentPresent()) {
                        halt();
                    }
                } catch (InterruptedException e) {
                    break;
                } catch (Throwable ignored) {
                }
            }
        }, "respect-drm-sentinel");
        watchdog.setDaemon(true);
        watchdog.setPriority(Thread.MIN_PRIORITY);
        watchdog.start();
    }
}
