package kat.respect.b2.module.modules.render;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.bridge.FreeLookBridge;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.util.PlayerMouseRotationApplier;
import kat.respect.b2.util.ProjectionUtil;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public class FreeCam extends Module implements FreeLookBridge.Hook {

    private static FreeCam instance;

    public static FreeCam get() {
        if (instance == null && ModuleManager.INSTANCE != null) {
            instance = ModuleManager.INSTANCE.getModule(FreeCam.class);
        }
        return instance;
    }

    private final NumberSetting speed = new NumberSetting("Speed", "Camera speed in blocks/second (sprint doubles it)", 8.0, 0.5, 60.0, 0.5);
    private final NumberSetting sensitivity = new NumberSetting("Sensitivity", "Mouse sensitivity multiplier", 1.0, 0.1, 2.0, 0.05);
    private final BooleanSetting staySneaking = new BooleanSetting("Stay Sneaking",
            "Keep the sneak key held if you were sneaking when enabling", true);
    private final BooleanSetting renderBody = new BooleanSetting("Render Body",
            "Render your real player body while the camera is detached (third person). Disable for a body-less first-person lens", true);

    // Smooth Transfer settings
    private final BooleanSetting smoothTransfer = new BooleanSetting("Smooth Transfer",
            "Smoothly fly out of the player body on enable", true);
    private final ModeSetting transferMode = new ModeSetting("Transfer Mode",
            "Direction to fly out from the player body", "Backward", List.of("Backward", "Forward", "Momentum"));
    private final NumberSetting transferDistance = new NumberSetting("Transfer Distance",
            "Distance the camera glides during transfer in blocks", 4.0, 1.0, 12.0, 0.5);
    private final NumberSetting transferDuration = new NumberSetting("Transfer Duration",
            "Duration of fly-out animation in seconds", 0.6, 0.1, 2.0, 0.05);

    // Enhancement 1: Cinematic Inertia settings
    private final BooleanSetting inertia = new BooleanSetting("Inertia",
            "Smoothly accelerates and coasts the camera to a stop like a cinematic drone", true);
    private final NumberSetting friction = new NumberSetting("Friction",
            "How quickly the camera decelerates to a stop when keys are released", 8.0, 1.0, 20.0, 0.5);

    // Enhancement 2: Body Tether & Distance HUD settings
    private final BooleanSetting bodyTracer = new BooleanSetting("Body Tracer",
            "Render a glowing tether line to your real player body", true);
    private final BooleanSetting showDistance = new BooleanSetting("Show Distance",
            "Display a real-time distance badge above your player body", true);
    private final ColorSetting tracerColor = new ColorSetting("Tracer Color",
            "Color of the body tracer tether", 0xFF00E5FF);

    // Exit sync & steer settings
    private final ModeSetting exitSync = new ModeSetting("Exit Sync",
            "How player aim matches camera on exit. None keeps original aim, Snap jumps immediately, Smooth steers safely to avoid anti-cheat bans",
            "Smooth", List.of("None", "Snap", "Smooth"));
    private final NumberSetting steerSpeed = new NumberSetting("Steer Speed",
            "Rate to steer the player's real aim in degrees per second", 180.0, 30.0, 720.0, 10.0);
    private final BooleanSetting smoothReturn = new BooleanSetting("Smooth Return",
            "Smoothly glides the camera back to the player body on exit", true);
    private final NumberSetting returnDuration = new NumberSetting("Return Duration",
            "Seconds the camera takes to return to player", 0.5, 0.1, 2.0, 0.05);

    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;

    private CameraType savedCameraType;
    private CameraType originalCameraType;
    private boolean cameraTypeForced;
    private boolean sneakOnEnable;
    private long lastFrameMs;

    // Smooth Transfer state
    private boolean transferring;
    private long transferStartMs;
    private float transferPrevEase;
    private Vec3 flyVector;

    // Return & Steer state
    private boolean returning;
    private long returnStartMs;
    private long lastReturnMs;
    private double returnStartX;
    private double returnStartY;
    private double returnStartZ;
    private float returnStartYaw;
    private float returnStartPitch;
    private float targetYaw;
    private float targetPitch;

    // Cinematic Inertia state
    private double velX;
    private double velY;
    private double velZ;

    private static final Minecraft mc = Minecraft.getInstance();

    public FreeCam() {
        super("FreeCam", "Lets you look around freely outside your body", Category.RENDER);

        transferMode.setVisibility(smoothTransfer::getValue);
        transferDistance.setVisibility(() -> smoothTransfer.getValue() && !transferMode.isMode("Momentum"));
        transferDuration.setVisibility(smoothTransfer::getValue);

        friction.setVisibility(inertia::getValue);
        showDistance.setVisibility(bodyTracer::getValue);
        tracerColor.setVisibility(bodyTracer::getValue);

        steerSpeed.setVisibility(() -> exitSync.isMode("Smooth"));
        returnDuration.setVisibility(smoothReturn::getValue);

        addSettings(speed, sensitivity, staySneaking, renderBody,
                smoothTransfer, transferMode, transferDistance, transferDuration,
                inertia, friction, bodyTracer, showDistance, tracerColor,
                exitSync, steerSpeed, smoothReturn, returnDuration);
        instance = this;
        FreeLookBridge.register(this);
    }

    /**
     * Interpolated eye position of the real body for the frame being rendered. Anchoring on this
     * (instead of the raw tick position) is what keeps the camera glued to the smoothly rendered
     * body instead of stepping once per tick while the player is moving.
     */
    private Vec3 eyeAnchor() {
        if (FreeLookBridge.hasEyeAnchor()) {
            return new Vec3(FreeLookBridge.getEyeAnchorX(), FreeLookBridge.getEyeAnchorY(), FreeLookBridge.getEyeAnchorZ());
        }
        if (mc.player == null) return Vec3.ZERO;
        return mc.player.getEyePosition(FreeLookBridge.getPartialTick());
    }

    /** Body aim for the rendered frame (partial-tick interpolated). */
    private float anchorYaw() {
        return mc.player == null ? 0.0f : mc.player.getYRot(FreeLookBridge.getPartialTick());
    }

    private float anchorPitch() {
        return mc.player == null ? 0.0f : mc.player.getXRot(FreeLookBridge.getPartialTick());
    }

    /** Aborts a running return animation so two free cameras never fight over the same frame. */
    public void abortCameraReturn() {
        if (!returning) return;
        returning = false;
        transferring = false;
        if (cameraTypeForced && mc.options != null && savedCameraType != null) {
            mc.options.setCameraType(savedCameraType);
        }
        cameraTypeForced = false;
    }

    /**
     * Keeps the camera detached so the real body renders (vanilla only draws the local player when
     * {@code Camera.isDetached()}, which is {@code !cameraType.isFirstPerson()}).
     */
    private void applyCameraType() {
        if (mc.options == null) return;
        if (originalCameraType == null) {
            originalCameraType = mc.options.getCameraType();
        }
        CameraType desired = renderBody.getValue() ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON;
        CameraType current = mc.options.getCameraType();
        if (current == desired) return;
        if (!cameraTypeForced) {
            savedCameraType = current;
            cameraTypeForced = true;
        }
        mc.options.setCameraType(desired);
    }

    @Override
    public boolean isCameraActive() {
        return isEnabled() || returning;
    }

    @Override
    public boolean overridesPosition() {
        return isEnabled() || returning;
    }

    @Override
    public boolean capturesTurn() {
        return isEnabled();
    }

    @Override
    public double getCameraX() {
        return x;
    }

    @Override
    public double getCameraY() {
        return y;
    }

    @Override
    public double getCameraZ() {
        return z;
    }

    @Override
    public float getCameraYaw() {
        return yaw;
    }

    @Override
    public float getCameraPitch() {
        return pitch;
    }

    @Override
    public void applyTurn(double xDelta, double yDelta) {
        if (!isEnabled()) return;
        yaw += (float) xDelta * 0.15f * sensitivity.getValueFloat();
        pitch += (float) yDelta * 0.15f * sensitivity.getValueFloat();
        pitch = Mth.clamp(pitch, -90.0f, 90.0f);
    }

    @Override
    public void onFrame() {
        if (returning) {
            updateReturn();
            return;
        }
        if (!isEnabled()) return;
        updateTransfer();
        pollMovementKeys();
    }

    private void updateTransfer() {
        if (!transferring) return;
        long now = System.currentTimeMillis();
        float duration = Math.max(0.05f, transferDuration.getValueFloat());
        float progress = (float) ((now - transferStartMs) / (duration * 1000.0));
        if (progress >= 1.0f) {
            progress = 1.0f;
            transferring = false;
        }
        // Smooth cubic ease out
        float ease = 1.0f - (float) Math.pow(1.0f - progress, 3.0);
        float deltaEase = ease - transferPrevEase;
        transferPrevEase = ease;

        if (flyVector != null) {
            x += flyVector.x * deltaEase;
            y += flyVector.y * deltaEase;
            z += flyVector.z * deltaEase;
        }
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

        Vec3 eye = eyeAnchor();
        Vec3 targetPos;
        float targetReturnYaw;
        float targetReturnPitch;

        if (returnType != null && !returnType.isFirstPerson()) {
            double dist = getVanillaThirdPersonDistance(returnType);
            if (returnType == CameraType.THIRD_PERSON_FRONT) {
                targetReturnYaw = anchorYaw() + 180.0f;
                targetReturnPitch = -anchorPitch();
                Vec3 look = Vec3.directionFromRotation(anchorPitch(), anchorYaw());
                targetPos = eye.add(look.scale(dist));
            } else {
                targetReturnYaw = anchorYaw();
                targetReturnPitch = anchorPitch();
                Vec3 look = Vec3.directionFromRotation(targetReturnPitch, targetReturnYaw);
                targetPos = eye.subtract(look.scale(dist));
            }

            if (mc.level != null && mc.player != null) {
                HitResult hit = mc.level.clip(new ClipContext(
                        eye,
                        targetPos,
                        ClipContext.Block.VISUAL,
                        ClipContext.Fluid.NONE,
                        mc.player
                ));
                if (hit.getType() != HitResult.Type.MISS) {
                    Vec3 hitLoc = hit.getLocation();
                    Vec3 toEye = eye.subtract(hitLoc);
                    if (toEye.length() > 0.15) {
                        targetPos = hitLoc.add(toEye.normalize().scale(0.12));
                    } else {
                        targetPos = eye;
                    }
                }
            }
        } else {
            targetReturnYaw = anchorYaw();
            targetReturnPitch = anchorPitch();
            targetPos = eye;
        }

        // 1. Camera position & rotation interpolation
        boolean posDone;
        if (smoothReturn.getValue()) {
            float duration = Math.max(0.05f, returnDuration.getValueFloat());
            float progress = (float) ((now - returnStartMs) / (duration * 1000.0));
            if (progress >= 1.0f) {
                progress = 1.0f;
                posDone = true;
            } else {
                posDone = false;
            }
            // Ease out quadratic
            float ease = 1.0f - (1.0f - progress) * (1.0f - progress);
            x = returnStartX + (targetPos.x - returnStartX) * ease;
            y = returnStartY + (targetPos.y - returnStartY) * ease;
            z = returnStartZ + (targetPos.z - returnStartZ) * ease;

            yaw = returnStartYaw + RotationHandler.getAngleDifference(targetReturnYaw, returnStartYaw) * ease;
            pitch = returnStartPitch + (targetReturnPitch - returnStartPitch) * ease;
        } else {
            x = targetPos.x;
            y = targetPos.y;
            z = targetPos.z;
            yaw = targetReturnYaw;
            pitch = targetReturnPitch;
            posDone = true;
        }

        // 2. Player aim steering (if Smooth exit sync)
        boolean steerDone;
        if (exitSync.isMode("Smooth")) {
            float dYaw = RotationHandler.getAngleDifference(targetYaw, mc.player.getYRot());
            float dPitch = targetPitch - mc.player.getXRot();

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

            steerDone = Math.abs(RotationHandler.getAngleDifference(targetYaw, mc.player.getYRot())) < 1.0f
                    && Math.abs(targetPitch - mc.player.getXRot()) < 1.0f;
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
            PlayerMouseRotationApplier.setLocalPlayerRotation(mc.player, targetYaw, targetPitch);
        }
        if (cameraTypeForced && mc.options != null && savedCameraType != null) {
            mc.options.setCameraType(savedCameraType);
        } else if (originalCameraType != null && mc.options != null) {
            mc.options.setCameraType(originalCameraType);
        }
        cameraTypeForced = false;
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

    private boolean keyDown(KeyMapping bind) {
        if (bind == null || mc.getWindow() == null) return false;
        try {
            InputConstants.Key key = InputConstants.getKey(bind.saveString());
            if (key == null || key.equals(InputConstants.UNKNOWN)) return false;
            long handle = mc.getWindow().handle();
            if (key.getType() == InputConstants.Type.MOUSE) {
                return GLFW.glfwGetMouseButton(handle, key.getValue()) == GLFW.GLFW_PRESS;
            }
            return GLFW.glfwGetKey(handle, key.getValue()) == GLFW.GLFW_PRESS;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean f3Down() {
        return mc.getWindow() != null && GLFW.glfwGetKey(mc.getWindow().handle(), GLFW.GLFW_KEY_F3) == GLFW.GLFW_PRESS;
    }

    private void pollMovementKeys() {
        boolean active = mc.screen == null && !f3Down();
        double moveSpeed = speed.getValue().doubleValue() * (keyDown(mc.options.keySprint) ? 2.0 : 1.0);

        Vec3 forward = Vec3.directionFromRotation(0.0f, yaw);
        Vec3 right = Vec3.directionFromRotation(0.0f, yaw + 90.0f);

        double targetVx = 0;
        double targetVy = 0;
        double targetVz = 0;

        if (active && keyDown(mc.options.keyUp)) {
            targetVx += forward.x * moveSpeed;
            targetVz += forward.z * moveSpeed;
        }
        if (active && keyDown(mc.options.keyDown)) {
            targetVx -= forward.x * moveSpeed;
            targetVz -= forward.z * moveSpeed;
        }
        if (active && keyDown(mc.options.keyRight)) {
            targetVx += right.x * moveSpeed;
            targetVz += right.z * moveSpeed;
        }
        if (active && keyDown(mc.options.keyLeft)) {
            targetVx -= right.x * moveSpeed;
            targetVz -= right.z * moveSpeed;
        }
        if (active && keyDown(mc.options.keyJump)) targetVy += moveSpeed;
        if (active && keyDown(mc.options.keyShift)) targetVy -= moveSpeed;

        long now = System.currentTimeMillis();
        float dt = (now - lastFrameMs) / 1000.0f;
        lastFrameMs = now;
        if (dt > 0.1f) dt = 0.1f;
        if (dt <= 0.0f) dt = 0.016f;

        if (inertia.getValue()) {
            double factor = Math.min(1.0, dt * friction.getValue().doubleValue());
            velX += (targetVx - velX) * factor;
            velY += (targetVy - velY) * factor;
            velZ += (targetVz - velZ) * factor;

            if (Math.abs(velX) < 0.0001) velX = 0;
            if (Math.abs(velY) < 0.0001) velY = 0;
            if (Math.abs(velZ) < 0.0001) velZ = 0;

            x += velX * dt;
            y += velY * dt;
            z += velZ * dt;
        } else {
            velX = 0;
            velY = 0;
            velZ = 0;
            x += targetVx * dt;
            y += targetVy * dt;
            z += targetVz * dt;
        }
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

        FreeLook freeLook = FreeLook.get();
        if (freeLook != null) {
            if (freeLook.isEnabled()) freeLook.setEnabled(false);
            freeLook.abortCameraReturn();
        }

        originalCameraType = mc.options != null ? mc.options.getCameraType() : CameraType.FIRST_PERSON;
        boolean wasThirdPerson = originalCameraType != null && !originalCameraType.isFirstPerson();
        if (wasThirdPerson && mc.gameRenderer != null && mc.gameRenderer.getMainCamera() != null) {
            var cam = mc.gameRenderer.getMainCamera();
            yaw = cam.yRot();
            pitch = cam.xRot();
            Vec3 camPos = cam.position();
            x = camPos.x;
            y = camPos.y;
            z = camPos.z;
            transferring = false;
            flyVector = null;
        } else {
            yaw = anchorYaw();
            pitch = anchorPitch();
            Vec3 eye = eyeAnchor();
            x = eye.x;
            y = eye.y;
            z = eye.z;

            if (smoothTransfer.getValue()) {
                transferring = true;
                transferStartMs = System.currentTimeMillis();
                transferPrevEase = 0.0f;
                double dist = transferDistance.getValue();
                if (transferMode.isMode("Forward")) {
                    Vec3 look = Vec3.directionFromRotation(pitch, yaw);
                    flyVector = look.scale(dist);
                } else if (transferMode.isMode("Backward")) {
                    Vec3 look = Vec3.directionFromRotation(pitch, yaw);
                    flyVector = look.scale(-dist);
                } else if (transferMode.isMode("Momentum")) {
                    Vec3 vel = mc.player.getDeltaMovement();
                    if (vel.lengthSqr() > 0.002) {
                        flyVector = vel.normalize().scale(Math.max(dist, vel.length() * 15.0));
                    } else {
                        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
                        flyVector = look.scale(-dist);
                    }
                }
            } else {
                transferring = false;
                flyVector = null;
            }
        }
        velX = 0;
        velY = 0;
        velZ = 0;
        lastFrameMs = System.currentTimeMillis();
        sneakOnEnable = mc.player.isShiftKeyDown();

        applyCameraType();
    }

    @Override
    protected void onDisable() {
        releaseKeys();
        transferring = false;

        if (mc.player == null) {
            finishReturn();
            return;
        }

        if (exitSync.isMode("Snap")) {
            PlayerMouseRotationApplier.setLocalPlayerRotation(mc.player, yaw, pitch);
        }

        CameraType returnType = (cameraTypeForced && savedCameraType != null)
                ? savedCameraType
                : (originalCameraType != null ? originalCameraType : (mc.options != null ? mc.options.getCameraType() : CameraType.FIRST_PERSON));

        boolean shouldSmoothReturn = smoothReturn.getValue();
        boolean shouldSmoothSteer = exitSync.isMode("Smooth");

        if (shouldSmoothReturn || shouldSmoothSteer) {
            returning = true;
            returnStartMs = System.currentTimeMillis();
            lastReturnMs = returnStartMs;
            returnStartX = x;
            returnStartY = y;
            returnStartZ = z;
            returnStartYaw = yaw;
            returnStartPitch = pitch;
            targetYaw = yaw;
            targetPitch = pitch;
        } else {
            finishReturn();
        }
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
        releaseKeys();
        if (staySneaking.getValue() && sneakOnEnable) {
            mc.options.keyShift.setDown(true);
        }
        applyCameraType();
    }

    private void releaseKeys() {
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyJump.setDown(false);
        if (!(staySneaking.getValue() && sneakOnEnable)) {
            mc.options.keyShift.setDown(false);
        }
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (!isCameraActive() || !bodyTracer.getValue() || mc.player == null || mc.getWindow() == null) return;

        // Project from the same interpolated body position the frame is drawing, otherwise the
        // tether and distance badge wobble against the smoothly rendered player while moving.
        Vec3 body = eyeAnchor();
        double eyeX = body.x;
        double eyeY = body.y;
        double eyeZ = body.z;

        double dx = eyeX - x;
        double dy = eyeY - y;
        double dz = eyeZ - z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.6) return;

        float[] pt = ProjectionUtil.worldToScreen(eyeX, eyeY, eyeZ);
        if (pt == null) return;

        float screenW = mc.getWindow().getGuiScaledWidth();
        float screenH = mc.getWindow().getGuiScaledHeight();

        int col = tracerColor.getValue();
        float alpha = (float) Math.min(1.0, Math.max(0.25, 1.0 - (dist / 200.0)));
        int lineCol = NvgUtil.withAlpha(col, Math.round(180 * alpha));

        NvgUtil.drawLine(screenW / 2f, screenH, pt[0], pt[1], 1.5f, lineCol);

        if (showDistance.getValue()) {
            String tag = String.format("Player: %.1fm", dist);
            float fontSize = 9.0f;
            float textW = NvgUtil.textWidth(tag, fontSize);
            float badgeW = textW + 8f;
            float badgeH = 14f;
            float badgeX = pt[0] - badgeW / 2f;
            float badgeY = pt[1] - badgeH - 4f;

            NvgUtil.fillRounded(badgeX, badgeY, badgeW, badgeH, 3.0f, NvgUtil.withAlpha(0x000000, 160));
            NvgUtil.strokeRounded(badgeX, badgeY, badgeW, badgeH, 3.0f, 1.0f, lineCol);
            NvgUtil.drawText(tag, badgeX + 4f, badgeY + 2f, fontSize, NvgUtil.withAlpha(0xFFFFFF, 240), NvgUtil.ALIGN_LEFT_TOP);
        }
    }
}
