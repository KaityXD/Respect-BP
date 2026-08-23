package kat.respect.b2.auth;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Opens the auth flow in a real terminal window, cross-platform.
 *
 * Strategy: write a small launcher script (exact java command, no quoting
 * issues), then ask the user's terminal emulator to run it:
 *
 *   Windows: Windows Terminal (wt) → cmd console fallback
 *   Linux:   kitty → ghostty → alacritty → konsole → gnome-terminal → xfce4-terminal → xterm
 *   macOS:   iTerm2 → Terminal.app (via osascript)
 */
public final class TerminalLauncher {

    /**
     * Spawns the auth terminal window. Returns the spawned process (null if no
     * terminal emulator could be started). The process stays alive as long as
     * the terminal window is open.
     */
    public static Process open(Path sessionFile, String javaCommand) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            Path parent = sessionFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (os.contains("win")) {
                Path script = (parent != null ? parent : Path.of(".")).resolve("auth-run.bat");
                Files.write(script, ("@echo off\r\n" + javaCommand + "\r\necho.\r\necho press any key to close\r\npause >nul\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                return launchWindows(script);
            } else if (os.contains("mac")) {
                Path script = (parent != null ? parent : Path.of(".")).resolve("auth-run.sh");
                Files.write(script, ("#!/bin/sh\n" + javaCommand + "\necho\necho press enter to close\nread _\n")
                        .getBytes(StandardCharsets.UTF_8));
                return launchMac(script);
            } else {
                Path script = (parent != null ? parent : Path.of(".")).resolve("auth-run.sh");
                Files.write(script, ("#!/bin/sh\n" + javaCommand + "\necho\necho press enter to close\nread _\n")
                        .getBytes(StandardCharsets.UTF_8));
                return launchLinux(script);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static Process launchWindows(Path script) {
        String scriptPath = script.toAbsolutePath().toString();
        List<String[]> candidates = new ArrayList<>();
        candidates.add(new String[]{"cmd.exe", "/c", "start", "\"Respect Auth\"", "wt.exe", "cmd.exe", "/k", "\"" + scriptPath + "\""});
        candidates.add(new String[]{"cmd.exe", "/c", "start", "\"Respect Auth\"", "cmd.exe", "/k", "\"" + scriptPath + "\""});
        candidates.add(new String[]{"cmd.exe", "/c", "start", "\"Respect Auth\"", "powershell.exe", "-NoExit", "-Command", "& '" + scriptPath.replace("'", "''") + "'"});
        for (String[] cmd : candidates) {
            Process p = trySpawn(cmd);
            if (p != null) return p;
        }
        return null;
    }

    private static Process launchLinux(Path script) {
        String scriptPath = script.toString();
        List<String[]> candidates = new ArrayList<>();
        candidates.add(new String[]{"kitty", "--title", "Respect", "sh", scriptPath});
        candidates.add(new String[]{"ghostty", "-e", "sh", scriptPath});
        candidates.add(new String[]{"alacritty", "-e", "sh", scriptPath});
        candidates.add(new String[]{"konsole", "-e", "sh", scriptPath});
        candidates.add(new String[]{"gnome-terminal", "--", "sh", scriptPath});
        candidates.add(new String[]{"xfce4-terminal", "-x", "sh", scriptPath});
        candidates.add(new String[]{"xterm", "-title", "Respect", "-e", "sh", scriptPath});
        candidates.add(new String[]{"x-terminal-emulator", "-e", "sh", scriptPath});
        for (String[] cmd : candidates) {
            Process p = trySpawn(cmd);
            if (p != null) return p;
        }
        return null;
    }

    private static Process launchMac(Path script) {
        String scriptPath = script.toString();
        Process p = trySpawn(new String[]{"osascript", "-e",
                "tell application \"Terminal\" to do script \"sh " + escapeAppleScript(scriptPath) + "\""});
        if (p != null) return p;
        return trySpawn(new String[]{"osascript", "-e",
                "tell application \"iTerm\" to create window with default profile command \"sh " + escapeAppleScript(scriptPath) + "\""});
    }

    private static String escapeAppleScript(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static Process trySpawn(String[] cmd) {
        try {
            Process p = new ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .directory(new File(System.getProperty("user.home")))
                    .start();
            // don't wait — the terminal app detaches itself
            p.getOutputStream().close();
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    /** Builds the java command the spawned terminal runs. */
    public static String buildJavaCommand(Path sessionFile, Path jarPath) {
        String javaExe = System.getProperty("java.home") + File.separator + "bin"
                + File.separator + (isWindows() ? "java.exe" : "java");
        String cp = jarPath != null && Files.isRegularFile(jarPath)
                ? jarPath.toString()
                : System.getProperty("java.class.path");
        return quote(javaExe) + " -cp " + quote(cp)
                + " kat.respect.b2.auth.AuthTerminal " + quote(sessionFile.toString());
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static String quote(String s) {
        return isWindows() ? "\"" + s.replace("\"", "\"\"") + "\"" : "\"" + s.replace("\"", "\\\"") + "\"";
    }

    private TerminalLauncher() {
    }
}
