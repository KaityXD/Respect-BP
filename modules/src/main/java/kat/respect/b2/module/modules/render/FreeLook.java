package kat.respect.b2.module.modules.render;

import kat.respect.b2.bridge.FreeLookBridge;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PlayerMouseRotationApplier;
import kat.respect.b2.util.ProjectionUtil;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class FreeLook extends Module implements FreeLookBridge.Hook {

    private static FreeLook instance;

    // Core Controls
    private final ModeSetting activation = new ModeSetting("Activation",
            "Hold the key to look, release to return. Toggle keeps the camera until toggled off.",
            "Hold", List.of("Hold", "Toggle"));
    private final NumberSetting sensitivity = new NumberSetting("Sensitivity",
            "Mouse sensitivity multiplier while freelooking.", 1.0, 0.1, 2.0, 0.05);
    private final BooleanSetting yaw = new BooleanSetting("Yaw", "Allow looking left and right.", true);
    private final BooleanSetting pitch = new BooleanSetting("Pitch", "Allow looking up and down.", true);
    private final ModeSetting perspective = new ModeSetting("Perspective",
            "Camera perspective forced while freelooking.",
            "Third Person", List.of("None", "First Person", "Third Person"));

    // Smooth Transfer (Entry Fly-Out)
    private final BooleanSetting smoothTransfer = new BooleanSetting("Smooth Transfer",
            "Smoothly fly out of the player's head into third-person perspective on enable", true);
    private final ModeSetting transferMode = new ModeSetting("Transfer Mode",
            "Direction the camera flies out from the player body",
            "Backward", List.of("Backward", "Forward", "Over Shoulder"));
    private final NumberSetting transferDistance = new NumberSetting("Transfer Distance",
            "Distance the camera glides from the player in blocks", 4.0, 1.0, 12.0, 0.5);
    private final NumberSetting transferDuration = new NumberSetting("Transfer Duration",
            "Duration of fly-out animation in seconds", 0.5, 0.1, 2.0, 0.05);

    // Enhancement 1: Cinematic Inertia (Smoothing & Coasting)
    private final BooleanSetting inertia = new BooleanSetting("Inertia",
            "Rotational momentum and smooth friction coasting when moving the camera", true);
    private final NumberSetting friction = new NumberSetting("Friction",
            "How quickly camera rotation eases to a stop", 12.0, 2.0, 30.0, 1.0);

    // Enhancement 2: Body Aim Reticle & Angle HUD
    private final BooleanSetting bodyReticle = new BooleanSetting("Body Reticle",
            "Render a 3D projected tactical crosshair showing where your body is aiming", true);
    private final BooleanSetting showAngle = new BooleanSetting("Show Angle",
            "Display the angle offset badge next to the body reticle", true);
    private final ColorSetting reticleColor = new ColorSetting("Reticle Color",
            "Color of the body reticle and angle badge", 0xFF00E5FF);

    // In-Flight Body Follow Controls
    private final ModeSetting playerControl = new ModeSetting("Player Control",
            "How the player rotation follows the camera while active. None: mouse turns camera only. Sync: body matches view. Smooth: body eases after view. Attack: body snaps on attack.",
            "None", List.of("None", "Sync", "Smooth", "Attack"));
    private final NumberSetting followSpeed = new NumberSetting("Follow Speed",
            "How fast the body rotates toward the camera in Smooth mode (deg/sec).",
            120.0, 10.0, 360.0, 10.0);

    // Exit Aim Sync & Return Steer
    private final ModeSetting exitSync = new ModeSetting("Exit Sync",
            "How player body rotation matches camera when released: None keeps body aim, Snap jumps immediately, Smooth steers safely to avoid anti-cheat bans.",
            "Smooth", List.of("None", "Snap", "Smooth"));
    private final NumberSetting steerSpeed = new NumberSetting("Steer Speed",
            "Rate to steer the player's real aim in degrees per second.", 180.0, 30.0, 720.0, 10.0);
    private final BooleanSetting smoothReturn = new BooleanSetting("Smooth Return",
            "Smoothly glides the camera back into the player's head on exit.", true);
    private final NumberSetting returnSpeed = new NumberSetting("Return Speed",
            "Seconds the camera takes to glide back into player.", 0.4, 0.1, 2.0, 0.05);

    // State
    private boolean freeLooking;
    private boolean returning;
    private boolean cameraInitialized;

    private float cameraYaw;
    private float cameraPitch;
    private float targetYaw;
    private float targetPitch;

    private double cameraX;
    private double cameraY;
    private double cameraZ;
    private double currentDistance;

    // Smooth Transfer state
    private boolean transferring;
    private long transferStartMs;

    // Return & Steer state
    private long returnStartMs;
    private long lastReturnMs;
    private float returnFromYaw;
    private float returnFromPitch;
    private double returnFromDistance;
    private float steerTargetYaw;
    private float steerTargetPitch;

    private CameraType savedCameraType;
    private CameraType originalCameraType;
    private boolean cameraTypeForced;
    private double returnTargetDistance = 0.0;

    private long lastFrameMs = -1L;
    private long lastFollowMs = -1L;

    private static final Minecraft mc = Minecraft.getInstance();

    /**
     * Interpolated eye position of the real body for the frame currently being rendered.
     *
     * <p>Using the raw tick position here is what caused the camera to jitter while the body
     * was moving: the body (and the world) are drawn at {@code lerp(prev, current, partialTick)}
     * while a tick-quantized anchor snaps once per tick.</p>
     */
    private Vec3 eyeAnchor() {
        if (FreeLookBridge.hasEyeAnchor()) {
            return new Vec3(FreeLookBridge.getEyeAnchorX(), FreeLookBridge.getEyeAnchorY(), FreeLookBridge.getEyeAnchorZ());
        }
        if (mc.player == null) return Vec3.ZERO;
        return mc.player.getEyePosition(FreeLookBridge.getPartialTick());
    }

    /** Body aim for the rendered frame (partial-tick interpolated), used for camera targets. */
    private float anchorYaw() {
        return mc.player == null ? 0.0f : mc.player.getYRot(FreeLookBridge.getPartialTick());
    }

    private float anchorPitch() {
        return mc.player == null ? 0.0f : mc.player.getXRot(FreeLookBridge.getPartialTick());
    }

    public FreeLook() {
        super("FreeLook", "Lets you look around in third person without moving your head", Category.RENDER);

        activation.onChange(mode -> setHoldMode(mode.equals("Hold")));
        transferMode.setVisibility(smoothTransfer::getValue);
        transferDistance.setVisibility(() -> smoothTransfer.getValue() || perspective.isMode("Third Person"));
        transferDuration.setVisibility(smoothTransfer::getValue);

        friction.setVisibility(inertia::getValue);
        showAngle.setVisibility(bodyReticle::getValue);
        reticleColor.setVisibility(bodyReticle::getValue);

        followSpeed.setVisibility(() -> playerControl.isMode("Smooth"));
        steerSpeed.setVisibility(() -> exitSync.isMode("Smooth"));
        returnSpeed.setVisibility(smoothReturn::getValue);

        addSettings(activation, sensitivity, yaw, pitch, perspective,
                smoothTransfer, transferMode, transferDistance, transferDuration,
                inertia, friction, bodyReticle, showAngle, reticleColor,
                playerControl, followSpeed, exitSync, steerSpeed, smoothReturn, returnSpeed);

        instance = this;
        FreeLookBridge.register(this);
        setHoldMode(true);
    }

    public static FreeLook get() {
        if (instance == null && ModuleManager.INSTANCE != null) {
            instance = ModuleManager.INSTANCE.getModule(FreeLook.class);
        }
        return instance;
    }

    /** Aborts a running return animation so two free cameras never fight over the same frame. */
    public void abortCameraReturn() {
        if (!returning) return;
        returning = false;
        currentDistance = 0.0;
        restorePerspective();
    }

    @Override
    protected void onEnable() {
        if (mc.player == null || mc.level == null) {
            setEnabled(false);
            return;
        }

        if (returning) {
            finishReturn();
        }

        FreeCam freeCam = FreeCam.get();
        if (freeCam != null) {
            if (freeCam.isEnabled()) freeCam.setEnabled(false);
            freeCam.abortCameraReturn();
        }

        originalCameraType = mc.options != null ? mc.options.getCameraType() : CameraType.FIRST_PERSON;
        boolean wasThirdPerson = originalCameraType != null && !originalCameraType.isFirstPerson();

        freeLooking = true;
        lastFollowMs = -1L;
        lastFrameMs = System.currentTimeMillis();
        cameraInitialized = false;

        if (wasThirdPerson && mc.gameRenderer != null && mc.gameRenderer.getMainCamera() != null) {
            var cam = mc.gameRenderer.getMainCamera();
            cameraYaw = cam.yRot();
            cameraPitch = cam.xRot();
            targetYaw = cameraYaw;
            targetPitch = cameraPitch;
            cameraInitialized = true;

            Vec3 eye = eyeAnchor();
            double existingDist = cam.position().distanceTo(eye);
            currentDistance = Math.max(0.5, existingDist);
            transferring = false;
        } else {
            ensureCamera();

            if (smoothTransfer.getValue()) {
                transferring = true;
                transferStartMs = System.currentTimeMillis();
                currentDistance = 0.0;
            } else {
                transferring = false;
                currentDistance = transferDistance.getValue();
            }
        }

        computeCameraPosition();
        applyPerspective();
    }

    @Override
    protected void onDisable() {
        transferring = false;
        boolean wasFreeLooking = freeLooking;
        freeLooking = false;

        if (mc.player == null) {
            finishReturn();
            return;
        }

        if (exitSync.isMode("Snap")) {
            PlayerMouseRotationApplier.setLocalPlayerRotation(mc.player, cameraYaw, cameraPitch);
        }

        CameraType returnType = (cameraTypeForced && savedCameraType != null)
                ? savedCameraType
                : (originalCameraType != null ? originalCameraType : (mc.options != null ? mc.options.getCameraType() : CameraType.FIRST_PERSON));

        if (returnType.isFirstPerson()) {
            returnTargetDistance = 0.0;
        } else {
            returnTargetDistance = getVanillaThirdPersonDistance(returnType);
        }

        float targetReturnYaw = getReturnTargetYaw(returnType);
        float targetReturnPitch = getReturnTargetPitch(returnType);

        boolean shouldSmoothReturn = smoothReturn.getValue()
                && (Math.abs(currentDistance - returnTargetDistance) > 0.05
                    || Math.abs(RotationHandler.getAngleDifference(targetReturnYaw, cameraYaw)) > 0.5f
                    || Math.abs(targetReturnPitch - cameraPitch) > 0.5f);
        boolean shouldSmoothSteer = exitSync.isMode("Smooth")
                && (Math.abs(RotationHandler.getAngleDifference(cameraYaw, mc.player.getYRot())) > 0.5f
                || Math.abs(cameraPitch - mc.player.getXRot()) > 0.5f);

        if (wasFreeLooking && (shouldSmoothReturn || shouldSmoothSteer)) {
            returning = true;
            returnStartMs = System.currentTimeMillis();
            lastReturnMs = returnStartMs;
            returnFromYaw = cameraYaw;
            returnFromPitch = cameraPitch;
            returnFromDistance = currentDistance;
            steerTargetYaw = cameraYaw;
            steerTargetPitch = cameraPitch;
        } else {
            finishReturn();
        }
    }

    @Override
    public boolean isCameraActive() {
        return isEnabled() || returning;
    }

    @Override
    public boolean overridesPosition() {
        return (isEnabled() || returning)
                && (perspective.isMode("Third Person") || smoothTransfer.getValue() || currentDistance > 0.05
                    || (originalCameraType != null && !originalCameraType.isFirstPerson()));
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
            targetYaw = Mth.wrapDegrees(targetYaw + (float) xDelta * factor);
        }
        if (pitch.getValue()) {
            targetPitch = Mth.clamp(targetPitch + (float) yDelta * factor, -90.0f, 90.0f);
        }

        if (!inertia.getValue()) {
            cameraYaw = targetYaw;
            cameraPitch = targetPitch;
        }
    }

    @Override
    public void steerCamera(float y, float p) {
        if (!freeLooking || returning) return;
        ensureCamera();
        targetYaw = Mth.wrapDegrees(y);
        targetPitch = Mth.clamp(p, -90.0f, 90.0f);
        cameraYaw = targetYaw;
        cameraPitch = targetPitch;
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
    public double getCameraX() {
        return cameraX;
    }

    @Override
    public double getCameraY() {
        return cameraY;
    }

    @Override
    public double getCameraZ() {
        return cameraZ;
    }

    @Override
    public void onFrame() {
        if (returning) {
            updateReturn();
            return;
        }
        if (!freeLooking || mc.player == null) return;
        ensureCamera();

        long now = System.currentTimeMillis();
        float dt = lastFrameMs == -1L ? 0.016f : (now - lastFrameMs) / 1000.0f;
        lastFrameMs = now;
        if (dt > 0.1f) dt = 0.1f;
        if (dt <= 0.0f) dt = 0.016f;

        // 1. Inertia rotational smoothing
        if (inertia.getValue()) {
            float blend = Math.min(1.0f, dt * friction.getValueFloat());
            float dYaw = RotationHandler.getAngleDifference(targetYaw, cameraYaw);
            cameraYaw = Mth.wrapDegrees(cameraYaw + dYaw * blend);
            float dPitch = targetPitch - cameraPitch;
            cameraPitch = Mth.clamp(cameraPitch + dPitch * blend, -90.0f, 90.0f);
        } else {
            cameraYaw = targetYaw;
            cameraPitch = targetPitch;
        }

        // 2. Smooth Transfer fly-out distance
        if (transferring) {
            float dur = Math.max(0.05f, transferDuration.getValueFloat());
            float progress = (float) ((now - transferStartMs) / (dur * 1000.0));
            if (progress >= 1.0f) {
                progress = 1.0f;
                transferring = false;
            }
            // Smooth cubic ease out
            float ease = 1.0f - (float) Math.pow(1.0f - progress, 3.0);
            currentDistance = transferDistance.getValue() * ease;
        } else {
            currentDistance = transferDistance.getValue();
        }

        computeCameraPosition();

        // 3. Player body follow controls
        if (playerControl.isMode("Sync")) {
            mc.player.setYRot(cameraYaw);
            mc.player.setXRot(cameraPitch);
        } else if (playerControl.isMode("Smooth")) {
            smoothFollow();
        }
    }

    private void ensureCamera() {
        if (cameraInitialized || mc.player == null) return;
        // Start from what is currently on screen so enabling the module never snaps the view.
        cameraYaw = anchorYaw();
        cameraPitch = anchorPitch();
        targetYaw = cameraYaw;
        targetPitch = cameraPitch;
        cameraInitialized = true;
    }

    private void computeCameraPosition() {
        if (mc.player == null) return;

        Vec3 eye = eyeAnchor();
        if (currentDistance <= 0.001) {
            cameraX = eye.x;
            cameraY = eye.y;
            cameraZ = eye.z;
            return;
        }

        Vec3 dir = Vec3.directionFromRotation(cameraPitch, cameraYaw);
        Vec3 targetPos;

        if (transferMode.isMode("Forward")) {
            targetPos = eye.add(dir.scale(currentDistance));
        } else if (transferMode.isMode("Over Shoulder")) {
            Vec3 right = Vec3.directionFromRotation(0.0f, cameraYaw + 90.0f);
            double maxDist = Math.max(1.0, transferDistance.getValue());
            double shoulderOffset = 0.55 * Math.min(1.0, currentDistance / maxDist);
            targetPos = eye.subtract(dir.scale(currentDistance)).add(right.scale(shoulderOffset));
        } else {
            // Backward
            targetPos = eye.subtract(dir.scale(currentDistance));
        }

        // Block collision raycast so the camera never clips through walls or ground
        if (mc.level != null) {
            HitResult hit = mc.level.clip(new ClipContext(
                    eye,
                    targetPos,
                    ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE,
                    mc.player
            ));
            if (hit.getType() != HitResult.Type.MISS) {
                Vec3 hitPos = hit.getLocation();
                Vec3 toEye = eye.subtract(hitPos);
                double distToEye = toEye.length();
                if (distToEye > 0.15) {
                    targetPos = hitPos.add(toEye.normalize().scale(0.12));
                } else {
                    targetPos = eye;
                }
            }
        }

        cameraX = targetPos.x;
        cameraY = targetPos.y;
        cameraZ = targetPos.z;
    }

    private void updateReturn() {
        if (mc.player == null) {
            finishReturn();
            return;
        }

        long now = System.currentTimeMillis();
        float dt = lastReturnMs == -1L ? 0.016f : (now - lastReturnMs) / 1000.0f;
        lastReturnMs = now;
        if (dt > 0.1f) dt = 0.1f;
        if (dt <= 0.0f) dt = 0.016f;

        CameraType returnType = (cameraTypeForced && savedCameraType != null)
                ? savedCameraType
                : (originalCameraType != null ? originalCameraType : (mc.options != null ? mc.options.getCameraType() : CameraType.FIRST_PERSON));

        float targetYaw = getReturnTargetYaw(returnType);
        float targetPitch = getReturnTargetPitch(returnType);

        // 1. Position & Camera rotation interpolation
        boolean posDone;
        if (smoothReturn.getValue() && (Math.abs(returnFromDistance - returnTargetDistance) > 0.05
                || Math.abs(RotationHandler.getAngleDifference(targetYaw, returnFromYaw)) > 0.5f
                || Math.abs(targetPitch - returnFromPitch) > 0.5f)) {
            double duration = Math.max(0.05f, returnSpeed.getValueFloat()) * 1000.0;
            float progress = (float) ((now - returnStartMs) / duration);
            if (progress >= 1.0f) {
                progress = 1.0f;
                posDone = true;
            } else {
                posDone = false;
            }

            float ease = 1.0f - (1.0f - progress) * (1.0f - progress);
            currentDistance = returnFromDistance + (returnTargetDistance - returnFromDistance) * ease;
            cameraYaw = returnFromYaw + RotationHandler.getAngleDifference(targetYaw, returnFromYaw) * ease;
            cameraPitch = returnFromPitch + (targetPitch - returnFromPitch) * ease;
        } else {
            currentDistance = returnTargetDistance;
            cameraYaw = targetYaw;
            cameraPitch = targetPitch;
            posDone = true;
        }

        computeCameraPosition();

        // 2. Player aim steering (if Smooth exit sync)
        boolean steerDone;
        if (exitSync.isMode("Smooth")) {
            float dYaw = RotationHandler.getAngleDifference(steerTargetYaw, mc.player.getYRot());
            float dPitch = steerTargetPitch - mc.player.getXRot();

            float maxStep = steerSpeed.getValueFloat() * dt;
            float stepYaw = Mth.clamp(dYaw, -maxStep, maxStep);
            float stepPitch = Mth.clamp(dPitch, -maxStep, maxStep);

            // Anti-cheat GCD quantization
            if (mc.options != null && mc.options.sensitivity() != null) {
                float sens = mc.options.sensitivity().get().floatValue() * 0.6f + 0.2f;
                float gcd = sens * sens * sens * 1.2f;
                if (gcd > 0.0001f) {
                    if (Math.abs(stepYaw) >= gcd) {
                        stepYaw = Math.round(stepYaw / gcd) * gcd;
                    }
                    if (Math.abs(stepPitch) >= gcd) {
                        stepPitch = Math.round(stepPitch / gcd) * gcd;
                    }
                }
            }

            float newYaw = mc.player.getYRot() + stepYaw;
            float newPitch = Mth.clamp(mc.player.getXRot() + stepPitch, -90.0f, 90.0f);
            PlayerMouseRotationApplier.setLocalPlayerRotation(mc.player, newYaw, newPitch);

            steerDone = Math.abs(RotationHandler.getAngleDifference(steerTargetYaw, mc.player.getYRot())) < 1.0f
                    && Math.abs(steerTargetPitch - mc.player.getXRot()) < 1.0f;
        } else {
            steerDone = true;
        }

        if (posDone && steerDone) {
            finishReturn();
        }
    }

    private void finishReturn() {
        returning = false;
        if (exitSync.isMode("Smooth") && mc.player != null) {
            PlayerMouseRotationApplier.setLocalPlayerRotation(mc.player, steerTargetYaw, steerTargetPitch);
        }
        currentDistance = returnTargetDistance;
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

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (!isEnabled()) {
            if (returning && (mc.level == null || mc.player == null)) {
                finishReturn();
            }
            return;
        }

        if (mc.level == null || mc.player == null) {
            setEnabled(false);
            return;
        }

        if ((smoothTransfer.getValue() || perspective.isMode("Third Person"))
                && mc.options != null && mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        }
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (!isCameraActive() || !bodyReticle.getValue() || mc.player == null) return;

        // Rendered-frame body state so the reticle stays locked to the drawn body while moving.
        Vec3 eye = eyeAnchor();
        float bodyYaw = anchorYaw();
        float bodyPitch = anchorPitch();
        Vec3 bodyLook = Vec3.directionFromRotation(bodyPitch, bodyYaw);
        Vec3 aimTarget = eye.add(bodyLook.scale(4.5));

        float[] pt = ProjectionUtil.worldToScreen(aimTarget.x, aimTarget.y, aimTarget.z);
        if (pt == null) return;

        int col = reticleColor.getValue();

        // Subtle outer tactical ring
        float r = 7.0f;
        NvgUtil.strokeRounded(pt[0] - r, pt[1] - r, r * 2f, r * 2f, r, 1.0f, NvgUtil.withAlpha(col, 160));
        // Center point
        NvgUtil.fillCircle(pt[0], pt[1], 1.8f, col);
        // 4 crosshair ticks
        NvgUtil.drawLine(pt[0] - 11f, pt[1], pt[0] - 5f, pt[1], 1.2f, col);
        NvgUtil.drawLine(pt[0] + 5f, pt[1], pt[0] + 11f, pt[1], 1.2f, col);
        NvgUtil.drawLine(pt[0], pt[1] - 11f, pt[0], pt[1] - 5f, 1.2f, col);
        NvgUtil.drawLine(pt[0], pt[1] + 5f, pt[0], pt[1] + 11f, 1.2f, col);

        if (showAngle.getValue()) {
            float dYaw = Math.abs(RotationHandler.getAngleDifference(cameraYaw, bodyYaw));
            float dPitch = Math.abs(cameraPitch - bodyPitch);
            float totalAngle = (float) Math.sqrt(dYaw * dYaw + dPitch * dPitch);

            String tag = String.format("Aim: %.0f°", totalAngle);
            float fontSize = 9.0f;
            float textW = NvgUtil.textWidth(tag, fontSize);
            float badgeW = textW + 8f;
            float badgeH = 13f;
            float badgeX = pt[0] - badgeW / 2f;
            float badgeY = pt[1] + 10f;

            NvgUtil.fillRounded(badgeX, badgeY, badgeW, badgeH, 3.0f, NvgUtil.withAlpha(0x000000, 160));
            NvgUtil.strokeRounded(badgeX, badgeY, badgeW, badgeH, 3.0f, 1.0f, NvgUtil.withAlpha(col, 180));
            NvgUtil.drawText(tag, badgeX + 4f, badgeY + 1.5f, fontSize, NvgUtil.withAlpha(0xFFFFFF, 240), NvgUtil.ALIGN_LEFT_TOP);
        }
    }

    private void applyPerspective() {
        if (mc.options == null) return;

        if (originalCameraType == null) {
            originalCameraType = mc.options.getCameraType();
        }

        CameraType current = mc.options.getCameraType();
        CameraType forced = null;
        if (smoothTransfer.getValue() || perspective.isMode("Third Person")) {
            forced = CameraType.THIRD_PERSON_BACK;
        } else if (perspective.isMode("First Person")) {
            forced = CameraType.FIRST_PERSON;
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
        if (cameraTypeForced && mc.options != null && savedCameraType != null) {
            mc.options.setCameraType(savedCameraType);
        } else if (originalCameraType != null && mc.options != null) {
            mc.options.setCameraType(originalCameraType);
        }
        cameraTypeForced = false;
    }

    private float getReturnTargetYaw(CameraType type) {
        if (type == CameraType.THIRD_PERSON_FRONT) {
            return anchorYaw() + 180.0f;
        }
        return anchorYaw();
    }

    private float getReturnTargetPitch(CameraType type) {
        if (type == CameraType.THIRD_PERSON_FRONT) {
            return -anchorPitch();
        }
        return anchorPitch();
    }

    private double getVanillaThirdPersonDistance(CameraType type) {
        if (type == null || type.isFirstPerson()) return 0.0;
        double base = 4.0;
        if (mc.player != null) {
            base *= mc.player.getScale();
        }
        if (kat.respect.b2.bridge.ZoomBridge.isThirdPersonActive()) {
            base = kat.respect.b2.bridge.ZoomBridge.getThirdPersonDistance(base);
        }
        return base;
    }
}
