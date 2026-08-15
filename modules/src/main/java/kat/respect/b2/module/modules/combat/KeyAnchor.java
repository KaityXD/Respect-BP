package kat.respect.b2.module.modules.combat;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.AnchorAimSearch;
import kat.respect.b2.util.BlockUtils;
import kat.respect.b2.util.EntityUtil;
import kat.respect.b2.util.ExplosionUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationConvergenceTracker;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Picks an anchor placement near the closest target, places it, and runs the
 * charge/explode sequence. Optional safety-block step drops a glowstone between
 * us and the anchor before charging so we eat less of our own explosion.
 *
 * <p>Ported from echo's AutoAnchor, consolidating the old Anchor + SafeAnchor
 * modules into one. The interesting bits live in helper classes:
 * <ul>
 *   <li>{@link AnchorAimSearch} -- finds an aim point on the anchor that
 *       raycasts cleanly (works even when an adjacent block occludes the
 *       eye-side face).</li>
 *   <li>{@link RotationConvergenceTracker} -- per-tick rotation delta so we
 *       only fire interactions on a tick where Grim's {@code deltaX > 2}
 *       gate is closed.</li>
 * </ul>
 */
public final class KeyAnchor extends Module {

    private static final String MODE_HOLD = "Hold";
    private static final String MODE_CLICK = "Click";
    private static final int VANILLA_PLACE_COOLDOWN_TICKS = 4;
    private static final int MAX_ANCHOR_CHARGES = 4;
    private static final float ROTATION_SETTLE_THRESHOLD = 1.7f;

    private enum AnchorStep { PLACE_SAFETY, CHARGE, EXPLODE }

    public KeyAnchor() {
        super("KeyAnchor", "Places anchors at the optimal position near your target", Category.COMBAT);
        repeat.setVisibility(() -> mode.isMode(MODE_HOLD));
        silentAim.setVisibility(() -> autoAim.getValue());
        aimSpeed.setVisibility(() -> autoAim.getValue());
        safetyTimeout.setVisibility(() -> safeAnchor.getValue());
        minDamage.setVisibility(() -> safeAnchor.getValue());
        addSettings(mode, activateKey, repeat, autoAim, silentAim, aimSpeed,
                canPlaceLegit, safeAnchor, safetyTimeout, minDamage,
                charges, chargeDelay, explodeSlot, explodeDelay);
    }

    // -- Settings --

    private final ModeSetting mode = new ModeSetting("Mode", MODE_CLICK, MODE_CLICK, MODE_HOLD);
    private final KeySetting activateKey = new KeySetting("Activate Key", "If this matches your Use Key, start the sequence while holding a respawn anchor so vanilla use packets are not duplicated", -1);
    private final BooleanSetting repeat = new BooleanSetting("Repeat", "Keep running the sequence while held", true);
    private final BooleanSetting autoAim = new BooleanSetting("Auto Aim", "Aim at the anchor yourself", true);
    private final BooleanSetting silentAim = new BooleanSetting("Silent Aim", "Aim without moving the camera", false);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotation speed", 120, 0, 600, 1);
    private final BooleanSetting canPlaceLegit = new BooleanSetting("Can Place Legit", "Positions where you can only place legit", true);
    private final BooleanSetting safeAnchor = new BooleanSetting("Safe Anchor", "Place a safety block at your feet between you and the anchor before charging", false);
    private final NumberSetting safetyTimeout = new NumberSetting("Safety Timeout", "Give up on placing the safety block after this long (ms) and proceed to charging anyway", 200, 0, 2000, 1);
    private final NumberSetting minDamage = new NumberSetting("Min Damage", "Skip the safety block if the anchor wouldn't deal at least this much damage to you", 6.0, 0.0, 20.0, 0.5);
    private final RangeSetting charges = new RangeSetting("Charges", 1, 4, 1, 1, 1);
    private final RangeSetting chargeDelay = new RangeSetting("Charge Delay", 0, 20, 1, 1, 1);
    private final NumberSetting explodeSlot = new NumberSetting("Explode Slot", "Hotbar slot to explode with (1-9)", 1, 1, 9, 1);
    private final RangeSetting explodeDelay = new RangeSetting("Explode Delay", 0, 20, 1, 1, 1);

    // -- State --

    private boolean clickQueued;
    private boolean keyWasDown;
    private boolean wasAiming;
    private boolean restoringSwap;
    private boolean holdCycleCompleted;
    private int placeCooldown;
    private AnchorStep anchorStep;
    private BlockPos activeAnchorPos;
    private BlockPos pendingUseKeyAnchorPos;
    private int remainingCharges;
    private int nextAnchorActionTick;

    /** Slot we were holding when the sequence started; restored at the end. */
    private int originalSlot;
    private boolean swappedAway;
    private boolean pendingSwapBack;
    private int swapBackSlot;

    /** Aim point picked once per sequence; revalidated each call so a freshly
     *  placed safety block can force a re-pick onto an unobstructed face. */
    private Vec3 cachedAnchorAim;

    /** Wall-clock at PLACE_SAFETY entry; used by {@link #safetyTimeout}. */
    private long safetyStepStartMillis;

    private final RotationConvergenceTracker rotation = new RotationConvergenceTracker();

    // -- Lifecycle --

    @Override
    protected void onEnable() {
        clickQueued = false;
        keyWasDown = false;
        wasAiming = false;
        restoringSwap = false;
        holdCycleCompleted = false;
        placeCooldown = 0;
        rotation.reset();
        resetAnchorSequence();
    }

    @Override
    protected void onDisable() {
        clickQueued = false;
        keyWasDown = false;
        wasAiming = false;
        restoringSwap = false;
        holdCycleCompleted = false;
        placeCooldown = 0;
        resetAnchorSequence();
        if (swappedAway && !pendingSwapBack && originalSlot >= 0 && originalSlot <= 8) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        swappedAway = false;
        pendingSwapBack = false;
        RotationHandler.clearSilent();
    }

    // -- Event handlers --

    /** Same-use-key flow: swallow the vanilla use packet and queue the click ourselves. */
    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (!shouldHandleSameUseKey()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mode.isMode(MODE_HOLD) && !activateKey.isPressed() && !isAnchorSequenceActive()) return;

        boolean startFromAnchor = !isAnchorSequenceActive() && isHoldingRespawnAnchor();
        if (startFromAnchor) {
            pendingUseKeyAnchorPos = anchorPosOf(mc.hitResult);
        }

        if (!startFromAnchor && !isAnchorSequenceActive() && !swappedAway && !restoringSwap) {
            return;
        }

        if (!mode.isMode(MODE_HOLD) && startFromAnchor) {
            clickQueued = true;
            if (!isAnchorSequenceActive()) {
                restoringSwap = false;
                placeCooldown = 0;
            }
        }

        event.cancel();
    }

    /** Rotation delta sampling -- must run at tick HEAD, before the player ticks. */
    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        rotation.update();
    }

    /** Whole state machine, driven from the motion cycle like SafeAnchor. */
    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;

        if (placeCooldown > 0) placeCooldown--;
        if (pendingSwapBack && !isAnchorSequenceActive() && mc.player != null) {
            if (swapBackSlot >= 0 && swapBackSlot <= 8) PacketUtils.setSelectedSlot(swapBackSlot);
            pendingSwapBack = false;
            restoringSwap = false;
            swappedAway = false;
        }

        if (mc.player == null || mc.level == null || mc.screen != null) {
            clickQueued = false;
            resetAnchorSequence();
            handleInactive();
            keyWasDown = false;
            return;
        }

        boolean sameUseKey = shouldHandleSameUseKey();
        boolean keyDown = activateKey.isPressed();
        boolean holdMode = mode.isMode(MODE_HOLD);
        if (holdMode && !keyDown) holdCycleCompleted = false;

        if (!holdMode && keyDown && !keyWasDown && (!sameUseKey || isHoldingRespawnAnchor())) {
            clickQueued = true;
            if (!isAnchorSequenceActive()) {
                restoringSwap = false;
                placeCooldown = 0;
            }
        }

        boolean active = holdMode ? keyDown : clickQueued || isAnchorSequenceActive();
        if (!active) {
            resetAnchorSequence();
            handleInactive();
            keyWasDown = keyDown;
            return;
        }

        if (holdMode && !repeat.getValue() && holdCycleCompleted && !isAnchorSequenceActive()) {
            handleInactive();
            keyWasDown = keyDown;
            return;
        }

        if (sameUseKey && !isAnchorSequenceActive() && !isHoldingRespawnAnchor()) {
            if (!holdMode) clickQueued = false;
            if (!swappedAway) handleInactive();
            keyWasDown = keyDown;
            return;
        }

        applyAim();

        if (isAnchorSequenceActive()) {
            continueAnchorSequence();
            keyWasDown = keyDown;
            return;
        }

        BlockPos existingAnchor = consumePendingUseKeyAnchorPos();
        if (existingAnchor == null) {
            BlockHitResult hit = currentBlockHit();
            if (hit != null && isRespawnAnchor(hit.getBlockPos())) existingAnchor = hit.getBlockPos();
        }

        if (existingAnchor != null) {
            if (!isAnchorWithinInteractionRange(existingAnchor)) {
                if (!holdMode) clickQueued = false;
                handleInactive();
                keyWasDown = keyDown;
                return;
            }
            beginAnchorSequence(existingAnchor, rollChargeCount());
            keyWasDown = keyDown;
            return;
        }

        keyWasDown = keyDown;
        runFreshAnchorPlacement(holdMode, sameUseKey, keyDown);
    }

    /** Handles the "no active sequence yet, no anchor under cursor" branch -- find a spot, swap, place. */
    private void runFreshAnchorPlacement(boolean holdMode, boolean useHeldAnchorSlot, boolean keyDown) {
        // Same-use-key flow: the user drives placement by looking at a block.
        // Auto-aim is reserved for charging/exploding, so we force the manual
        // path here even when Auto Aim is enabled.
        boolean useAutoAim = autoAim.getValue() && !useHeldAnchorSlot;
        BlockUtils.PlacementHit autoAimHit = null;
        BlockHitResult manualHit = null;
        boolean useAutoAimPlacement = false;

        float partialTick = partialTick();

        if (useAutoAim) {
            autoAimHit = findBestPlacementHit(partialTick);
            if (autoAimHit != null) {
                useAutoAimPlacement = true;
            } else {
                manualHit = currentBlockHit();
            }
            if (manualHit == null && !useAutoAimPlacement) {
                if (!holdMode) clickQueued = false;
                handleInactive();
                return;
            }
        } else {
            manualHit = currentBlockHit();
            if (manualHit == null) {
                if (!holdMode) clickQueued = false;
                handleInactive();
                return;
            }
        }

        int anchorSlot = useHeldAnchorSlot
                ? PacketUtils.getSelectedSlot()
                : findHotbarSlot(stack -> stack.is(Items.RESPAWN_ANCHOR));
        if (anchorSlot == -1) {
            clickQueued = false;
            handleInactive();
            return;
        }

        restoringSwap = false;
        swapToSlot(anchorSlot);
        if (placeCooldown > 0) return;
        if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) return;

        BlockHitResult hitResult;
        BlockPos placedAnchorPos;
        if (useAutoAimPlacement) {
            if (autoAimHit == null || !isReadyToPlace(autoAimHit, partialTick)) return;
            hitResult = autoAimHit.hitResult();
            placedAnchorPos = autoAimHit.placementPos();
        } else {
            hitResult = manualHit;
            placedAnchorPos = placedAnchorPosOf(hitResult);
            if (!isManualAnchorPlacementValid(placedAnchorPos)) {
                if (!holdMode) clickQueued = false;
                handleInactive();
                return;
            }
        }

        InteractionResult result = BlockUtils.interactWithBlock(hitResult, true);
        placeCooldown = VANILLA_PLACE_COOLDOWN_TICKS;
        if (result.consumesAction()) rotation.markInteraction();

        if (result.consumesAction() && placedAnchorPos != null) {
            beginAnchorSequence(placedAnchorPos, rollChargeCount());
        } else if (!holdMode) {
            finishAnchorSequence();
        }

        if (holdMode && !result.consumesAction()) {
            placeCooldown = Math.max(placeCooldown, 1);
        }
    }

    // -- Sequence state machine --

    private void beginAnchorSequence(BlockPos anchorPos, int chargeCount) {
        activeAnchorPos = anchorPos;
        remainingCharges = Math.max(0, chargeCount - getAnchorCharge(anchorPos));
        anchorStep = safeAnchor.getValue() ? AnchorStep.PLACE_SAFETY : AnchorStep.CHARGE;
        nextAnchorActionTick = mc.player.tickCount + (anchorStep == AnchorStep.CHARGE ? rollTickDelay(chargeDelay) : 0);
        restoringSwap = false;
        originalSlot = PacketUtils.getSelectedSlot();
        cachedAnchorAim = AnchorAimSearch.findClearAimPoint(anchorPos, partialTick());
        safetyStepStartMillis = System.currentTimeMillis();
    }

    private void continueAnchorSequence() {
        if (!isRespawnAnchor(activeAnchorPos) || !isAnchorWithinInteractionRange(activeAnchorPos)) {
            finishAnchorSequence();
            return;
        }
        if (mc.player.tickCount < nextAnchorActionTick) return;

        switch (anchorStep) {
            case PLACE_SAFETY -> placeSafetyBlock();
            case CHARGE -> chargeActiveAnchor();
            case EXPLODE -> explodeActiveAnchor();
        }
    }

    private void finishAnchorSequence() {
        resetAnchorSequence();
        if (mode.isMode(MODE_HOLD) && activateKey.isPressed()) {
            if (!repeat.getValue()) {
                holdCycleCompleted = true;
                scheduleSwapBack();
                disengage();
            } else if (shouldHandleSameUseKey()) {
                scheduleSwapBack();
            }
            return;
        }
        holdCycleCompleted = false;
        clickQueued = false;
        scheduleSwapBack();
    }

    private void resetAnchorSequence() {
        anchorStep = null;
        activeAnchorPos = null;
        pendingUseKeyAnchorPos = null;
        remainingCharges = 0;
        nextAnchorActionTick = 0;
        cachedAnchorAim = null;
    }

    private boolean isAnchorSequenceActive() {
        return anchorStep != null && activeAnchorPos != null;
    }

    /** True while an anchor sequence is mid-flight (used by AutoMace to back off). */
    public boolean isMacroActive() {
        return isAnchorSequenceActive();
    }

    private void advanceToChargeStep() {
        anchorStep = AnchorStep.CHARGE;
        nextAnchorActionTick = mc.player.tickCount + rollTickDelay(chargeDelay);
    }

    private void beginExplodeStepOrFinish() {
        if (getAnchorCharge(activeAnchorPos) <= 0) {
            finishAnchorSequence();
            return;
        }
        anchorStep = AnchorStep.EXPLODE;
        nextAnchorActionTick = mc.player.tickCount + rollTickDelay(explodeDelay);
    }

    // -- Step: PLACE_SAFETY --

    private void placeSafetyBlock() {
        // Build the safety candidate list ONCE per tick instead of three times.
        List<BlockPos> ranked = rankedSafetyCandidates();

        if (!shouldPlaceSafety(ranked)) {
            advanceToChargeStep();
            return;
        }

        int timeoutMs = safetyTimeout.getValueInt();
        if (timeoutMs > 0 && System.currentTimeMillis() - safetyStepStartMillis >= timeoutMs) {
            advanceToChargeStep();
            return;
        }

        boolean useAutoAim = autoAim.getValue();
        BlockHitResult hitResult;
        float partialTick = partialTick();

        if (useAutoAim) {
            BlockUtils.PlacementHit placementHit = pickSafetyPlacement(ranked);
            if (placementHit == null) return;
            if (!isReadyToPlace(placementHit, partialTick)) return;
            hitResult = placementHit.hitResult();
        } else {
            BlockHitResult playerHit = currentBlockHit();
            if (playerHit == null) return;
            BlockPos lookedAt = playerHit.getBlockPos();
            if (lookedAt.equals(activeAnchorPos)) return;

            BlockPos placement = lookedAt.relative(playerHit.getDirection());
            if (placement.equals(activeAnchorPos)) return;
            if (!BlockUtils.isValidPlacement(placement)) return;
            if (BlockUtils.collidesWithPlayer(placement)) return;
            if (BlockUtils.collidesWithBlockingEntity(placement)) return;
            hitResult = playerHit;
        }

        int safetySlot = findSafetyBlockSlot();
        if (safetySlot == -1) {
            advanceToChargeStep();
            return;
        }

        swapToSlot(safetySlot);
        if (placeCooldown > 0) return;
        if (!(mc.player.getMainHandItem().getItem() instanceof BlockItem)) return;

        InteractionResult result = BlockUtils.interactWithBlock(hitResult, true);
        placeCooldown = VANILLA_PLACE_COOLDOWN_TICKS;
        if (result.consumesAction()) {
            rotation.markInteraction();
            advanceToChargeStep();
        }
    }

    private boolean shouldPlaceSafety(List<BlockPos> ranked) {
        if (!safeAnchor.getValue()) return false;
        if (mc.player == null || mc.level == null || activeAnchorPos == null) return false;

        // Below the damage threshold the explosion isn't worth a glowstone.
        float threshold = minDamage.getValueFloat();
        if (threshold > 0.0f && ExplosionUtils.getAnchorDamageTo(mc.player, activeAnchorPos) < threshold) {
            return false;
        }

        // If the closest-to-anchor neighbor is already a solid block, we're already covered.
        BlockPos ideal = ranked.isEmpty() ? null : ranked.get(0);
        return ideal == null || !hasExistingSafetyBlock(ideal);
    }

    /**
     * 8 horizontal neighbors of the player's feet, restricted to the half-plane
     * toward the anchor (so the safety can never end up "to the right" or
     * behind us), sorted by distance to the anchor center -- the spot that
     * sits most directly between us and the anchor comes first.
     */
    private List<BlockPos> rankedSafetyCandidates() {
        List<BlockPos> ordered = new ArrayList<>(8);
        if (mc.player == null || activeAnchorPos == null) return ordered;

        float partialTick = partialTick();
        BlockPos feet = BlockPos.containing(mc.player.getPosition(partialTick));
        Vec3 feetCenter = Vec3.atCenterOf(feet);
        Vec3 anchorCenter = Vec3.atCenterOf(activeAnchorPos);
        Vec3 toAnchor = anchorCenter.subtract(feetCenter);

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos pos = feet.offset(dx, 0, dz);
                Vec3 toCand = Vec3.atCenterOf(pos).subtract(feetCenter);
                if (toCand.x * toAnchor.x + toCand.z * toAnchor.z <= 0) continue; // behind / perpendicular
                ordered.add(pos);
            }
        }
        ordered.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(anchorCenter)));
        return ordered;
    }

    private BlockUtils.PlacementHit pickSafetyPlacement(List<BlockPos> ranked) {
        for (BlockPos pos : ranked) {
            BlockUtils.PlacementHit hit = trySafetyPlacementAt(pos);
            if (hit != null) return hit;
        }
        return null;
    }

    private BlockUtils.PlacementHit trySafetyPlacementAt(BlockPos pos) {
        if (pos == null || mc.level == null || mc.player == null) return null;
        if (pos.equals(activeAnchorPos)) return null;
        if (!BlockUtils.isValidPlacement(pos)) return null;
        if (!BlockUtils.hasSupportingFace(pos)) return null;
        if (BlockUtils.collidesWithPlayer(pos)) return null;
        if (BlockUtils.collidesWithBlockingEntity(pos)) return null;

        BlockUtils.PlacementHit hit = BlockUtils.findPlacementHit(pos, canPlaceLegit.getValue());
        if (hit == null) return null;

        Vec3 eye = mc.player.getEyePosition(partialTick());
        double range = mc.player.blockInteractionRange();
        if (eye.distanceToSqr(hit.hitResult().getLocation()) > range * range) return null;
        return hit;
    }

    private boolean hasExistingSafetyBlock(BlockPos pos) {
        if (mc.level == null || pos == null) return false;
        BlockState state = mc.level.getBlockState(pos);
        return !state.isAir() && !state.canBeReplaced();
    }

    private int findSafetyBlockSlot() {
        int slot = findHotbarSlot(stack -> stack.is(Items.GLOWSTONE));
        if (slot != -1) return slot;
        return findHotbarSlot(stack ->
                stack.getItem() instanceof BlockItem && !stack.is(Items.RESPAWN_ANCHOR));
    }

    // -- Step: CHARGE --

    private void chargeActiveAnchor() {
        int currentCharge = getAnchorCharge(activeAnchorPos);
        if (remainingCharges <= 0 || currentCharge >= MAX_ANCHOR_CHARGES) {
            beginExplodeStepOrFinish();
            return;
        }

        int glowstoneSlot = findHotbarSlot(stack -> stack.is(Items.GLOWSTONE));
        if (glowstoneSlot == -1) {
            remainingCharges = 0;
            beginExplodeStepOrFinish();
            return;
        }

        swapToSlot(glowstoneSlot);
        if (!mc.player.getMainHandItem().is(Items.GLOWSTONE)) return;

        BlockHitResult hitResult = getReadyAnchorHit(activeAnchorPos);
        if (hitResult == null) return;

        InteractionResult result = BlockUtils.interactWithBlock(hitResult, true);
        if (!result.consumesAction()) return;

        rotation.markInteraction();
        remainingCharges--;
        if (remainingCharges <= 0) {
            anchorStep = AnchorStep.EXPLODE;
            nextAnchorActionTick = mc.player.tickCount + rollTickDelay(explodeDelay);
            return;
        }
        nextAnchorActionTick = mc.player.tickCount + rollTickDelay(chargeDelay);
    }

    // -- Step: EXPLODE --

    private void explodeActiveAnchor() {
        int currentCharge = getAnchorCharge(activeAnchorPos);
        if (currentCharge <= 0) {
            finishAnchorSequence();
            return;
        }

        int targetSlot = explodeSlot.getValueInt() - 1;
        swapToSlot(targetSlot);

        // Glowstone in the explode slot would just charge again; bail unless the anchor is already maxed.
        ItemStack explodeStack = mc.player.getInventory().getItem(targetSlot);
        if (explodeStack.is(Items.GLOWSTONE) && currentCharge < MAX_ANCHOR_CHARGES) {
            finishAnchorSequence();
            return;
        }

        BlockHitResult hitResult = getReadyAnchorHit(activeAnchorPos);
        if (hitResult == null) return;

        InteractionResult result = BlockUtils.interactWithBlock(hitResult, true);
        if (!result.consumesAction()) return;

        rotation.markInteraction();
        placeCooldown = VANILLA_PLACE_COOLDOWN_TICKS;
        finishAnchorSequence();
    }

    // -- Aim --

    private void applyAim() {
        if (!autoAim.getValue() || mc.player == null || mc.screen != null || !isActionActive()
                || (shouldHandleSameUseKey() && !isAnchorSequenceActive())) {
            disengage();
            return;
        }

        Vec3 aimPoint = findActiveAimPoint();
        if (aimPoint == null) {
            disengage();
            return;
        }

        Vec3 eye = mc.player.getEyePosition();
        double dx = aimPoint.x - eye.x;
        double dy = aimPoint.y - eye.y;
        double dz = aimPoint.z - eye.z;
        double dist = Math.sqrt(dx * dx + dz * dz);

        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f);
        float pitch = Mth.clamp((float) -Math.toDegrees(Math.atan2(dy, dist)), -90.0f, 90.0f);

        if (silentAim.getValue()) {
            RotationHandler.setSilent(yaw, pitch, aimSpeedToHandler(), RotationHandler.PRIORITY_HIGHEST);
        } else {
            mc.player.setYRot(yaw);
            mc.player.yRotO = yaw;
            mc.player.setXRot(pitch);
            mc.player.xRotO = pitch;
        }
        wasAiming = true;
    }

    private void disengage() {
        wasAiming = false;
        RotationHandler.clearSilent();
    }

    private Vec3 findActiveAimPoint() {
        if (isAnchorSequenceActive()) {
            if (anchorStep == AnchorStep.PLACE_SAFETY) {
                List<BlockPos> ranked = rankedSafetyCandidates();
                if (shouldPlaceSafety(ranked)) {
                    BlockUtils.PlacementHit safetyHit = pickSafetyPlacement(ranked);
                    if (safetyHit != null) return safetyHit.hitResult().getLocation();
                }
            }
            return getAnchorAimPoint(activeAnchorPos);
        }

        BlockHitResult anchorHit = currentBlockHit();
        if (anchorHit != null && isRespawnAnchor(anchorHit.getBlockPos())) {
            return anchorHit.getLocation();
        }

        float partialTick = partialTick();
        BlockUtils.PlacementHit placementHit = findBestPlacementHit(partialTick);
        if (placementHit != null) return placementHit.hitResult().getLocation();

        BlockHitResult manualHit = currentBlockHit();
        return manualHit != null ? manualHit.getLocation() : null;
    }

    private Vec3 getAnchorAimPoint(BlockPos anchorPos) {
        if (anchorPos == null) return null;
        if (mc.player == null) return Vec3.atCenterOf(anchorPos);

        float partialTick = partialTick();
        // Reuse the cached aim if it still raycasts cleanly. A block placed
        // since the sequence started (e.g. our safety glowstone) can occlude
        // the original corner -- in that case re-pick.
        if (cachedAnchorAim != null && anchorPos.equals(activeAnchorPos)) {
            Vec3 eye = mc.player.getEyePosition(partialTick);
            if (AnchorAimSearch.canHitAnchor(eye, cachedAnchorAim, anchorPos)) return cachedAnchorAim;
            cachedAnchorAim = AnchorAimSearch.findClearAimPoint(anchorPos, partialTick);
            return cachedAnchorAim != null ? cachedAnchorAim : Vec3.atCenterOf(anchorPos);
        }
        Vec3 fresh = AnchorAimSearch.findClearAimPoint(anchorPos, partialTick);
        return fresh != null ? fresh : Vec3.atCenterOf(anchorPos);
    }

    private boolean isReadyToPlace(BlockUtils.PlacementHit placementHit, float partialTick) {
        float yaw = effectiveYaw();
        float pitch = effectivePitch();

        // Grim's DuplicateRotPlace compares pitch delta against the previous
        // place packet. Falling changes the needed pitch every tick, so allow
        // those non-duplicate deltas instead of waiting until we land.
        if (!rotation.isDuplicateRotPlaceSafe(ROTATION_SETTLE_THRESHOLD)) return false;

        if (!canPlaceLegit.getValue()) {
            return rayIntersectsBlock(yaw, pitch, placementHit.hitResult().getBlockPos(), partialTick);
        }

        BlockHitResult raycast = raycastFromRotation(yaw, pitch, partialTick);
        if (raycast == null || raycast.getType() != HitResult.Type.BLOCK) return false;
        if (!raycast.getBlockPos().equals(placementHit.hitResult().getBlockPos())) return false;
        return raycast.getDirection() == placementHit.hitResult().getDirection();
    }

    private BlockHitResult getReadyAnchorHit(BlockPos anchorPos) {
        if (!isAnchorWithinInteractionRange(anchorPos)) return null;

        // Grim's DuplicateRotPlace compares pitch delta against the previous
        // place packet. Falling changes the needed pitch every tick, so allow
        // those non-duplicate deltas instead of waiting until we land.
        if (!rotation.isDuplicateRotPlaceSafe(ROTATION_SETTLE_THRESHOLD)) return null;

        float yaw = effectiveYaw();
        float pitch = effectivePitch();
        float partialTick = partialTick();

        if (!canPlaceLegit.getValue()) {
            if (!rayIntersectsBlock(yaw, pitch, anchorPos, partialTick)) return null;
            return new BlockHitResult(getAnchorAimPoint(anchorPos), Direction.UP, anchorPos, false);
        }

        BlockHitResult currentHit = currentBlockHit();
        if (currentHit != null && currentHit.getBlockPos().equals(anchorPos)) return currentHit;

        BlockHitResult raycast = raycastFromRotation(yaw, pitch, partialTick);
        if (raycast == null || raycast.getType() != HitResult.Type.BLOCK) return null;
        if (!raycast.getBlockPos().equals(anchorPos)) return null;
        return raycast;
    }

    // -- Best-placement search (anchor placement candidate) --

    private BlockUtils.PlacementHit findBestPlacementHit(float partialTick) {
        Vec3 playerEye = mc.player.getEyePosition(partialTick);
        LivingEntity target = EntityUtil.INSTANCE.getTargetPlayer();
        if (target == null) return null;

        double blockRange = mc.player.blockInteractionRange();
        double blockRangeSq = blockRange * blockRange;

        Vec3 targetPos = target.getPosition(partialTick);
        Vec3 offset = targetPos.subtract(target.position());
        AABB targetBox = target.getBoundingBox().move(offset);
        Vec3 targetFeet = new Vec3(targetPos.x, targetBox.minY, targetPos.z);

        int floorX = Mth.floor(targetFeet.x);
        int floorY = Mth.floor(targetFeet.y);
        int floorZ = Mth.floor(targetFeet.z);

        BlockUtils.PlacementHit bestHit = null;
        double bestScore = Double.MAX_VALUE;

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos pos = new BlockPos(floorX + dx, floorY + dy, floorZ + dz);

                    if (!BlockUtils.isValidPlacement(pos)) continue;
                    if (!BlockUtils.hasSupportingFace(pos)) continue;

                    BlockUtils.PlacementHit hit = BlockUtils.findPlacementHit(pos, canPlaceLegit.getValue());
                    if (hit == null) continue;
                    if (BlockUtils.collidesWithPlayer(pos)) continue;
                    if (BlockUtils.hasBlockingEntity(new AABB(pos))) continue;
                    if (playerEye.distanceToSqr(hit.hitResult().getLocation()) > blockRangeSq) continue;

                    Vec3 blockCenter = Vec3.atCenterOf(pos);
                    float exposure = ExplosionUtils.getSeenPercent(blockCenter, targetBox, target);
                    double feetDistSq = targetFeet.distanceToSqr(blockCenter);
                    // Prefer high-exposure hits; break ties by proximity to feet.
                    double score = (1.0 - exposure) * 100.0 + feetDistSq * 0.01;

                    if (score < bestScore) {
                        bestScore = score;
                        bestHit = hit;
                    }
                }
            }
        }
        return bestHit;
    }

    // -- Misc helpers --

    private float partialTick() {
        return mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    private float effectiveYaw() {
        return RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : mc.player.getYRot();
    }

    private float effectivePitch() {
        return RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : mc.player.getXRot();
    }

    private boolean isActionActive() {
        if (mode.isMode(MODE_HOLD)) {
            if (!activateKey.isPressed()) return false;
            return repeat.getValue() || !holdCycleCompleted || isAnchorSequenceActive();
        }
        return clickQueued || isAnchorSequenceActive();
    }

    private boolean shouldHandleSameUseKey() {
        if (mc == null || mc.options == null || mc.options.keyUse == null) return false;
        int bind = activateKey.getValue();
        if (bind == -1) return false;
        InputConstants.Key key = keyMappingKey(mc.options.keyUse);
        return key != null && key.getValue() == bind;
    }

    /** The key field on KeyMapping is private with no getter in 26.x -- read it reflectively. */
    private static InputConstants.Key keyMappingKey(net.minecraft.client.KeyMapping keyMapping) {
        try {
            java.lang.reflect.Field f = net.minecraft.client.KeyMapping.class.getDeclaredField("key");
            f.setAccessible(true);
            return (InputConstants.Key) f.get(keyMapping);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isHoldingRespawnAnchor() {
        return mc.player != null && mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR);
    }

    private BlockHitResult currentBlockHit() {
        if (!(mc.hitResult instanceof BlockHitResult blockHit)) return null;
        if (blockHit.getType() != HitResult.Type.BLOCK) return null;
        return blockHit;
    }

    private BlockPos consumePendingUseKeyAnchorPos() {
        BlockPos pos = pendingUseKeyAnchorPos;
        pendingUseKeyAnchorPos = null;
        if (pos == null) return null;
        return isRespawnAnchor(pos) ? pos : null;
    }

    private BlockPos anchorPosOf(HitResult hitResult) {
        if (!(hitResult instanceof BlockHitResult blockHit)) return null;
        if (blockHit.getType() != HitResult.Type.BLOCK) return null;
        return isRespawnAnchor(blockHit.getBlockPos()) ? blockHit.getBlockPos() : null;
    }

    private BlockPos placedAnchorPosOf(BlockHitResult hitResult) {
        return hitResult == null ? null : hitResult.getBlockPos().relative(hitResult.getDirection());
    }

    private boolean isManualAnchorPlacementValid(BlockPos pos) {
        if (pos == null) return false;
        if (!BlockUtils.isValidPlacement(pos)) return false;
        if (BlockUtils.collidesWithPlayer(pos)) return false;
        return !BlockUtils.collidesWithBlockingEntity(pos);
    }

    private boolean isRespawnAnchor(BlockPos pos) {
        if (pos == null || mc.level == null) return false;
        return BlockUtils.isBlockAtPosition(pos, Blocks.RESPAWN_ANCHOR);
    }

    private int getAnchorCharge(BlockPos pos) {
        if (!isRespawnAnchor(pos)) return 0;
        return mc.level.getBlockState(pos).getValue(RespawnAnchorBlock.CHARGE);
    }

    private boolean isAnchorWithinInteractionRange(BlockPos anchorPos) {
        return mc.player != null && anchorPos != null && mc.player.isWithinBlockInteractionRange(anchorPos, 1.0);
    }

    private void handleInactive() {
        resetAnchorSequence();
        if (swappedAway && !restoringSwap) scheduleSwapBack();
        disengage();
    }

    private void scheduleSwapBack() {
        if (!swappedAway) return;
        pendingSwapBack = true;
        swapBackSlot = originalSlot;
        restoringSwap = true;
    }

    private void swapToSlot(int slot) {
        if (slot < 0 || slot > 8) return;
        PacketUtils.setSelectedSlot(slot);
        swappedAway = true;
    }

    private float aimSpeedToHandler() {
        float speed = aimSpeed.getValueFloat();
        return speed >= 10.0f ? 10.0f : Math.max(0.1f, speed);
    }

    private int findHotbarSlot(Predicate<ItemStack> predicate) {
        if (mc.player == null) return -1;
        var inventory = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (predicate.test(inventory.getItem(i))) return i;
        }
        return -1;
    }

    private boolean rayIntersectsBlock(float yaw, float pitch, BlockPos pos, float partialTick) {
        Vec3 eye = mc.player.getEyePosition(partialTick);
        Vec3 end = eye.add(rayDir(yaw, pitch).scale(mc.player.blockInteractionRange()));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }

    private BlockHitResult raycastFromRotation(float yaw, float pitch, float partialTick) {
        Vec3 eye = mc.player.getEyePosition(partialTick);
        Vec3 end = eye.add(rayDir(yaw, pitch).scale(mc.player.blockInteractionRange()));
        return mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
    }

    private static Vec3 rayDir(float yaw, float pitch) {
        float yawRad = (float) Math.toRadians(yaw);
        float pitchRad = (float) Math.toRadians(pitch);
        return new Vec3(
                -Math.sin(yawRad) * Math.cos(pitchRad),
                -Math.sin(pitchRad),
                Math.cos(yawRad) * Math.cos(pitchRad)
        );
    }

    // Random rolls -- delegate to RangeSetting random and clamp.
    private int rollChargeCount() {
        return Mth.clamp(charges.getRandomValueInt(), 1, MAX_ANCHOR_CHARGES);
    }

    private int rollTickDelay(RangeSetting setting) {
        return Math.max(0, setting.getRandomValueInt());
    }
}
