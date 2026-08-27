package kat.respect.b2.bridge;

import net.minecraft.world.entity.player.Input;

/**
 * Framework hook for the global movement correction owned by the remote
 * MovementFix module.
 */
public final class MovementBridge {

    public interface Hook {
        float getMovementYaw(float vanillaYaw);

        Input correctInput(Input original);

        boolean shouldKeepSprint();

        boolean rawHasForwardImpulse();

        /** True when the user opted into keeping sprint alive during corrected strafes. */
        boolean isSprintFixActive();

        /** True when ChangeLook is active: the real view follows the aim (no correction needed). */
        boolean isChangeLook();
    }

    private static Hook hook;

    private static int inputFreezeTicks = 0;

    public static void register(Hook h) {
        hook = h;
    }

    /**
     * Stops the player's movement input for the given number of ticks — the
     * same effect as opening the inventory. Lets modules perform packet-level
     * actions (container clicks, etc.) without Grim flagging inventory move.
     */
    public static void freezeInput(int ticks) {
        inputFreezeTicks = Math.max(inputFreezeTicks, ticks);
    }

    public static float getMovementYaw(float vanillaYaw) {
        return hook == null ? vanillaYaw : hook.getMovementYaw(vanillaYaw);
    }

    public static Input correctInput(Input original) {
        if (inputFreezeTicks > 0) {
            inputFreezeTicks--;
            return Input.EMPTY;
        }
        return hook == null ? original : hook.correctInput(original);
    }

    public static boolean shouldKeepSprint() {
        return hook != null && hook.shouldKeepSprint();
    }

    public static boolean rawHasForwardImpulse() {
        return hook != null && hook.rawHasForwardImpulse();
    }

    public static boolean isSprintFixActive() {
        return hook != null && hook.isSprintFixActive();
    }

    public static boolean isChangeLook() {
        return hook != null && hook.isChangeLook();
    }

    private MovementBridge() {
    }
}
