package kat.respect.b2.rotation;

import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.HitResult;

public final class RotationGcdHelper {

    private static final Minecraft mc = Minecraft.getInstance();

    private RotationGcdHelper() {}

    /**
     * Calculates the Minecraft sensitivity step quantization (GCD).
     * Formula: sens = sensitivity * 0.6 + 0.2; gcd = sens^3 * 1.2
     */
    public static float getGcd() {
        if (mc.options == null || mc.options.sensitivity() == null) return 0.005f;
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        return sens * sens * sens * 1.2F;
    }

    /**
     * Quantizes rotation delta from current rotation to target rotation using Minecraft's mouse sensitivity GCD.
     */
    public static float[] quantizeGcd(float currentYaw, float currentPitch, float targetYaw, float targetPitch) {
        float gcd = getGcd();
        if (gcd < 0.0001f) {
            return new float[]{targetYaw, Mth.clamp(targetPitch, -90.0f, 90.0f)};
        }

        float deltaYaw = RotationHandler.getAngleDifference(targetYaw, currentYaw);
        float deltaPitch = targetPitch - currentPitch;

        float stepYaw = Math.round(deltaYaw / gcd) * gcd;
        float stepPitch = Math.round(deltaPitch / gcd) * gcd;

        float snappedYaw = currentYaw + stepYaw;
        float snappedPitch = Mth.clamp(currentPitch + stepPitch, -90.0f, 90.0f);

        return new float[]{snappedYaw, snappedPitch};
    }

    /**
     * Returns true if any silent or managed rotation controller is currently overriding server look angles.
     */
    public static boolean isSilentRotating() {
        return RotationHandler.isSilentHeld()
                || RotationHandler.isSilentActive()
                || ServerRotationHandler.isHasSilentRotation()
                || RotationManager.INSTANCE.isControllerUpdating();
    }

    /**
     * Returns true if human player is actively attempting input (holding right-click or left-click).
     */
    public static boolean isHumanInputActive() {
        return mc.options != null && (mc.options.keyUse.isDown() || mc.options.keyAttack.isDown());
    }

    /**
     * Snaps silent/managed rotation back to the human player's camera look angles with GCD quantization,
     * updates server look state, and recomputes raycast so human actions succeed cleanly without anti-cheat flags.
     */
    public static void snapBackHumanAction() {
        if (mc.player == null || mc.level == null) return;
        if (!isSilentRotating()) return;

        LocalPlayer player = mc.player;
        float currentYaw = player.getYRot();
        float currentPitch = player.getXRot();

        float[] activeRot = RotationManager.getPacketRotation();
        if (activeRot != null) {
            currentYaw = activeRot[0];
            currentPitch = activeRot[1];
        }

        float targetYaw = player.getYRot();
        float targetPitch = player.getXRot();

        float[] snapped = quantizeGcd(currentYaw, currentPitch, targetYaw, targetPitch);

        // Update server rotation handler and release silent rotation lock
        ServerRotationHandler.updateServerRotations(snapped[0], snapped[1]);
        ServerRotationHandler.setHasSilentRotation(false);
        RotationHandler.clearSilent();

        if (RotationManager.INSTANCE.getActiveController() != null) {
            RotationManager.INSTANCE.releaseController(RotationManager.INSTANCE.getActiveController());
        }

        // Send rotation packet to server with GCD-quantized values
        PacketUtils.send(new ServerboundMovePlayerPacket.Rot(snapped[0], snapped[1], player.onGround(), false));

        // Recompute raycast from the human player's look vector so crosshair actions connect properly
        HitResult hit = player.raycastHitResult(1.0f, mc.getCameraEntity());
        mc.hitResult = hit;
    }
}
