package kat.respect.b2.util;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

public final class PlayerMouseRotationApplier {

    private static final float MOUSE_STEP = 0.15f;

    private PlayerMouseRotationApplier() {}

    public static void applyMouseDelta(LocalPlayer player, float yawDelta, float pitchDelta) {
        float previousYaw = player.getYRot();
        float previousPitch = player.getXRot();

        player.setYRot(previousYaw + yawDelta * MOUSE_STEP);
        player.setXRot(Mth.clamp(previousPitch - pitchDelta * MOUSE_STEP, -90.0f, 90.0f));

        player.yRotO += player.getYRot() - previousYaw;
        player.xRotO += player.getXRot() - previousPitch;
        player.yHeadRotO = player.yHeadRot;
        player.yHeadRot = player.getYRot();
    }

    public static void setLocalPlayerRotation(LocalPlayer player, float yaw, float pitch) {
        float previousYaw = player.getYRot();
        float previousPitch = player.getXRot();

        player.setYRot(yaw);
        player.setXRot(Mth.clamp(pitch, -90.0f, 90.0f));

        player.yRotO += player.getYRot() - previousYaw;
        player.xRotO += player.getXRot() - previousPitch;
    }
}
