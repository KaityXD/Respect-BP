package kat.respect.b2.util;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

public final class MouseApplier {

    private static final float MOUSE_STEP = 0.15f;

    private MouseApplier() {}

    public static void applyDelta(LocalPlayer player, float yawDelta, float pitchDelta) {
        if (player == null) return;
        float prevYaw = player.getYRot();
        float prevPitch = player.getXRot();

        player.setYRot(prevYaw + yawDelta * MOUSE_STEP);
        player.setXRot(Mth.clamp(prevPitch - pitchDelta * MOUSE_STEP, -90.0f, 90.0f));

        player.yRotO += player.getYRot() - prevYaw;
        player.xRotO += player.getXRot() - prevPitch;
        player.yHeadRotO = player.yHeadRot;
        player.yHeadRot = player.getYRot();
    }

    public static void setRot(LocalPlayer player, float yaw, float pitch) {
        if (player == null) return;
        float prevYaw = player.getYRot();
        float prevPitch = player.getXRot();

        player.setYRot(yaw);
        player.setXRot(Mth.clamp(pitch, -90.0f, 90.0f));

        player.yRotO += player.getYRot() - prevYaw;
        player.xRotO += player.getXRot() - prevPitch;
    }
}
