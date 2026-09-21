package kat.respect.b2.module.modules.combat.safeanchor;

import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.modules.combat.SafeAnchor;
import kat.respect.b2.util.AdaptiveRotationEngine;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class MacroSequenceHandler {

    private static final Minecraft mc = Minecraft.getInstance();

    public enum Step {
        IDLE, FIND_TARGET, PLACE_ANCHOR, CHARGE_ANCHOR, PLACE_SHIELD, SWAP_TOTEM, EXPLODE, DONE
    }

    private final SafeAnchor parent;
    private Step currentStep = Step.IDLE;
    private int delayCounter = 0;
    private boolean isActive = false;

    private BlockPos targetAnchorPos = null;
    private BlockPos protectionBlockPos = null;

    private final AdaptiveRotationEngine rotationEngine = new AdaptiveRotationEngine();

    public MacroSequenceHandler(SafeAnchor parent) {
        this.parent = parent;
    }

    public boolean isMacroActive() {
        return isActive;
    }

    public void setActive(boolean active) {
        this.isActive = active;
    }

    public BlockPos getTargetAnchorPos() {
        return targetAnchorPos;
    }

    public void setTargetAnchorPos(BlockPos pos) {
        this.targetAnchorPos = pos;
    }

    public AdaptiveRotationEngine getRotationEngine() {
        return rotationEngine;
    }

    public void fullReset() {
        isActive = false;
        currentStep = Step.IDLE;
        delayCounter = 0;
        targetAnchorPos = null;
        protectionBlockPos = null;
        rotationEngine.reset();
        RotationHandler.clearSilent();
    }

    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.screen != null || mc.player == null || mc.level == null) return;

        if (parent.getFinishCooldown() > 0) {
            parent.setFinishCooldown(parent.getFinishCooldown() - 1);
            return;
        }

        if (!isActive && parent.getTriggerKey().isPressed()) {
            isActive = true;
            currentStep = Step.FIND_TARGET;
            delayCounter = 0;
            rotationEngine.reset();
        }

        if (!isActive) return;

        if (targetAnchorPos != null) {
            if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(targetAnchorPos)) > parent.getRange().getValue()) {
                fullReset();
                return;
            }
        }

        updateAimTarget();

        int iterations = (parent.getMode().getValue() == SafeAnchor.Mode.SILENT)
                ? 60
                : Math.max(10, Math.round(parent.getRotationSpeed().getValue().floatValue() * 6.0f));
        rotationEngine.update(iterations);

        applyRotation();

        boolean isBlatant = parent.getBlatant().getValue() && parent.getMode().getValue() == SafeAnchor.Mode.SILENT;
        int maxStepsPerTick = isBlatant ? 10 : parent.getActionsPerTick().getValue().intValue();
        int stepsExecuted = 0;

        while (isActive && stepsExecuted < maxStepsPerTick) {
            int requiredDelay = isBlatant ? 0 : getDelayForStep(currentStep);
            if (delayCounter < requiredDelay) {
                delayCounter++;
                break;
            }

            Step prevStep = currentStep;
            switch (currentStep) {
                case FIND_TARGET -> executeFindTarget();
                case PLACE_ANCHOR -> executePlaceAnchor();
                case CHARGE_ANCHOR -> executeChargeAnchor();
                case PLACE_SHIELD -> executePlaceShield();
                case SWAP_TOTEM -> executeSwapTotem();
                case EXPLODE -> executeExplode();
                case DONE -> fullReset();
                default -> {}
            }
            stepsExecuted++;

            if (currentStep == prevStep || currentStep == Step.IDLE) {
                break;
            }
        }
    }

    private void updateAimTarget() {
        if (mc.player == null || mc.level == null) return;

        Vec3 aimTarget = null;

        switch (currentStep) {
            case FIND_TARGET -> {
                BlockHitResult hitResult = SafeAnchorProtection.getPlayerLookHitResult(parent.getRange().getValue());
                if (hitResult != null) {
                    BlockPos hitPos = hitResult.getBlockPos();
                    if (mc.level.getBlockState(hitPos).is(Blocks.RESPAWN_ANCHOR)) {
                        BlockHitResult bestHit = SafeAnchorProtection.getBestBlockHitResult(hitPos);
                        if (bestHit != null) aimTarget = bestHit.getLocation();
                    } else {
                        BlockPos anchorPos = SafeAnchorProtection.isReplaceable(hitPos) ? hitPos : hitPos.relative(hitResult.getDirection());
                        BlockHitResult placementHit = SafeAnchorProtection.findPlacementSide(anchorPos, null);
                        if (placementHit != null) aimTarget = placementHit.getLocation();
                    }
                }
            }
            case PLACE_ANCHOR -> {
                if (targetAnchorPos != null) {
                    if (mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
                        BlockHitResult bestHit = SafeAnchorProtection.getBestBlockHitResult(targetAnchorPos);
                        if (bestHit != null) aimTarget = bestHit.getLocation();
                    } else {
                        BlockHitResult hit = SafeAnchorProtection.findPlacementSide(targetAnchorPos, null);
                        if (hit != null) aimTarget = hit.getLocation();
                    }
                }
            }
            case CHARGE_ANCHOR, SWAP_TOTEM, EXPLODE -> {
                if (targetAnchorPos != null) {
                    BlockHitResult bestHit = SafeAnchorProtection.getBestBlockHitResult(targetAnchorPos);
                    if (bestHit != null) aimTarget = bestHit.getLocation();
                }
            }
            case PLACE_SHIELD -> {
                protectionBlockPos = SafeAnchorProtection.computeProtectionPos(targetAnchorPos, parent.getRange().getValue());
                if (protectionBlockPos != null && parent.getProtectSelf().getValue() && SafeAnchorProtection.isReplaceable(protectionBlockPos)) {
                    BlockHitResult hit = SafeAnchorProtection.findPlacementSide(protectionBlockPos, targetAnchorPos);
                    if (hit != null) aimTarget = hit.getLocation();
                } else if (targetAnchorPos != null) {
                    BlockHitResult bestHit = SafeAnchorProtection.getBestBlockHitResult(targetAnchorPos);
                    if (bestHit != null) aimTarget = bestHit.getLocation();
                }
            }
            default -> {}
        }

        if (aimTarget != null) {
            setEngineTarget(aimTarget);
        }
    }

    private void setEngineTarget(Vec3 worldPos) {
        if (mc.player == null) return;

        if (parent.getMode().getValue() == SafeAnchor.Mode.SILENT) {
            rotationEngine
                    .setSpeed(9.5f)
                    .setTolerance(0.5f)
                    .setClampStepToRemaining(true)
                    .setScaleAxesProportionally(true)
                    .setAccelerationMode(AdaptiveRotationEngine.AccelerationMode.CUBIC)
                    .setJitterEnabled(false);
        } else {
            float engineSpeed = Mth.clamp((float) (parent.getRotationSpeed().getValue() / 36.0 * 9.5), 0.1f, 9.5f);
            rotationEngine
                    .setSpeed(engineSpeed)
                    .setTolerance(1.0f)
                    .setClampStepToRemaining(true)
                    .setScaleAxesProportionally(true)
                    .setAccelerationMode(AdaptiveRotationEngine.AccelerationMode.CUBIC)
                    .setJitterEnabled(false);
        }

        rotationEngine.setWorldTarget(worldPos.x, worldPos.y, worldPos.z);
    }

    public void applyRotation() {
        if (mc.player == null) return;
        if (parent.getMode().getValue() == SafeAnchor.Mode.MANUAL) return;

        float yaw = rotationEngine.getCurrentYaw();
        float pitch = rotationEngine.getCurrentPitch();

        if (parent.getMode().getValue() == SafeAnchor.Mode.SILENT) {
            RotationHandler.setSilent(yaw, pitch, 10.0f, RotationHandler.PRIORITY_HIGHEST);
        } else {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        }
    }

    private boolean checkAimReady() {
        if (parent.getMode().getValue() == SafeAnchor.Mode.SILENT) return true;
        return rotationEngine.isComplete();
    }

    private void executeFindTarget() {
        BlockHitResult hitResult = SafeAnchorProtection.getPlayerLookHitResult(parent.getRange().getValue());
        if (hitResult == null) {
            fullReset();
            return;
        }

        BlockPos hitPos = hitResult.getBlockPos();
        BlockState hitState = mc.level.getBlockState(hitPos);

        if (hitState.is(Blocks.RESPAWN_ANCHOR)) {
            targetAnchorPos = hitPos;
            if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(targetAnchorPos)) > parent.getRange().getValue()) {
                fullReset();
                return;
            }
            protectionBlockPos = SafeAnchorProtection.computeProtectionPos(targetAnchorPos, parent.getRange().getValue());
            advanceTo(SafeAnchorProtection.isAnchorCharged(targetAnchorPos) ? Step.PLACE_SHIELD : Step.CHARGE_ANCHOR);
            return;
        }

        targetAnchorPos = SafeAnchorProtection.isReplaceable(hitPos) ? hitPos : hitPos.relative(hitResult.getDirection());

        if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(targetAnchorPos)) > parent.getRange().getValue()) {
            fullReset();
            return;
        }

        if (mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
            protectionBlockPos = SafeAnchorProtection.computeProtectionPos(targetAnchorPos, parent.getRange().getValue());
            advanceTo(SafeAnchorProtection.isAnchorCharged(targetAnchorPos) ? Step.PLACE_SHIELD : Step.CHARGE_ANCHOR);
            return;
        }

        protectionBlockPos = SafeAnchorProtection.computeProtectionPos(targetAnchorPos, parent.getRange().getValue());
        advanceTo(Step.PLACE_ANCHOR);
    }

    private void executePlaceAnchor() {
        if (targetAnchorPos == null) { fullReset(); return; }

        if (mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
            advanceTo(Step.CHARGE_ANCHOR);
            return;
        }

        if (!SafeAnchorProtection.isReplaceable(targetAnchorPos) || !SafeAnchorProtection.hasItem(Items.RESPAWN_ANCHOR)) {
            fullReset();
            return;
        }

        BlockHitResult hit = SafeAnchorProtection.findPlacementSide(targetAnchorPos, null);
        if (hit == null) { fullReset(); return; }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > parent.getRange().getValue()) {
            fullReset();
            return;
        }

        if (!checkAimReady()) return;

        InteractionHand hand = SafeAnchorProtection.getHandWithItem(Items.RESPAWN_ANCHOR);
        if (hand == InteractionHand.MAIN_HAND && !SafeAnchorProtection.swapTo(Items.RESPAWN_ANCHOR)) {
            fullReset();
            return;
        }

        SafeAnchorProtection.performBlockInteraction(hit, hand, parent.getMode().getValue());
        advanceTo(Step.CHARGE_ANCHOR);
    }

    private void executeChargeAnchor() {
        if (targetAnchorPos == null) { fullReset(); return; }

        if (SafeAnchorProtection.isAnchorCharged(targetAnchorPos)) {
            advanceTo(Step.PLACE_SHIELD);
            return;
        }

        if (!SafeAnchorProtection.hasItem(Items.GLOWSTONE)) { fullReset(); return; }

        BlockHitResult hit = SafeAnchorProtection.getBestBlockHitResult(targetAnchorPos);
        if (hit == null) { fullReset(); return; }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > parent.getRange().getValue()) {
            fullReset();
            return;
        }

        if (!checkAimReady()) return;

        InteractionHand hand = SafeAnchorProtection.getHandWithItem(Items.GLOWSTONE);
        if (hand == InteractionHand.MAIN_HAND && !SafeAnchorProtection.swapTo(Items.GLOWSTONE)) {
            fullReset();
            return;
        }

        SafeAnchorProtection.performBlockInteraction(hit, hand, parent.getMode().getValue());
        advanceTo(Step.PLACE_SHIELD);
    }

    private void executePlaceShield() {
        protectionBlockPos = SafeAnchorProtection.computeProtectionPos(targetAnchorPos, parent.getRange().getValue());

        if (!parent.getProtectSelf().getValue() || protectionBlockPos == null || !SafeAnchorProtection.isReplaceable(protectionBlockPos)) {
            advanceTo(Step.SWAP_TOTEM);
            return;
        }

        BlockHitResult hit = SafeAnchorProtection.findPlacementSide(protectionBlockPos, targetAnchorPos);
        if (hit == null) {
            advanceTo(Step.SWAP_TOTEM);
            return;
        }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > parent.getRange().getValue()) {
            advanceTo(Step.SWAP_TOTEM);
            return;
        }

        if (!checkAimReady()) return;

        if (!SafeAnchorProtection.hasItem(Items.GLOWSTONE)) {
            advanceTo(Step.SWAP_TOTEM);
            return;
        }

        InteractionHand hand = SafeAnchorProtection.getHandWithItem(Items.GLOWSTONE);
        if (hand == InteractionHand.MAIN_HAND && !SafeAnchorProtection.swapTo(Items.GLOWSTONE)) {
            advanceTo(Step.SWAP_TOTEM);
            return;
        }

        SafeAnchorProtection.performBlockInteraction(hit, hand, parent.getMode().getValue());
        advanceTo(Step.SWAP_TOTEM);
    }

    private void executeSwapTotem() {
        if (mc.player != null) {
            int safeSlot = SafeAnchorProtection.findSafeSlotForExplode(parent.getTotemSlot().getValue().intValue() - 1);
            PacketUtils.setSelectedSlot(safeSlot);
        }
        applyRotation();
        advanceTo(Step.EXPLODE);
    }

    private void executeExplode() {
        if (targetAnchorPos == null) { fullReset(); return; }

        if (parent.getCheckLoot().getValue() && SafeAnchorProtection.hasLootNearby(targetAnchorPos)) {
            fullReset();
            return;
        }

        if (mc.level != null) {
            BlockState state = mc.level.getBlockState(targetAnchorPos);
            if (state.isAir() || SafeAnchorProtection.isReplaceable(targetAnchorPos)) {
                fullReset();
                return;
            }
        }

        if (mc.player != null) {
            ItemStack mainHand = mc.player.getMainHandItem();
            if (mainHand.is(Items.GLOWSTONE) || mainHand.is(Items.RESPAWN_ANCHOR)) {
                int safeSlot = SafeAnchorProtection.findSafeSlotForExplode(parent.getTotemSlot().getValue().intValue() - 1);
                PacketUtils.setSelectedSlot(safeSlot);
                return;
            }
        }

        BlockHitResult hit = SafeAnchorProtection.getBestBlockHitResult(targetAnchorPos);
        if (hit == null) { fullReset(); return; }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > parent.getRange().getValue()) {
            fullReset();
            return;
        }

        if (!checkAimReady()) return;

        SafeAnchorProtection.performBlockInteraction(hit, InteractionHand.MAIN_HAND, parent.getMode().getValue());

        if (mc.level != null) {
            mc.level.setBlock(targetAnchorPos, mc.level.getFluidState(targetAnchorPos).createLegacyBlock(), 0);
        }

        parent.setFinishCooldown(parent.getExplodeDelay().getValue().intValue() + 2);
        advanceTo(Step.DONE);
    }

    private int getDelayForStep(Step step) {
        return switch (step) {
            case PLACE_ANCHOR -> parent.getPlaceDelay().getValue().intValue();
            case CHARGE_ANCHOR -> parent.getGlowstoneDelay().getValue().intValue();
            case PLACE_SHIELD -> parent.getShieldDelay().getValue().intValue();
            case SWAP_TOTEM -> parent.getTotemDelay().getValue().intValue();
            case EXPLODE -> parent.getExplodeDelay().getValue().intValue();
            default -> 0;
        };
    }

    private void advanceTo(Step next) {
        currentStep = next;
        delayCounter = 0;
    }
}
