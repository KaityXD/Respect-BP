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
            "Hold the key to look, release to return. Toggle keeps the camera until toggled off.",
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
            "Seconds the camera takes to ease back.", 0.4, 0.1, 3.0, 0.05);
    private final ModeSetting playerControl = new ModeSetting("Player Control",
            "How the player rotation follows the camera. None: mouse only turns the camera. Sync: the body snaps to the view, attacks hit where you look. Smooth: same but the body eases after the camera. Attack: the body snaps to the view on attack or interact.",
            "None", List.of("None", "Sync", "Smooth", "Attack"));
    private final NumberSetting followSpeed = new NumberSetting("Follow Speed",
            "How fast the body rotates toward the camera in Smooth mode, in degrees per second.",
            120.0, 10.0, 360.0, 10.0);

    private boolean freeLooking;
    private boolean returning;
    private boolean cameraInitialized;
    private long returnStartMs;
    private float returnFromYaw;
    private float returnFromPitch;

    private float cameraYaw;
    private float cameraPitch;

    private CameraType savedCameraType;
    private boolean cameraTypeForced;

    private long lastFollowMs = -1L;

    public FreeLook() {
        super("FreeLook", "Lets you look around in third person without moving your head", Category.RENDER);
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

    @Override
    protected void onEnable() {
        if (returning) {
            returning = false;
            restorePerspective();
        }

        freeLooking = true;
        lastFollowMs = -1L;
        cameraInitialized = false;
        ensureCamera();

        applyPerspective();
    }

    @Override
    protected void onDisable() {
        float bodyYaw = mc.player != null ? mc.player.getYRot() : cameraYaw;
        float bodyPitch = mc.player != null ? mc.player.getXRot() : cameraPitch;

        boolean wasFreeLooking = freeLooking;
        freeLooking = false;

        boolean shouldReturn = wasFreeLooking && mc.player != null && smoothReturn.getValue()
                && (Math.abs(RotationHandler.getAngleDifference(cameraYaw, bodyYaw)) > 0.5f
                || Math.abs(cameraPitch - bodyPitch) > 0.5f);

        if (shouldReturn) {
            returning = true;
            returnStartMs = System.currentTimeMillis();
            returnFromYaw = cameraYaw;
            returnFromPitch = cameraPitch;
        } else {
            returning = false;
            restorePerspective();
        }
    }

    @Override
    public boolean isCameraActive() {
        return isEnabled() || returning;
    }

    @Override
    public boolean capturesTurn() {
        return freeLooking;
    }

    @Override
    public void applyTurn(double xDelta, double yDelta) {
        if (!freeLooking || mc.player == null) return;
        ensureCamera();

        float factor = 0.15f * sensitivity.getValueFloat();
        if (yaw.getValue()) {
            cameraYaw = Mth.wrapDegrees(cameraYaw + (float) xDelta * factor);
        }
        if (pitch.getValue()) {
            cameraPitch = Mth.clamp(cameraPitch + (float) yDelta * factor, -90.0f, 90.0f);
        }
    }

    @Override
    public void steerCamera(float yaw, float pitch) {
        if (!freeLooking || returning) return;
        ensureCamera();
        cameraYaw = Mth.wrapDegrees(yaw);
        cameraPitch = Mth.clamp(pitch, -90.0f, 90.0f);
    }

    @Override
    public float getCameraYaw() {
        if (freeLooking || returning) {
            ensureCamera();
            return cameraYaw;
        }
        return Float.NaN;
    }

    @Override
    public float getCameraPitch() {
        if (freeLooking || returning) {
            ensureCamera();
            return cameraPitch;
        }
        return Float.NaN;
    }

    @Override
    public void onFrame() {
        if (returning) {
            updateReturn();
            return;
        }
        if (!freeLooking || mc.player == null) return;
        ensureCamera();

        if (playerControl.isMode("Sync")) {
            mc.player.setYRot(cameraYaw);
            mc.player.setXRot(cameraPitch);
        } else if (playerControl.isMode("Smooth")) {
            smoothFollow();
        }
    }

    private void ensureCamera() {
        if (cameraInitialized || mc.player == null) return;
        cameraYaw = mc.player.getYRot();
        cameraPitch = mc.player.getXRot();
        cameraInitialized = true;
    }

    private void updateReturn() {
        if (mc.player == null) {
            finishReturn();
            return;
        }

        double duration = Math.max(0.05f, returnSpeed.getValueFloat()) * 1000.0;
        float progress = (float) ((System.currentTimeMillis() - returnStartMs) / duration);

        if (progress >= 1.0f) {
            cameraYaw = mc.player.getYRot();
            cameraPitch = mc.player.getXRot();
            finishReturn();
            return;
        }

        float eased = 1.0f - (1.0f - progress) * (1.0f - progress);
        cameraYaw = returnFromYaw
                + RotationHandler.getAngleDifference(mc.player.getYRot(), returnFromYaw) * eased;
        cameraPitch = returnFromPitch + (mc.player.getXRot() - returnFromPitch) * eased;
    }

    private void finishReturn() {
        returning = false;
        restorePerspective();
    }

    private void smoothFollow() {
        if (!freeLooking || mc.player == null) return;

        long now = System.currentTimeMillis();
        if (lastFollowMs == -1L) lastFollowMs = now;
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

    private void applyPerspective() {
        if (mc.options == null) return;

        CameraType current = mc.options.getCameraType();
        CameraType forced = null;
        if (perspective.isMode("First Person")) {
            forced = CameraType.FIRST_PERSON;
        } else if (perspective.isMode("Third Person")) {
            forced = CameraType.THIRD_PERSON_BACK;
        }

        if (forced != null && forced != current) {
            if (!cameraTypeForced) {
                savedCameraType = current;
                cameraTypeForced = true;
            }
            mc.options.setCameraType(forced);
        } else if (forced == null) {
            cameraTypeForced = false;
        }
    }

    private void restorePerspective() {
        if (cameraTypeForced && mc.options != null) {
            mc.options.setCameraType(savedCameraType);
        }
        cameraTypeForced = false;
    }
}
