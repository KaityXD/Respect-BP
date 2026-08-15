package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.AdaptiveRotationEngine;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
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
import org.lwjgl.glfw.GLFW;

import java.util.List;

public class SafeAnchor extends Module {

    public enum Mode { SILENT, CAMERA }

    private final KeySetting triggerKey = new KeySetting("Trigger Key", "Keybind that activates safe anchor macro", GLFW.GLFW_KEY_G);
    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Rotation targeting mode", Mode.SILENT);
    private final BooleanSetting blatant = new BooleanSetting("Blatant", "Execute everything in 1 tick (SILENT mode only)", false);
    private final BooleanSetting repeat = new BooleanSetting("Repeat", "Restart the macro while the trigger key is held", true);
    private final RangeSetting switchDelay = new RangeSetting("Switch Delay", 0.0, 30.0, 3.0, 8.0, 1.0);
    private final NumberSetting totemSlot = new NumberSetting("Totem Slot", "Hotbar slot for totem/holding item", 9.0, 1.0, 9.0, 1.0);
    private final NumberSetting range = new NumberSetting("Range", "Targeting range in blocks", 4.5, 3.0, 6.0, 0.1);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", "Rotation speed in deg/s (CAMERA mode)", 180.0, 0.0, 360.0, 1.0);
    private final BooleanSetting protectSelf = new BooleanSetting("Self Protection", "Place protective glowstone block between anchor and self", true);
    private final BooleanSetting checkLoot = new BooleanSetting("Check Loot", "Abort explosion if armor/sword/totem loot is on anchor", true);

    private enum Step {
        IDLE, FIND_TARGET, PLACE_ANCHOR, CHARGE_ANCHOR, PLACE_SHIELD, EXPLODE, WAIT_BOOM, DONE
    }

    private Step currentStep = Step.IDLE;
    private int delayCounter = 0;
    private int currentStepDelay = -1;
    private int finishCooldown = 0;
    private boolean isActive = false;
    private boolean triggerWasDown = false;
    private int placeConfirmCounter = 0;
    private int boomWaitCounter = 0;

    // --- Ported from Kat's client: AdaptiveRotationEngine ---
    private final AdaptiveRotationEngine rotationEngine = new AdaptiveRotationEngine();

    public boolean isMacroActive() {
        return isActive;
    }

    private BlockPos targetAnchorPos = null;
    private BlockPos protectionBlockPos = null;

    public SafeAnchor() {
        super("SafeAnchor", "GrimAC-bypassing safe anchor macro with Vape-ported rotation engine", Category.COMBAT);
        blatant.setVisibility(() -> mode.getValue() == Mode.SILENT);
        rotationSpeed.setVisibility(() -> mode.getValue() == Mode.CAMERA);
        addSettings(triggerKey, mode, blatant, repeat, switchDelay, totemSlot, range, rotationSpeed, protectSelf, checkLoot);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        fullReset();
        finishCooldown = 0;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        fullReset();
        finishCooldown = 0;
        RotationHandler.clearSilent();
    }

    // ===================================================================
    //  Render tick — CAMERA mode applies rotation directly to the player
    // ===================================================================

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || !this.isActive || mode.getValue() != Mode.CAMERA) return;

        // In CAMERA mode, the engine updates on the motion-tick path
        // and we apply its current position directly to the player.
        mc.player.setYRot(rotationEngine.getCurrentYaw());
        mc.player.yRotO = rotationEngine.getPreviousYaw();
        mc.player.setXRot(rotationEngine.getCurrentPitch());
        mc.player.xRotO = rotationEngine.getPreviousPitch();
    }

    // ===================================================================
    //  Motion tick — the main macro state machine
    // ===================================================================

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.screen != null || mc.player == null || mc.level == null) return;

        if (finishCooldown > 0) {
            finishCooldown--;
            return;
        }

        // --- Trigger activation (edge-triggered) + hold-to-repeat ---
        boolean triggerDown = triggerKey.isPressed();
        if (!isActive && triggerDown && !triggerWasDown) {
            startMacro();
        }
        triggerWasDown = triggerDown;

        // Repeat: while the key is held, restart after each finished/aborted run.
        if (!isActive && repeat.getValue() && triggerDown && finishCooldown <= 0) {
            startMacro();
            finishCooldown = Math.max(finishCooldown, switchDelay.getRandomValueInt() + 2);
        }

        if (!isActive) return;

        // --- Range check — abort if anchor is out of range ---
        if (targetAnchorPos != null) {
            if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(targetAnchorPos)) > range.getValue()) {
                fullReset();
                return;
            }
        }

        // --- 1. Aim: compute world target & update engine's target angles FIRST ---
        updateAimTarget();

        // SILENT: 60 iterations ensures instant 1-tick convergence
        // CAMERA: scale iterations dynamically with rotationSpeed setting for fast, smooth aim
        int iterations = (mode.getValue() == Mode.SILENT)
                ? 60
                : Math.max(10, Math.round(rotationSpeed.getValue().floatValue() * 6.0f));
        rotationEngine.update(iterations);

        // --- 3. Apply: push engine's current rotation to the player/server ---
        applyRotation();

        // --- Step execution ---
        // Bookkeeping steps (FIND_TARGET / WAIT_BOOM) run instantly.
        // Only block interactions pay the switch delay so the server never
        // sees two block actions on the same tick.
        boolean isBlatant = blatant.getValue() && mode.getValue() == Mode.SILENT;
        int maxStepsPerTick = isBlatant ? 10 : 1;
        int stepsExecuted = 0;

        while (isActive && stepsExecuted < maxStepsPerTick) {
            Step prevStep = currentStep;
            switch (currentStep) {
                case FIND_TARGET -> executeFindTarget();
                case PLACE_ANCHOR -> { if (!waitDelay()) break; executePlaceAnchor(); }
                case CHARGE_ANCHOR -> { if (!waitDelay()) break; executeChargeAnchor(); }
                case PLACE_SHIELD -> { if (!waitDelay()) break; executePlaceShield(); }
                case EXPLODE -> { if (!waitDelay()) break; executeExplode(); }
                case WAIT_BOOM -> executeWaitBoom();
                case DONE -> fullReset();
                default -> {}
            }
            stepsExecuted++;

            if (currentStep == prevStep || currentStep == Step.IDLE) {
                break;
            }
        }
    }

    /**
     * Delay gate for block interactions. Returns true when the step may execute.
     * Each step samples its own random delay from the Switch Delay range.
     */
    private boolean waitDelay() {
        boolean isBlatant = blatant.getValue() && mode.getValue() == Mode.SILENT;
        if (isBlatant) return true;
        if (currentStepDelay < 0) currentStepDelay = switchDelay.getRandomValueInt();
        if (delayCounter < currentStepDelay) {
            delayCounter++;
            return false;
        }
        return true;
    }

    private void startMacro() {
        isActive = true;
        currentStep = Step.FIND_TARGET;
        delayCounter = 0;
        currentStepDelay = -1;
        placeConfirmCounter = 0;
        rotationEngine.reset();
    }

    // ===================================================================
    //  Aim target computation
    // ===================================================================

    private void updateAimTarget() {
        if (mc.player == null || mc.level == null) return;

        Vec3 aimTarget = null;

        switch (currentStep) {
            case FIND_TARGET -> {
                BlockHitResult hitResult = getPlayerLookHitResult();
                if (hitResult != null) {
                    BlockPos hitPos = hitResult.getBlockPos();
                    if (mc.level.getBlockState(hitPos).is(Blocks.RESPAWN_ANCHOR)) {
                        BlockHitResult bestHit = getBestBlockHitResult(hitPos);
                        if (bestHit != null) aimTarget = bestHit.getLocation();
                    } else {
                        BlockPos anchorPos = isReplaceable(hitPos) ? hitPos : hitPos.relative(hitResult.getDirection());
                        BlockHitResult placementHit = findPlacementSide(anchorPos);
                        if (placementHit != null) aimTarget = placementHit.getLocation();
                    }
                }
            }
            case PLACE_ANCHOR -> {
                if (targetAnchorPos != null) {
                    if (mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
                        BlockHitResult bestHit = getBestBlockHitResult(targetAnchorPos);
                        if (bestHit != null) aimTarget = bestHit.getLocation();
                    } else {
                        BlockHitResult hit = findPlacementSide(targetAnchorPos);
                        if (hit != null) aimTarget = hit.getLocation();
                    }
                }
            }
            case CHARGE_ANCHOR, EXPLODE -> {
                if (targetAnchorPos != null) {
                    BlockHitResult bestHit = getBestBlockHitResult(targetAnchorPos);
                    if (bestHit != null) aimTarget = bestHit.getLocation();
                }
            }
            case PLACE_SHIELD -> {
                computeProtectionPos();
                if (protectionBlockPos != null && protectSelf.getValue() && isReplaceable(protectionBlockPos)) {
                    BlockHitResult hit = findPlacementSide(protectionBlockPos);
                    if (hit != null) aimTarget = hit.getLocation();
                } else if (targetAnchorPos != null) {
                    BlockHitResult bestHit = getBestBlockHitResult(targetAnchorPos);
                    if (bestHit != null) aimTarget = bestHit.getLocation();
                }
            }
            default -> {}
        }

        if (aimTarget != null) {
            setEngineTarget(aimTarget);
        }
    }

    // ===================================================================
    //  Engine target → rotation application
    // ===================================================================

    /** Set the rotation engine to continuously track a world position. */
    private void setEngineTarget(Vec3 worldPos) {
        if (mc.player == null) return;

        // Configure engine based on mode (only needs to happen once per macro activation,
        // but re-applying is cheap — the fluent setters just overwrite fields)
        if (mode.getValue() == Mode.SILENT) {
            rotationEngine
                    .setSpeed(9.5f)          // near-instant for silent
                    .setTolerance(0.5f)
                    .setClampStepToRemaining(true)
                    .setScaleAxesProportionally(true)
                    .setAccelerationMode(AdaptiveRotationEngine.AccelerationMode.CUBIC)
                    .setJitterEnabled(false);  // no jitter in silent
        } else {
            float engineSpeed = Mth.clamp((float) (rotationSpeed.getValue() / 36.0 * 9.5), 0.1f, 9.5f);
            rotationEngine
                    .setSpeed(engineSpeed)
                    .setTolerance(1.0f)
                    .setClampStepToRemaining(true)
                    .setScaleAxesProportionally(true)
                    .setAccelerationMode(AdaptiveRotationEngine.AccelerationMode.CUBIC)
                    .setJitterEnabled(false);
        }

        // Use world-space tracking: the engine recalculates yaw/pitch from the player's
        // current eye position every tick, so the rotation follows the anchor even while
        // the player is walking toward it.
        rotationEngine.setWorldTarget(worldPos.x, worldPos.y, worldPos.z);
    }

    /** Apply the engine's current rotation to the player or RotationHandler. */
    private void applyRotation() {
        if (mc.player == null) return;

        float yaw = rotationEngine.getCurrentYaw();
        float pitch = rotationEngine.getCurrentPitch();

        if (mode.getValue() == Mode.SILENT) {
            // Server sees the engine-managed rotation; camera stays free
            RotationHandler.setSilent(yaw, pitch, 10.0f, RotationHandler.PRIORITY_HIGHEST);
        } else {
            // In CAMERA mode, update player rotation directly on motion tick too
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        }
    }

    /**
     * Check if the rotation engine has reached its target.
     * Used to gate step advancement when in CAMERA mode.
     */
    private boolean checkAimReady() {
        if (mode.getValue() == Mode.SILENT) return true; // silent is instant
        return rotationEngine.isComplete();
    }

    // ===================================================================
    //  Step implementations
    // ===================================================================

    private void executeFindTarget() {
        BlockHitResult hitResult = getPlayerLookHitResult();
        if (hitResult == null) {
            fullReset();
            return;
        }

        BlockPos hitPos = hitResult.getBlockPos();
        BlockState hitState = mc.level.getBlockState(hitPos);

        if (hitState.is(Blocks.RESPAWN_ANCHOR)) {
            targetAnchorPos = hitPos;
            if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(targetAnchorPos)) > range.getValue()) {
                fullReset();
                return;
            }
            computeProtectionPos();
            advanceTo(isAnchorCharged(targetAnchorPos) ? Step.PLACE_SHIELD : Step.CHARGE_ANCHOR);
            return;
        }

        targetAnchorPos = isReplaceable(hitPos) ? hitPos : hitPos.relative(hitResult.getDirection());

        if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(targetAnchorPos)) > range.getValue()) {
            fullReset();
            return;
        }

        if (mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
            computeProtectionPos();
            advanceTo(isAnchorCharged(targetAnchorPos) ? Step.PLACE_SHIELD : Step.CHARGE_ANCHOR);
            return;
        }

        computeProtectionPos();
        advanceTo(Step.PLACE_ANCHOR);
    }

    private void executePlaceAnchor() {
        if (targetAnchorPos == null) { fullReset(); return; }

        if (mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
            advanceTo(Step.CHARGE_ANCHOR);
            return;
        }

        if (!isReplaceable(targetAnchorPos) || !hasItem(Items.RESPAWN_ANCHOR)) {
            fullReset();
            return;
        }

        BlockHitResult hit = findPlacementSide(targetAnchorPos);
        if (hit == null) { fullReset(); return; }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > range.getValue()) {
            fullReset();
            return;
        }

        if (!checkAimReady()) return;

        net.minecraft.world.InteractionHand hand = getHandWithItem(Items.RESPAWN_ANCHOR);
        if (hand == net.minecraft.world.InteractionHand.MAIN_HAND && !swapTo(Items.RESPAWN_ANCHOR)) {
            fullReset();
            return;
        }

        performBlockInteraction(hit, hand);
        advanceTo(Step.CHARGE_ANCHOR);
    }

    private void executeChargeAnchor() {
        if (targetAnchorPos == null) { fullReset(); return; }

        if (isAnchorCharged(targetAnchorPos)) {
            advanceTo(Step.PLACE_SHIELD);
            return;
        }

        // Wait for the server to confirm the anchor before charging.
        // On servers that validate/reject placements, charging a ghost
        // anchor would put stray glowstone behind it instead.
        if (!mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
            if (++placeConfirmCounter > 20) {
                fullReset();
            }
            return;
        }
        placeConfirmCounter = 0;

        if (!hasItem(Items.GLOWSTONE)) { fullReset(); return; }

        BlockHitResult hit = getBestBlockHitResult(targetAnchorPos);
        if (hit == null) { fullReset(); return; }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > range.getValue()) {
            fullReset();
            return;
        }

        if (!checkAimReady()) return;

        net.minecraft.world.InteractionHand hand = getHandWithItem(Items.GLOWSTONE);
        if (hand == net.minecraft.world.InteractionHand.MAIN_HAND && !swapTo(Items.GLOWSTONE)) {
            fullReset();
            return;
        }

        performBlockInteraction(hit, hand);
        advanceTo(Step.PLACE_SHIELD);
    }

    private void executePlaceShield() {
        computeProtectionPos();

        if (!protectSelf.getValue() || protectionBlockPos == null || !isReplaceable(protectionBlockPos)) {
            advanceTo(Step.EXPLODE);
            return;
        }

        BlockHitResult hit = findPlacementSide(protectionBlockPos);
        if (hit == null) {
            advanceTo(Step.EXPLODE);
            return;
        }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > range.getValue()) {
            advanceTo(Step.EXPLODE);
            return;
        }

        if (!checkAimReady()) return;

        if (!hasItem(Items.GLOWSTONE)) {
            advanceTo(Step.EXPLODE);
            return;
        }

        net.minecraft.world.InteractionHand hand = getHandWithItem(Items.GLOWSTONE);
        if (hand == net.minecraft.world.InteractionHand.MAIN_HAND && !swapTo(Items.GLOWSTONE)) {
            advanceTo(Step.EXPLODE);
            return;
        }

        performBlockInteraction(hit, hand);
        advanceTo(Step.EXPLODE);
    }

    private void executeExplode() {
        if (targetAnchorPos == null) { fullReset(); return; }

        if (checkLoot.getValue() && hasLootNearby(targetAnchorPos)) {
            fullReset();
            return;
        }

        if (mc.level != null) {
            BlockState state = mc.level.getBlockState(targetAnchorPos);
            if (state.isAir() || isReplaceable(targetAnchorPos)) {
                fullReset();
                return;
            }
        }

        if (mc.player != null) {
            ItemStack mainHand = mc.player.getMainHandItem();
            if (mainHand.is(Items.GLOWSTONE) || mainHand.is(Items.RESPAWN_ANCHOR)) {
                int safeSlot = findSafeSlotForExplode();
                PacketUtils.setSelectedSlot(safeSlot);
            }
        }

        BlockHitResult hit = getBestBlockHitResult(targetAnchorPos);
        if (hit == null) { fullReset(); return; }

        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > range.getValue()) {
            fullReset();
            return;
        }

        if (!checkAimReady()) return;

        performBlockInteraction(hit, net.minecraft.world.InteractionHand.MAIN_HAND);

        advanceTo(Step.WAIT_BOOM);
    }

    private void executeWaitBoom() {
        if (targetAnchorPos == null) { fullReset(); return; }

        // The explosion is confirmed when the client no longer sees the anchor.
        // Then go straight to finding/placing the next one — no blind cooldown.
        if (!mc.level.getBlockState(targetAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
            if (repeat.getValue() && triggerKey.isPressed()) {
                advanceTo(Step.FIND_TARGET);
            } else {
                fullReset();
            }
            return;
        }

        // Server hasn't confirmed the boom yet — wait a moment, then give up.
        if (++boomWaitCounter > 15) {
            fullReset();
        }
    }

    private net.minecraft.world.InteractionHand getHandWithItem(Item item) {
        if (mc.player == null) return net.minecraft.world.InteractionHand.MAIN_HAND;
        if (mc.player.getMainHandItem().is(item)) return net.minecraft.world.InteractionHand.MAIN_HAND;
        if (mc.player.getOffhandItem().is(item)) return net.minecraft.world.InteractionHand.OFF_HAND;
        return net.minecraft.world.InteractionHand.MAIN_HAND;
    }

    // ===================================================================
    //  State management
    // ===================================================================

    private void advanceTo(Step next) {
        currentStep = next;
        delayCounter = 0;
        currentStepDelay = -1;
        placeConfirmCounter = 0;
        boomWaitCounter = 0;
    }

    private void fullReset() {
        isActive = false;
        currentStep = Step.IDLE;
        delayCounter = 0;
        currentStepDelay = -1;
        targetAnchorPos = null;
        protectionBlockPos = null;
        placeConfirmCounter = 0;
        rotationEngine.reset();
        RotationHandler.clearSilent();
    }

    // ===================================================================
    //  Block interaction
    // ===================================================================

    private void performBlockInteraction(BlockHitResult hit, net.minecraft.world.InteractionHand hand) {
        if (mc.player == null || mc.gameMode == null || hit == null) return;

        boolean wasSneaking = mc.player.isShiftKeyDown();
        if (!wasSneaking) mc.player.setShiftKeyDown(true);

        try {
            if (mode.getValue() == Mode.CAMERA) {
                if (mc.gameMode.useItemOn(mc.player, hand, hit).consumesAction()) {
                    mc.player.swing(hand);
                } else {
                    mc.gameMode.useItem(mc.player, hand);
                }
            } else {
                PacketUtils.placeBlock(hit, hand);
            }
        } finally {
            if (!wasSneaking) mc.player.setShiftKeyDown(false);
        }
    }

    // ===================================================================
    //  Ray-tracing / placement helpers
    // ===================================================================

    private Vec3 getFaceCenter(BlockPos pos, Direction side) {
        return Vec3.atCenterOf(pos).add(
                side.getStepX() * 0.5,
                side.getStepY() * 0.5,
                side.getStepZ() * 0.5
        );
    }

    public BlockHitResult getBestBlockHitResult(BlockPos pos) {
        if (mc.player == null || mc.level == null || pos == null) return null;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 blockCenter = Vec3.atCenterOf(pos);

        // 1. Try direct raycast from eye to block center
        BlockHitResult centerClip = mc.level.clip(new ClipContext(
                eyePos, blockCenter, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        if (centerClip != null && centerClip.getType() == HitResult.Type.BLOCK && centerClip.getBlockPos().equals(pos)) {
            Direction dir = centerClip.getDirection();
            Vec3 normal = new Vec3(dir.getStepX(), dir.getStepY(), dir.getStepZ());
            if (eyePos.subtract(centerClip.getLocation()).dot(normal) > 0) return centerClip;
        }

        // 2. Try all front-facing face centers
        double bestDist = Double.MAX_VALUE;
        BlockHitResult bestClip = null;

        for (Direction side : Direction.values()) {
            Vec3 faceCenter = getFaceCenter(pos, side);
            Vec3 normal = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ());
            if (eyePos.subtract(faceCenter).dot(normal) <= 0) continue;

            BlockHitResult faceClip = mc.level.clip(new ClipContext(
                    eyePos, faceCenter, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

            if (faceClip != null && faceClip.getType() == HitResult.Type.BLOCK && faceClip.getBlockPos().equals(pos)) {
                double dist = eyePos.distanceToSqr(faceClip.getLocation());
                if (dist < bestDist) { bestDist = dist; bestClip = faceClip; }
            }
        }

        if (bestClip != null) return bestClip;

        // 3. Fallback to best front-facing face
        Direction bestSide = null;
        double minCenterDist = Double.MAX_VALUE;

        for (Direction side : Direction.values()) {
            Vec3 faceCenter = getFaceCenter(pos, side);
            Vec3 normal = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ());
            if (eyePos.subtract(faceCenter).dot(normal) <= 0) continue;

            double dist = eyePos.distanceToSqr(faceCenter);
            if (dist < minCenterDist) { minCenterDist = dist; bestSide = side; }
        }

        if (bestSide == null) bestSide = Direction.UP;

        return new BlockHitResult(getFaceCenter(pos, bestSide), bestSide, pos, false);
    }

    private boolean isAnchorCharged(BlockPos pos) {
        if (mc.level == null || pos == null) return false;
        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(RespawnAnchorBlock.CHARGE) > 0;
    }

    private BlockHitResult getPlayerLookHitResult() {
        if (mc.player == null || mc.level == null) return null;
        Vec3 src = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1.0f);
        Vec3 end = src.add(look.scale(range.getValue()));
        BlockHitResult result = mc.level.clip(new ClipContext(
                src, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return (result != null && result.getType() == HitResult.Type.BLOCK) ? result : null;
    }

    private BlockHitResult findPlacementSide(BlockPos pos) {
        if (mc.player == null || mc.level == null) return null;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 lookVec = pos.getCenter().subtract(eyePos);
        double bestRelevancy = -Double.MAX_VALUE;
        Direction bestSide = null;
        BlockPos bestNeighbor = null;

        for (Direction side : Direction.values()) {
            BlockPos neighbor = pos.relative(side);
            if (targetAnchorPos != null && neighbor.equals(targetAnchorPos)) continue;
            if (isReplaceable(neighbor)) continue;

            Direction placeFace = side.getOpposite();
            Vec3 faceCenter = getFaceCenter(neighbor, placeFace);
            Vec3 normal = new Vec3(placeFace.getStepX(), placeFace.getStepY(), placeFace.getStepZ());
            if (eyePos.subtract(faceCenter).dot(normal) <= 0) continue;

            double relevancy = side.getAxis().choose(lookVec.x(), lookVec.y(), lookVec.z()) * side.getAxisDirection().getStep();
            if (relevancy > bestRelevancy) {
                bestRelevancy = relevancy;
                bestSide = side;
                bestNeighbor = neighbor;
            }
        }

        if (bestSide != null && bestNeighbor != null) {
            Direction placeFace = bestSide.getOpposite();
            Vec3 faceCenter = getFaceCenter(bestNeighbor, placeFace);

            BlockHitResult clipResult = mc.level.clip(new ClipContext(
                    eyePos, faceCenter, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

            if (clipResult != null && clipResult.getType() == HitResult.Type.BLOCK && clipResult.getBlockPos().equals(bestNeighbor)) {
                return clipResult;
            }

            return new BlockHitResult(faceCenter, placeFace, bestNeighbor, false);
        }

        return null;
    }

    // ===================================================================
    //  Shield / protection block logic
    // ===================================================================

    private boolean isValidShieldPos(BlockPos pos) {
        if (pos == null || mc.player == null) return false;
        if (!isReplaceable(pos)) return false;
        if (targetAnchorPos != null && pos.equals(targetAnchorPos)) return false;
        BlockPos playerPos = mc.player.blockPosition();
        if (pos.equals(playerPos) || pos.equals(playerPos.above())) return false;
        if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > range.getValue()) return false;
        return findPlacementSide(pos) != null;
    }

    private void computeProtectionPos() {
        if (mc.player == null || targetAnchorPos == null) {
            protectionBlockPos = null;
            return;
        }

        // If anchor is too close to player (~2 blocks), skip shield
        double distSq = mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(targetAnchorPos));
        if (distSq <= 4.0) {
            protectionBlockPos = null;
            return;
        }

        Vec3 playerPos = mc.player.position();
        Vec3 anchorPos = Vec3.atCenterOf(targetAnchorPos);
        Vec3 midpoint = playerPos.add(0, 0.5, 0).add(anchorPos).scale(0.5);
        BlockPos protPos = BlockPos.containing(midpoint.x, midpoint.y, midpoint.z);

        if (mc.player.getBlockY() > targetAnchorPos.getY()) {
            int targetY = (mc.player.getBlockY() + targetAnchorPos.getY()) / 2;
            protPos = new BlockPos((int) Math.floor(midpoint.x), targetY, (int) Math.floor(midpoint.z));
        }

        protectionBlockPos = isValidShieldPos(protPos) ? protPos : null;
    }

    // ===================================================================
    //  Inventory helpers
    // ===================================================================

    private boolean isReplaceable(BlockPos pos) {
        if (mc.level == null || pos == null) return false;
        BlockState blockState = mc.level.getBlockState(pos);
        if (blockState.isAir()) return true;
        return blockState.is(Blocks.SHORT_GRASS) || blockState.is(Blocks.TALL_GRASS)
                || blockState.is(Blocks.FERN) || blockState.is(Blocks.LARGE_FERN)
                || blockState.is(Blocks.DEAD_BUSH) || blockState.is(Blocks.VINE)
                || blockState.is(Blocks.FIRE) || blockState.is(Blocks.SOUL_FIRE)
                || blockState.is(Blocks.WATER) || blockState.is(Blocks.LAVA)
                || blockState.is(Blocks.SNOW) || blockState.is(Blocks.SEAGRASS)
                || blockState.is(Blocks.TALL_SEAGRASS) || blockState.is(Blocks.KELP)
                || blockState.canBeReplaced();
    }

    private boolean hasItem(Item item) {
        if (mc.player == null) return false;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) return true;
        }
        return mc.player.getOffhandItem().is(item);
    }

    private boolean swapTo(Item item) {
        if (mc.player == null) return false;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                PacketUtils.setSelectedSlot(i);
                return true;
            }
        }
        return mc.player.getOffhandItem().is(item);
    }

    private int findSafeSlotForExplode() {
        if (mc.player == null) return totemSlot.getValue().intValue() - 1;

        int preferredSlot = totemSlot.getValue().intValue() - 1;
        ItemStack preferredStack = mc.player.getInventory().getItem(preferredSlot);
        if (!preferredStack.is(Items.GLOWSTONE) && !preferredStack.is(Items.RESPAWN_ANCHOR)) {
            return preferredSlot;
        }

        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).isEmpty()) return i;
        }
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.is(Items.GLOWSTONE) && !stack.is(Items.RESPAWN_ANCHOR)) return i;
        }
        return preferredSlot;
    }

    // ===================================================================
    //  Loot detection
    // ===================================================================

    private boolean hasLootNearby(BlockPos pos) {
        if (mc.level == null || pos == null) return false;

        AABB searchBox = new AABB(pos).inflate(1.5);
        List<Entity> entities = mc.level.getEntities((Entity) null, searchBox, e -> e instanceof ItemEntity);
        for (Entity entity : entities) {
            if (entity instanceof ItemEntity itemEntity) {
                ItemStack stack = itemEntity.getItem();
                if (stack.isEmpty()) continue;

                Item item = stack.getItem();
                var equippable = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
                boolean isArmor = equippable != null && equippable.slot().isArmor();
                boolean isSword = item == Items.WOODEN_SWORD || item == Items.STONE_SWORD
                        || item == Items.IRON_SWORD || item == Items.GOLDEN_SWORD
                        || item == Items.DIAMOND_SWORD || item == Items.NETHERITE_SWORD;

                if (isArmor || isSword || item == Items.TOTEM_OF_UNDYING) return true;
            }
        }
        return false;
    }
}
