package kat.respect.b2.auth;

import java.io.BufferedReader;
import java.io.Console;
import java.io.InputStreamReader;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.Base64;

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

        if (AuthConfig.isDebuggerAttached() && !AuthConfig.isDevMode()) {
            System.out.println(RED + "  [!] debugger detected — authentication disabled" + RESET);
            return;
        }

        while (true) {
            System.out.print(BOLD + "  [?] username: " + RESET);
            String username = readLine(in);
            if (username == null) {
                System.out.println();
                System.out.println(RED + "  [!] no input available, exiting" + RESET);
                return;
            }
            username = username.trim().toLowerCase();
            if (username.isEmpty()) continue;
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
            LoginResult result = login(username, password, hwid);
            if (result.session != null) {
                SessionStore.save(sessionFile, result.session);
                System.out.println();
                System.out.println(GREEN + BOLD + "  [✓] welcome back" + RESET
                        + " — plan: " + result.session.plan
                        + ", session until " + new java.util.Date(result.session.expiresAt));
                System.out.println();
                System.out.println("  you can close this window. the client will unlock automatically.");
                System.out.print("  press enter to exit… ");
                try {
                    in.readLine();
                } catch (Exception ignored) {
                }
                return;
            }

            System.out.println();
            System.out.println(RED + "  [✗] " + result.error + RESET);
            System.out.println("  re-enter your credentials, or type \"exit\"");
            System.out.println();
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

    private static String friendly(String code, String msg) {
        return AuthClient.friendly(code, msg);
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
