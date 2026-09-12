package kat.respect.b2.bridge;

import net.minecraft.world.entity.player.Input;

public final class MovementBridge {

    public interface Hook {
        float getMovementYaw(float vanillaYaw);

        Input correctInput(Input original);

        boolean shouldKeepSprint();

        boolean rawHasForwardImpulse();

        boolean isSprintFixActive();

        boolean isChangeLook();
    }

    private static Hook hook;

    private static int inputFreezeTicks = 0;

    public static void register(Hook h) {
        hook = h;
    }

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
