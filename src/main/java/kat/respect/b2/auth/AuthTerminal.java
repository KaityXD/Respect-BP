package kat.respect.b2.auth;

import java.io.BufferedReader;
import java.io.Console;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Runs inside the terminal window the client spawns. Kryton-style flow:
 * banner + HWID, hidden key prompt, login, signed response verification, then
 * the session blob is written for the game process to pick up.
 *
 *   java -cp <mod jar> kat.respect.b2.auth.AuthTerminal <session file>
 *
 * Dependency-free: no Gson, because this process gets the plain mod jar on
 * its classpath and bundled deps are nested jars Fabric resolves only in-game.
 */
public final class AuthTerminal {

    private static final String RED = "\u001b[31m";
    private static final String GREEN = "\u001b[32m";
    private static final String YELLOW = "\u001b[33m";
    private static final String CYAN = "\u001b[36m";
    private static final String DIM = "\u001b[2m";
    private static final String BOLD = "\u001b[1m";
    private static final String RESET = "\u001b[0m";

    private static final String BANNER =
            RED + BOLD + "  ██████╗ ███████╗███████╗██████╗ ███████╗ ██████╗████████╗\n"
            + "  ██╔══██╗██╔════╝██╔════╝██╔══██╗██╔════╝██╔════╝╚══██╔══╝\n"
            + "  ██████╔╝█████╗  ███████╗██████╔╝█████╗  ██║        ██║\n"
            + "  ██╔══██╗██╔══╝  ╚════██║██╔═══╝ ██╔══╝  ██║        ██║\n"
            + "  ██║  ██║███████╗███████║██║     ███████╗╚██████╗   ██║\n"
            + "  ╚═╝  ╚═╝╚══════╝╚══════╝╚═╝     ╚══════╝ ╚═════╝   ╚═╝" + RESET;

    public static void main(String[] args) {
        Path sessionFile = args.length > 0 ? Path.of(args[0]) : defaultSessionFile();
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));

        System.out.println(BANNER);
        System.out.println();
        System.out.println(CYAN + "  respect b2 — premium license system" + RESET);
        System.out.println();

        String hwid = Hwid.get();
        System.out.println(YELLOW + "  [+] machine id: " + RESET + hwid);
        System.out.println();

        String savedUser = loadSavedUsername(sessionFile);

        while (true) {
            if (savedUser == null) {
                System.out.print(BOLD + "  [?] username: " + RESET);
            } else {
                System.out.print(BOLD + "  [?] username (" + CYAN + savedUser + RESET + BOLD + "): " + RESET);
            }
            String username = readLine(in);
            if (username == null) {
                System.out.println();
                System.out.println(RED + "  [!] no input available, exiting" + RESET);
                return;
            }
            username = username.trim().toLowerCase();
            if (username.isEmpty()) username = savedUser;
            if (username == null || username.isEmpty()) continue;
            if (username.equals("exit") || username.equals("quit")) {
                System.out.println("  bye");
                return;
            }

            System.out.print(BOLD + "  [?] password: " + RESET);
            String password = readHidden(in);
            if (password == null) {
                System.out.println();
                System.out.println(RED + "  [!] no input available, exiting" + RESET);
                return;
            }
            if (password.isEmpty()) continue;

            System.out.println(CYAN + "  [..] authenticating…" + RESET);
            long started = System.currentTimeMillis();
            LoginResult result = login(username, password, hwid);
            if (result.session != null) {
                SessionStore.save(sessionFile, result.session);
                saveUsername(sessionFile, username);
                System.out.println();
                System.out.println(GREEN + BOLD + "  [✓] welcome back, " + username + RESET
                        + " — plan: " + result.session.plan
                        + ", session until " + new java.util.Date(result.session.expiresAt));
                System.out.println(DIM + "  took " + (System.currentTimeMillis() - started) + "ms" + RESET);
                System.out.println();
                System.out.println("  the client is unlocking now — this window closes itself.");
                sleepSeconds(2);
                return;
            }

            System.out.println();
            System.out.println(RED + "  [✗] " + result.error + RESET);
            System.out.println("  re-enter your credentials, or type \"exit\"");
            System.out.println();
        }
    }

    private static void sleepSeconds(int seconds) {
        for (int i = seconds; i > 0; i--) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    // ---- remembered username (plain, low sensitivity, convenience only) ----

    private static Path userFile(Path sessionFile) {
        Path dir = sessionFile.getParent() != null ? sessionFile.getParent() : Path.of(".");
        return dir.resolve("last-user.txt");
    }

    private static String loadSavedUsername(Path sessionFile) {
        try {
            Path f = userFile(sessionFile);
            if (!Files.exists(f)) return null;
            String s = Files.readString(f).trim().toLowerCase();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    private static void saveUsername(Path sessionFile, String username) {
        try {
            Path f = userFile(sessionFile);
            if (f.getParent() != null) Files.createDirectories(f.getParent());
            Files.writeString(f, username, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    private static final class LoginResult {
        SessionStore.Session session;
        String error;

        LoginResult(SessionStore.Session s, String e) {
            session = s;
            error = e;
        }
    }

    private static LoginResult login(String username, String password, String hwid) {
        AuthClient.LoginResult r = AuthClient.login(username, password, hwid);
        return new LoginResult(r.session, r.error);
    }

    private static String readLine(BufferedReader in) {
        try {
            return in.readLine();
        } catch (Exception e) {
            return null;
        }
    }

    private static String readHidden(BufferedReader in) {
        Console console = System.console();
        if (console != null) {
            char[] chars = console.readPassword();
            return chars == null ? null : new String(chars);
        }
        try {
            return in.readLine();
        } catch (Exception e) {
            return null;
        }
    }

    private static Path defaultSessionFile() {
        return Path.of(System.getProperty("user.home"), ".respect", "session.bin");
    }

    private AuthTerminal() {
    }
}
