package kat.respect.b2.rotation;

import kat.respect.b2.bridge.MovementBridge;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.module.Module;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Managed rotation engine — port of Vape's RotationManager onto the respect
 * event/mixin flow.
 *
 * Core idea: the rotation controller advances in mouse-pixel steps
 * (sensitivity-grid GCD quantization) and the resulting managed yaw/pitch is
 * applied to the player's REAL rotation during the tick (aiStep head) and
 * restored after the move packet (sendPosition return). Vanilla then sends the
 * rotation packets naturally — including while standing still — and every
 * packet yaw is an exact integer multiple of the mouse GCD, so the deltas are
 * always reachable by real mouse input.
 *
 * Movement correction (PROPER): while a controller is active the WASD key
 * states are remapped before ClientInput.tick so the player keeps moving in
 * the pre-flick direction even though the camera rotates.
 */
public class RotationManager {
    public static final RotationManager INSTANCE = new RotationManager();

    private static final Minecraft mc = Minecraft.getInstance();
    private static final float MOVEMENT_THRESHOLD = 0.075f;

    private enum OverrideState { NONE, PRESS, RELEASE }

    private MouseRotationController activeController;
    private float managedYaw;
    private float managedPitch;
    private float mouseSensitivity = 0.5f;

    public final RotationControlClaim rotationControlClaim = new RotationControlClaim();

    private boolean playerYawRestorePending;
    private float savedPlayerYaw;
    private float savedPlayerPitch;

    private boolean movementCorrection = true;
    private boolean movementKeysRemapped;
    private boolean strafeInvert;
    private boolean cameraMode;
    private final boolean[] savedKeyStates = new boolean[4];
    private KeyMapping[] remappedKeys;
    private OverrideState forwardOverride = OverrideState.NONE;

    private double controllerUpdateAccumulator;
    private int controllerUpdatesThisTick;

    static {
        EventBus.INSTANCE.subscribe(INSTANCE);
    }

    private RotationManager() {
    }

    // =========================================================================
    //  Public API for modules
    // =========================================================================

    public void setMovementCorrection(boolean enabled) {
        this.movementCorrection = enabled;
    }

    public boolean isMovementCorrectionEnabled() {
        return movementCorrection;
    }

    public float getMouseSensitivity() {
        return mouseSensitivity;
    }

    public MouseRotationController getActiveController() {
        return activeController;
    }

    public boolean isControllerUpdating() {
        return activeController != null && !activeController.isComplete();
    }

    public boolean hasAdaptiveController() {
        return activeController instanceof AdaptiveRotationController;
    }

    public float getManagedYaw() {
        return hasAdaptiveController() ? managedYaw : (mc.player != null ? mc.player.getYRot() : 0.0f);
    }

    public float getManagedPitch() {
        return hasAdaptiveController() ? managedPitch : (mc.player != null ? mc.player.getXRot() : 0.0f);
    }

    /**
     * The rotation rotation-carrying packets must claim right now — the single source
     * of truth for packet rewriting, mirroring the LocalPlayerMixin hook priority
     * exactly (ServerRotationHandler → eased RotationHandler → managed controller).
     * A use-item packet rewritten with this rotation is always validated by the
     * anti-cheat against the same tick's move packet, which carries the identical
     * value, so the use never mismatches the movement rotation.
     *
     * @return {yaw, pitch} of the currently managed rotation, or null when none.
     */
    public static float[] getPacketRotation() {
        if (ServerRotationHandler.isHasSilentRotation()) {
            return new float[]{ServerRotationHandler.getServerYaw(), ServerRotationHandler.getServerPitch()};
        }
        if (RotationHandler.isSilentActive()) {
            return new float[]{RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch()};
        }
        if (INSTANCE.isControllerUpdating()) {
            return new float[]{
                    INSTANCE.getManagedYaw(),
                    Mth.clamp(INSTANCE.getManagedPitch(), -90.0f, 90.0f)
            };
        }
        return null;
    }

    /**
     * Updates-per-tick scale that keeps rotation speed constant in game time
     * across sensitivities: 50 updates/tick at sensitivity 0.5.
     */
    public float getSensitivityTimeScale() {
        float sensitivityBase = mouseSensitivity * 0.6f + 0.2f;
        float currentScale = sensitivityBase * sensitivityBase * sensitivityBase * 8.0f;
        return 1.0f / currentScale;
    }

    public void setController(MouseRotationController controller) {
        if (activeController == controller) {
            return;
        }
        if (activeController instanceof AdaptiveRotationController previous
                && controller instanceof AdaptiveRotationController next) {
            previous.setRelativeMode(true);
            previous.setComplete(true);
            next.setRelativeMode(false);
            next.setCurrentYaw(previous.getRenderedYaw());
            next.setCurrentPitch(previous.getRenderedPitch());
        }
        if (activeController == null && controller instanceof AdaptiveRotationController adaptive) {
            managedYaw = adaptive.getRenderedYaw();
            managedPitch = adaptive.getRenderedPitch();
        }
        if (activeController == null && !(controller instanceof AdaptiveRotationController)
                && mc.player != null) {
            controller.renderedYaw = mc.player.getYRot();
            controller.renderedPitch = mc.player.getXRot();
        }
        activeController = controller;
    }

    /** Releases a controller; adaptive controllers enter relative snap-back mode. */
    public void releaseController(MouseRotationController controller) {
        if (activeController != null && activeController == controller) {
            if (activeController instanceof AdaptiveRotationController adaptive) {
                adaptive.setRelativeMode(true);
            } else {
                activeController.setRetainAfterCompletion(false);
                activeController.setComplete(true);
            }
        }
    }

    public void setForwardMovementOverride(boolean pressed) {
        forwardOverride = pressed ? OverrideState.PRESS : OverrideState.NONE;
    }

    public void suppressForwardMovement() {
        forwardOverride = OverrideState.RELEASE;
    }

    public void setStrafeInvert(boolean enabled) {
        this.strafeInvert = enabled;
    }

    public boolean isStrafeInvertEnabled() {
        return strafeInvert;
    }

    /**
     * Camera mode: the managed rotation becomes the player's real view — the
     * rotation is applied every tick and never restored, and WASD input is
     * left untouched so movement follows the new view like vanilla.
     */
    public void setCameraMode(boolean enabled) {
        this.cameraMode = enabled;
    }

    public boolean isCameraMode() {
        return cameraMode;
    }

    /** Releases a controller owned by the given module, plus its claim. */
    public void releaseOwned(Module requester) {
        if (rotationControlClaim.getCurrentOwner() == requester && activeController != null) {
            releaseController(activeController);
        }
        rotationControlClaim.release(requester);
    }

    /** True while a released adaptive controller is still snapping back to the camera. */
    public boolean isStillReturning() {
        return activeController instanceof AdaptiveRotationController controller
                && controller.isRelativeMode() && !controller.isComplete();
    }

    // =========================================================================
    //  Tick flow (called from LocalPlayerMixin)
    // =========================================================================

    /** Called at the very start of aiStep, before any other rotation handlers. */
    public void onPlayerTickHead(LocalPlayer player) {
        if (mc.options != null) {
            mouseSensitivity = mc.options.sensitivity().get().floatValue();
        }
        if (activeController == null || player == null) {
            activeController = null;
            controllerUpdateAccumulator = 0.0;
            controllerUpdatesThisTick = 0;
            return;
        }
        if (activeController.isComplete() && !activeController.shouldRetainAfterCompletion()) {
            activeController = null;
            controllerUpdateAccumulator = 0.0;
            controllerUpdatesThisTick = 0;
            return;
        }
        double targetUpdates = Math.round(50.0f * getSensitivityTimeScale());
        double remainingUpdates = Math.max(targetUpdates - controllerUpdatesThisTick, 0.0);
        advanceControllerUpdates(remainingUpdates, player);
        controllerUpdatesThisTick = 0;
        if (hasAdaptiveController()) {
            AdaptiveRotationController controller = (AdaptiveRotationController) activeController;
            managedYaw = controller.getRenderedYaw();
            managedPitch = Mth.clamp(controller.getRenderedPitch(), -90.0f, 90.0f);
        } else {
            managedYaw = activeController.renderedYaw;
            managedPitch = Mth.clamp(activeController.renderedPitch, -90.0f, 90.0f);
        }
        applyManagedRotation(true);
    }

    /** Called at sendPosition return, after the move packet went out. */
    public void onSendPositionPost(LocalPlayer player) {
        if (cameraMode || MovementBridge.isChangeLook()) {
            playerYawRestorePending = false;
            return;
        }
        if (movementKeysRemapped) {
            restoreMovementKeyStates();
            movementKeysRemapped = false;
        }
        applyManagedRotation(false);
    }

    /** Fallback restore at LocalPlayer.tick return (airborne ticks skip sendPosition). */
    public void onPlayerTickReturn(LocalPlayer player) {
        if (cameraMode || MovementBridge.isChangeLook()) {
            playerYawRestorePending = false;
            return;
        }
        if (movementKeysRemapped) {
            restoreMovementKeyStates();
            movementKeysRemapped = false;
        }
        applyManagedRotation(false);
    }

    /** Recomputes the managed rotation from the active controller state. */
    private void refreshManagedRotation() {
        if (hasAdaptiveController()) {
            AdaptiveRotationController controller = (AdaptiveRotationController) activeController;
            managedYaw = controller.getRenderedYaw();
            managedPitch = Mth.clamp(controller.getRenderedPitch(), -90.0f, 90.0f);
        } else if (activeController != null) {
            managedYaw = activeController.renderedYaw;
            managedPitch = Mth.clamp(activeController.renderedPitch, -90.0f, 90.0f);
        }
    }

    /** Advances the active controller immediately and applies the rotation now. */
    public void advanceAndApplyNow(int iterations) {
        if (activeController == null || mc.player == null) {
            return;
        }
        for (int i = 0; i < iterations; i++) {
            activeController.update(mc.player, mc.screen != null);
            activeController.applyPendingMovement(mc.screen != null);
        }
        refreshManagedRotation();
        applyManagedRotation(true);
    }

    /** Instantly places the managed rotation at the target (BLATANT aim). */
    public void snapControllerToTarget(float yaw, float pitch) {
        if (!(activeController instanceof AdaptiveRotationController controller)) {
            return;
        }
        controller.setCurrentYaw(yaw);
        controller.setCurrentPitch(Mth.clamp(pitch, -90.0f, 90.0f));
        refreshManagedRotation();
        applyManagedRotation(true);
    }

    private void advanceControllerUpdates(double updateCount, LocalPlayer player) {
        controllerUpdateAccumulator += updateCount;
        int wholeUpdates = (int) Math.round(controllerUpdateAccumulator);
        boolean screenOpen = mc.screen != null;
        for (int i = 0; i < wholeUpdates; i++) {
            try {
                activeController.update(player, screenOpen);
                activeController.applyPendingMovement(screenOpen);
            } catch (Exception ignored) {
            }
            controllerUpdatesThisTick++;
        }
        controllerUpdateAccumulator -= wholeUpdates;
    }

    /** Applies/restores the managed rotation on the player's real yaw/pitch. */
    public void applyManagedRotation(boolean apply) {
        LocalPlayer player = mc.player;
        if (player == null) {
            playerYawRestorePending = false;
            return;
        }
        if (apply) {
            savedPlayerYaw = player.getYRot();
            savedPlayerPitch = player.getXRot();
            player.setYRot(managedYaw);
            player.yHeadRot = managedYaw;
            player.setXRot(managedPitch);
            playerYawRestorePending = true;
        } else if (playerYawRestorePending && !MovementBridge.isChangeLook()) {
            player.setYRot(savedPlayerYaw);
            player.yHeadRot = savedPlayerYaw;
            player.setXRot(savedPlayerPitch);
            playerYawRestorePending = false;
        }
    }

    // =========================================================================
    //  Movement correction (PROPER): keep velocity direction during the flick
    // =========================================================================

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerTick(PlayerTickEvent event) {
        LocalPlayer player = mc.player;
        if (player == null || !(player.input instanceof ClientInput input)) {
            movementKeysRemapped = false;
            return;
        }
        if (!movementCorrection || !hasAdaptiveController() || cameraMode) {
            movementKeysRemapped = false;
            return;
        }
        Input keys = input.keyPresses;
        if (keys == null || !(keys.forward() || keys.backward() || keys.left() || keys.right())) {
            movementKeysRemapped = false;
            return;
        }
        AdaptiveRotationController controller = (AdaptiveRotationController) activeController;
        float referenceYaw = controller.getReferenceYaw();
        float movementYaw = adjustMovementYaw(referenceYaw, keys.forward(), keys.left(), keys.right(), keys.backward());
        float relativeYaw = Mth.wrapDegrees(Mth.wrapDegrees(managedYaw) - movementYaw);
        float relativeRadians = relativeYaw * (float) (Math.PI / 180.0);
        float forwardProjection = (float) Math.cos(relativeRadians);
        float leftProjection = (float) Math.sin(relativeRadians);
        boolean pressForward = forwardProjection >= MOVEMENT_THRESHOLD;
        boolean pressLeft = leftProjection >= MOVEMENT_THRESHOLD;
        boolean pressRight = leftProjection <= -MOVEMENT_THRESHOLD;
        boolean pressBack = forwardProjection <= -MOVEMENT_THRESHOLD;
        if (forwardOverride == OverrideState.PRESS) {
            pressForward = true;
            pressBack = false;
        } else if (forwardOverride == OverrideState.RELEASE) {
            pressForward = false;
            pressBack = false;
        }
        if (strafeInvert) {
            boolean swap = pressLeft;
            pressLeft = pressRight;
            pressRight = swap;
        }
        Options options = mc.options;
        KeyMapping forwardKey = options.keyUp;
        KeyMapping leftKey = options.keyLeft;
        KeyMapping rightKey = options.keyRight;
        KeyMapping backKey = options.keyDown;
        savedKeyStates[0] = forwardKey.isDown();
        savedKeyStates[1] = leftKey.isDown();
        savedKeyStates[2] = rightKey.isDown();
        savedKeyStates[3] = backKey.isDown();
        remappedKeys = new KeyMapping[]{forwardKey, leftKey, rightKey, backKey};
        forwardKey.setDown(pressForward);
        leftKey.setDown(pressLeft);
        rightKey.setDown(pressRight);
        backKey.setDown(pressBack);
        movementKeysRemapped = true;
    }

    private void restoreMovementKeyStates() {
        if (remappedKeys == null) {
            return;
        }
        for (int i = 0; i < remappedKeys.length; i++) {
            if (remappedKeys[i] != null) {
                remappedKeys[i].setDown(savedKeyStates[i]);
            }
        }
        remappedKeys = null;
    }

    /**
     * Rotates the given yaw by the pressed WASD combination (LB's getMovementDirectionOfInput).
     * The result feeds {@link kat.respect.b2.util.MovementUtil#withStrafe}, whose direction is
     * (-sin(yaw), cos(yaw)): at yaw 0 (south) strafing left must land on +X (east), so left is a
     * NEGATIVE offset. Vape's original had these signs flipped, which sent left-strafe boosts right.
     */
    public float adjustMovementYaw(float yaw, boolean forward, boolean left, boolean right, boolean back) {
        float adjustedYaw = yaw;
        if (forward && left) {
            adjustedYaw -= 45.0f;
        } else if (back && left) {
            adjustedYaw -= 135.0f;
        } else if (left) {
            adjustedYaw -= 90.0f;
        } else if (forward && right) {
            adjustedYaw += 45.0f;
        } else if (back && right) {
            adjustedYaw += 135.0f;
        } else if (right) {
            adjustedYaw += 90.0f;
        } else if (back) {
            adjustedYaw += 180.0f;
        }
        return adjustedYaw;
    }

    // =========================================================================
    //  Managed mouse-over: the crosshair follows the managed rotation
    // =========================================================================

    /**
     * Recomputes the vanilla crosshair pick under the managed rotation and
     * writes it into Minecraft.hitResult / crosshairPickEntity, so the attack
     * pipeline hits the target even though the real camera never moves.
     */
    public void applyManagedMouseOver() {
        LocalPlayer player = mc.player;
        if (player == null || !hasAdaptiveController()) {
            return;
        }
        float savedYaw = player.getYRot();
        float savedPitch = player.getXRot();
        player.setYRot(managedYaw);
        player.yHeadRot = managedYaw;
        player.setXRot(managedPitch);
        HitResult hitResult = player.raycastHitResult(1.0f, mc.getCameraEntity());
        player.setYRot(savedYaw);
        player.yHeadRot = savedYaw;
        player.setXRot(savedPitch);
        mc.hitResult = hitResult;
        mc.crosshairPickEntity = hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
    }

    /**
     * Entity under the crosshair, raycast with the managed rotation (falls
     * back to the real look when no controller is active). Honors the Reach /
     * Hitbox modules through the vanilla pick mixins.
     */
    public Entity rayTraceUsingManagedRotation() {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return null;
        }
        if (hasAdaptiveController()) {
            float savedYaw = player.getYRot();
            float savedPitch = player.getXRot();
            player.setYRot(managedYaw);
            player.yHeadRot = managedYaw;
            player.setXRot(managedPitch);
            HitResult hitResult = player.raycastHitResult(1.0f, mc.getCameraEntity());
            player.setYRot(savedYaw);
            player.yHeadRot = savedYaw;
            player.setXRot(savedPitch);
            return hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
        }
        HitResult hitResult = player.raycastHitResult(1.0f, mc.getCameraEntity());
        return hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
    }

    // =========================================================================
    //  Packet handling
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPacketReceive(PacketEvent event) {
        if (!event.isReceive() || event.isCancelled() || !hasAdaptiveController()) {
            return;
        }
        if (!(event.getPacket() instanceof ClientboundPlayerPositionPacket)) {
            return;
        }
        // Server teleported us mid-flick: a relative-mode controller just
        // snap-backs, an absolute controller recomputes from the eye position
        // on the next update, so neither fights the teleport.
        ((AdaptiveRotationController) activeController).setComplete(true);
    }
}