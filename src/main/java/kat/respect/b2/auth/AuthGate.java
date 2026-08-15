package kat.respect.b2.auth;

/**
 * Global authentication state. While locked, the module system refuses to
 * enable anything (see Module#setEnabled veto) — this is what makes a
 * kicked/banned session actually stop working.
 */
public final class AuthGate {

    public enum State {
        WAITING,   // waiting for the auth terminal to produce a session
        AUTHED,    // session valid, modules loaded
        LOCKED,    // kicked by server (reset/ban/revoke) — modules disabled
        DEV        // development environment, no auth
    }

    private static volatile State state = State.WAITING;
    private static volatile String lastKickReason = null;

    public static State getState() {
        return state;
    }

    public static boolean isLocked() {
        return state == State.LOCKED || state == State.WAITING;
    }

    public static void setState(State s) {
        state = s;
    }

    public static void lock(String reason) {
        lastKickReason = reason;
        state = State.LOCKED;
    }

    public static String getLastKickReason() {
        return lastKickReason;
    }

    private AuthGate() {
    }
}
