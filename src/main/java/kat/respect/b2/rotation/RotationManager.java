package kat.respect.b2.rotation;

import kat.respect.b2.bridge.MovementBridge;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.module.Module;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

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
    private boolean strafeInvert;
    private boolean cameraMode;
    private OverrideState forwardOverride = OverrideState.NONE;

    private double controllerUpdateAccumulator;
    private int controllerUpdatesThisTick;

    static {
        EventBus.INSTANCE.subscribe(INSTANCE);
    }

    private RotationManager() {
    }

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

    public void setCameraMode(boolean enabled) {
        this.cameraMode = enabled;
    }

    public boolean isCameraMode() {
        return cameraMode;
    }

    public void releaseOwned(Module requester) {
        if (rotationControlClaim.getCurrentOwner() == requester && activeController != null) {
            releaseController(activeController);
        }
        rotationControlClaim.release(requester);
    }

    public boolean isStillReturning() {
        return activeController instanceof AdaptiveRotationController controller
                && controller.isRelativeMode() && !controller.isComplete();
    }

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

    public void onSendPositionPost(LocalPlayer player) {
        if (cameraMode || MovementBridge.isChangeLook()) {
            playerYawRestorePending = false;
            return;
        }
        applyManagedRotation(false);
    }

    public void onPlayerTickReturn(LocalPlayer player) {
        if (cameraMode || MovementBridge.isChangeLook()) {
            playerYawRestorePending = false;
            return;
        }
        applyManagedRotation(false);
    }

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

    public void onInputTick(LocalPlayer player) {
        if (player == null || !(player.input instanceof ClientInput input)) {
            return;
        }
        if (!movementCorrection || cameraMode) {
            return;
        }

        float aimYaw = 0f;
        boolean hasAim = false;

        float[] packetRot = getPacketRotation();
        if (packetRot != null) {
            aimYaw = packetRot[0];
            hasAim = true;
        } else if (hasAdaptiveController()) {
            aimYaw = managedYaw;
            hasAim = true;
        }

        if (!hasAim) {
            return;
        }

        Input keys = input.keyPresses;
        if (keys == null || !(keys.forward() || keys.backward() || keys.left() || keys.right())) {
            return;
        }

        float referenceYaw = player.getYRot();
        if (hasAdaptiveController()) {
            referenceYaw = ((AdaptiveRotationController) activeController).getReferenceYaw();
        }

        float movementYaw = adjustMovementYaw(referenceYaw, keys.forward(), keys.left(), keys.right(), keys.backward());
        float relativeYaw = Mth.wrapDegrees(Mth.wrapDegrees(aimYaw) - movementYaw);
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
        input.keyPresses = new Input(
                pressForward, pressBack, pressLeft, pressRight,
                keys.jump(), keys.shift(), keys.sprint()
        );
    }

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

    public HitResult rayTraceHitResult() {
        LocalPlayer player = mc.player;
        if (player == null) {
            return null;
        }
        if (!hasAdaptiveController()) {
            return player.raycastHitResult(1.0f, mc.getCameraEntity());
        }
        float savedYaw = player.getYRot();
        float savedPitch = player.getXRot();
        player.setYRot(managedYaw);
        player.yHeadRot = managedYaw;
        player.setXRot(managedPitch);
        try {
            return player.raycastHitResult(1.0f, mc.getCameraEntity());
        } finally {
            player.setYRot(savedYaw);
            player.yHeadRot = savedYaw;
            player.setXRot(savedPitch);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPacketReceive(PacketEvent event) {
        if (!event.isReceive() || event.isCancelled() || !hasAdaptiveController()) {
            return;
        }
        if (!(event.getPacket() instanceof ClientboundPlayerPositionPacket)) {
            return;
        }

        ((AdaptiveRotationController) activeController).setComplete(true);
    }
}
