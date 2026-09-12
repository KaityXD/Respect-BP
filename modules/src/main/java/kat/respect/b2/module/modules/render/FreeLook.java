package kat.respect.b2.module.modules.render;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

import java.util.List;

public class FreeLook extends Module implements kat.respect.b2.bridge.FreeLookBridge.Hook {

    private static FreeLook instance;

    private final ModeSetting activation = new ModeSetting("Activation",
            "Hold the key to look, release to snap back. Toggle keeps the camera until toggled off.",
            "Hold", List.of("Hold", "Toggle"));
    private final NumberSetting sensitivity = new NumberSetting("Sensitivity",
            "Mouse sensitivity multiplier while freelooking.", 1.0, 0.1, 2.0, 0.05);
    private final BooleanSetting yaw = new BooleanSetting("Yaw", "Allow looking left and right.", true);
    private final BooleanSetting pitch = new BooleanSetting("Pitch", "Allow looking up and down.", true);
    private final ModeSetting perspective = new ModeSetting("Perspective",
            "Camera perspective forced while freelooking.",
            "None", List.of("None", "First Person", "Third Person"));
    private final BooleanSetting smoothReturn = new BooleanSetting("Smooth Return",
            "Ease the camera back to the body instead of snapping.", true);
    private final NumberSetting returnSpeed = new NumberSetting("Return Speed",
            "Seconds the camera takes to snap back.", 0.4, 0.1, 3.0, 0.05);
    private final ModeSetting playerControl = new ModeSetting("Player Control",
            "How the player rotation follows the camera. None: mouse only turns the camera. Sync: the body snaps to the view, attacks hit where you look. Smooth: same but the body eases after the camera. Attack: the body snaps to the view on attack or interact.",
            "None", List.of("None", "Sync", "Smooth", "Attack"));
    private final NumberSetting followSpeed = new NumberSetting("Follow Speed",
            "How fast the body rotates toward the camera in Smooth mode, in degrees per second.",
            120.0, 10.0, 360.0, 10.0);

    private boolean freeLooking;
    private boolean returning;
    private long returnStartMs;
    private float returnYawFrom;
    private float returnPitchFrom;

    private float cameraYaw;
    private float cameraPitch;

    private CameraType savedCameraType;
    private boolean cameraTypeForced;

    private long lastFollowMs = -1;

    public FreeLook() {
        super("FreeLook", "Decouples client camera rendering from outbound player rotation packets, enabling 360-degree visual reconnaissance without triggering server-side head-snap or rotation flags", Category.RENDER);
        activation.onChange(mode -> setHoldMode(mode.equals("Hold")));
        followSpeed.setVisibility(() -> playerControl.isMode("Smooth"));
        addSettings(activation, sensitivity, yaw, pitch, perspective, smoothReturn, returnSpeed,
                playerControl, followSpeed);
        instance = this;
        kat.respect.b2.bridge.FreeLookBridge.register(this);
        setHoldMode(true);
    }

    public static FreeLook get() {
        if (instance == null && ModuleManager.INSTANCE != null) {
            instance = ModuleManager.INSTANCE.getModule(FreeLook.class);
        }
        return instance;
    }

    public void onFrame() {
        if (!freeLooking) return;
        ensureActive();
        if (mc.player == null) return;
        if (playerControl.isMode("Sync")) {
            mc.player.setYRot(cameraYaw);
            mc.player.setXRot(cameraPitch);
        } else if (playerControl.isMode("Smooth")) {
            smoothFollow();
        }
    }

    private void smoothFollow() {
        if (mc.player == null) return;
        long now = System.currentTimeMillis();
        if (lastFollowMs == -1) lastFollowMs = now;
        float maxStep = followSpeed.getValueFloat() * (now - lastFollowMs) / 1000.0f;
        lastFollowMs = now;

        float dYaw = RotationHandler.getAngleDifference(cameraYaw, mc.player.getYRot());
        mc.player.setYRot(mc.player.getYRot() + Mth.clamp(dYaw, -maxStep, maxStep));

        float dPitch = cameraPitch - mc.player.getXRot();
        mc.player.setXRot(mc.player.getXRot() + Mth.clamp(dPitch, -maxStep, maxStep));
    }

    private void snapBodyToCamera() {
        if (!freeLooking || mc.player == null) return;
        mc.player.setYRot(cameraYaw);
        mc.player.setXRot(cameraPitch);
    }

    @EventHandler
    public void onAttack(ClickAttackEvent event) {
        if (playerControl.isMode("Attack")) snapBodyToCamera();
    }

    @EventHandler
    public void onUse(ItemUseEvent event) {
        if (playerControl.isMode("Attack")) snapBodyToCamera();
    }

    @Override
    public boolean isCameraActive() {
        return isEnabled();
    }

    @Override
    public float getCameraYaw() {
        ensureActive();
        if (freeLooking) return cameraYaw;
        if (returning) return easeReturn(true);
        return Float.NaN;
    }

    @Override
    public float getCameraPitch() {
        ensureActive();
        if (freeLooking) return cameraPitch;
        if (returning) return easeReturn(false);
        return Float.NaN;
    }

    private void ensureActive() {
        if (isEnabled() && !freeLooking && !returning && mc.player != null) {
            freeLooking = true;
            cameraYaw = mc.player.getYRot();
            cameraPitch = mc.player.getXRot();
        }
    }

    public void applyTurn(double xDelta, double yDelta) {
        if (mc.player == null) return;
        ensureActive();

        float factor = 0.15f * sensitivity.getValueFloat();
        if (yaw.getValue()) cameraYaw += (float) xDelta * factor;
        if (pitch.getValue()) {
            cameraPitch += (float) yDelta * factor;
            cameraPitch = Mth.clamp(cameraPitch, -90.0f, 90.0f);
        }
    }

    @Override
    public void steerCamera(float yaw, float pitch) {
        if (!freeLooking || returning) return;
        cameraYaw = yaw;
        cameraPitch = Mth.clamp(pitch, -90.0f, 90.0f);
    }

    @Override
    protected void onEnable() {
        freeLooking = true;
        returning = false;
        lastFollowMs = -1;

        if (mc.player != null) {
            cameraYaw = mc.player.getYRot();
            cameraPitch = mc.player.getXRot();
        }

        CameraType current = mc.options.getCameraType();
        CameraType forced = null;
        if (perspective.isMode("First Person")) {
            forced = CameraType.FIRST_PERSON;
        } else if (perspective.isMode("Third Person")) {
            forced = CameraType.THIRD_PERSON_BACK;
        }
        if (forced != null && forced != current) {
            savedCameraType = current;
            cameraTypeForced = true;
            mc.options.setCameraType(forced);
        }
    }

    @Override
    protected void onDisable() {
        boolean wasFreeLooking = freeLooking;
        freeLooking = false;

        if (wasFreeLooking && smoothReturn.getValue() && mc.player != null
                && (Math.abs(RotationHandler.getAngleDifference(cameraYaw, mc.player.getYRot())) > 0.5f
                || Math.abs(cameraPitch - mc.player.getXRot()) > 0.5f)) {
            returning = true;
            returnStartMs = System.currentTimeMillis();
            returnYawFrom = cameraYaw;
            returnPitchFrom = cameraPitch;
        } else {
            returning = false;
        }

        if (cameraTypeForced) {
            mc.options.setCameraType(savedCameraType);
            cameraTypeForced = false;
        }
    }

    private float easeReturn(boolean isYaw) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return Float.NaN;

        float target = isYaw ? mc.player.getYRot() : mc.player.getXRot();
        float from = isYaw ? returnYawFrom : returnPitchFrom;

        float progress = (float) ((System.currentTimeMillis() - returnStartMs) / 1000.0 / returnSpeed.getValue());
        if (progress >= 1.0f) {
            returning = false;
            return target;
        }
        progress = Mth.clamp(progress, 0.0f, 1.0f);
        float eased = 1.0f - (1.0f - progress) * (1.0f - progress);

        float current;
        if (isYaw) {
            current = from + RotationHandler.getAngleDifference(target, from) * eased;
            cameraYaw = current;
        } else {
            current = from + (target - from) * eased;
            cameraPitch = current;
        }
        return current;
    }
}
