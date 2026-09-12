package kat.respect.b2.auth;

public final class AuthGate {

    public enum State {
        WAITING,
        AUTHED,
        LOCKED,
        DEV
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
