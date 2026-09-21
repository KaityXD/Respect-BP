package kat.respect.b2.auth;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class Hwid {

    private static String cached;

    public static synchronized String get() {
        if (cached != null) return cached;
        List<String> parts = new ArrayList<>();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

        try {
            if (os.contains("win")) {
                String guid = run(new String[]{"reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid"});
                if (guid != null && !guid.isBlank()) parts.add(guid);

                String bios = run(new String[]{"reg", "query", "HKLM\\HARDWARE\\DESCRIPTION\\System\\BIOS", "/v", "BaseBoardSerialNumber"});
                if (bios != null && !bios.isBlank()) parts.add(bios);

                if (parts.isEmpty()) {
                    parts.add(run(new String[]{"powershell", "-NoProfile", "-NonInteractive", "-Command", "(Get-CimInstance Win32_ComputerSystemProduct).UUID"}));
                }
                if (parts.isEmpty()) {
                    parts.add(run(new String[]{"cmd", "/c", "wmic csproduct get uuid"}));
                    parts.add(run(new String[]{"cmd", "/c", "wmic diskdrive get serialnumber"}));
                }
            } else if (os.contains("mac")) {
                parts.add(run(new String[]{"sh", "-c", "ioreg -rd1 -c IOPlatformExpertDevice | awk '/IOPlatformUUID/ {print $3}'"}));
                parts.add(run(new String[]{"sh", "-c", "system_profiler SPHardwareDataType | awk '/Serial Number/ {print $4}'"}));
            } else {
                parts.add(readFile("/etc/machine-id"));
                parts.add(readFile("/sys/class/dmi/id/product_uuid"));
                parts.add(readFile("/sys/class/dmi/id/board_serial"));
                parts.add(run(new String[]{"sh", "-c", "cat /sys/class/net/*/address 2>/dev/null"}));
            }
        } catch (Exception ignored) {
        }

        parts.add(System.getProperty("user.name", ""));
        parts.add(String.valueOf(Runtime.getRuntime().availableProcessors()));
        parts.add(System.getProperty("os.arch", ""));

        StringBuilder raw = new StringBuilder();
        for (String p : parts) {
            if (p != null && !p.isBlank()) raw.append(p.trim().toLowerCase(Locale.ROOT)).append('|');
        }

        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(raw.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) sb.append(String.format("%02x", b));
            cached = sb.toString();
        } catch (Exception e) {
            cached = raw.toString().hashCode() + "-fallback";
        }
        return cached;
    }

    private static String readFile(String path) {
        try {
            Path p = Path.of(path);
            if (!Files.exists(p)) return null;
            String content = Files.readString(p).trim();
            return content.isEmpty() ? null : content;
        } catch (Exception e) {
            return null;
        }
    }

    private static String run(String[] cmd) {
        try {
            Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty() && !line.toLowerCase(Locale.ROOT).contains("serialnumber") && !line.startsWith("HKEY_")) {
                        out.append(line).append(' ');
                    }
                }
            }
            if (!proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                proc.destroyForcibly();
            }
            return out.toString().trim();
        } catch (Exception e) {
            return null;
        }
    }

    private Hwid() {
    }
}
