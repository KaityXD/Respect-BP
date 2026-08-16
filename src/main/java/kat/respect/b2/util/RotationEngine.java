package kat.respect.b2.util;

import kat.respect.b2.module.Module;
import kat.respect.b2.rotation.AdaptiveRotationController;
import kat.respect.b2.rotation.MouseRotationController;
import kat.respect.b2.rotation.RotationAngles;
import kat.respect.b2.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Universal Fluent Rotation & Combat Action Engine.
 * Provides intuitive, high-performance, and anticheat-safe builders for:
 * - {@link #aim(Module)}: Smooth, fluid, and silent targeting with optimal hitbox math
 * - {@link #place(Module)}: Smart block placement with auto-neighbor, auto-sneak, and fire absorption
 * - {@link #attack(Module)}: Combat attacks with weapon auto-swap, shield-break, crit gating, and sprint reset
 * - {@link #interact(Module)} / {@link #use(Module)}: Fast block & item interactions (anchors, crystals, pearls)
 * - {@link #breakBlock(Module)}: Quick mining and fire extinguishing
 * - {@link #restore(Module)}: Seamless camera & silent rotation recovery
 */
public final class RotationEngine {

    private static final Minecraft mc = Minecraft.getInstance();
    private static final RotationConvergenceTracker convergenceTracker = new RotationConvergenceTracker();

    private RotationEngine() {}

    public static RotationConvergenceTracker getConvergenceTracker() {
        return convergenceTracker;
    }

    public static void setSneaking(boolean sneak) {
        if (mc.player == null) return;
        Input current = mc.player.input != null && mc.player.input.keyPresses != null
                ? mc.player.input.keyPresses
                : Input.EMPTY;
        Input updated = new Input(
                current.forward(),
                current.backward(),
                current.left(),
                current.right(),
                current.jump(),
                sneak,
                current.sprint()
        );
        PacketUtils.send(new ServerboundPlayerInputPacket(updated));
    }

    // =========================================================================
    //  Entrypoint Builders
    // =========================================================================

    public static AimBuilder aim(Module requester) {
        return new AimBuilder(requester);
    }

    public static PlaceBuilder place(Module requester) {
        return new PlaceBuilder(requester);
    }

    public static AttackBuilder attack(Module requester) {
        return new AttackBuilder(requester);
    }

    public static InteractBuilder interact(Module requester) {
        return new InteractBuilder(requester);
    }

    public static InteractBuilder use(Module requester) {
        return new InteractBuilder(requester);
    }

    public static BreakBuilder breakBlock(Module requester) {
        return new BreakBuilder(requester);
    }

    public static RestoreBuilder restore(Module requester) {
        return new RestoreBuilder(requester);
    }

    // =========================================================================
    //  Quick 1-Liner Static Helpers
    // =========================================================================

    public static boolean aim(LivingEntity target, float speed) {
        return aim(null).to(target).speed(speed).execute();
    }

    public static boolean aim(Vec3 targetPos, float speed) {
        return aim(null).to(targetPos).speed(speed).execute();
    }

    public static boolean place(BlockPos pos, Item item, float speed) {
        return place(null).at(pos).withItem(item).speed(speed).execute();
    }

    public static boolean interact(BlockPos pos, float speed) {
        return interact(null).on(pos).speed(speed).execute();
    }

    public static boolean attack(LivingEntity target, float speed) {
        return attack(null).target(target).speed(speed).execute();
    }

    public static boolean restore(float speed) {
        return restore(null).speed(speed).execute();
    }

    // =========================================================================
    //  1. Aim Builder
    // =========================================================================

    public static class AimBuilder {
        private final Module requester;
        private LivingEntity entityTarget;
        private Vec3 vecTarget;
        private Float directYaw;
        private Float directPitch;

        private float yawSpeed = 180f;
        private float pitchSpeed = 180f;
        private boolean silent = false;
        private RotationUtils.AimType aimType = RotationUtils.AimType.REGULAR;
        private RotationUtils.Priority priority = RotationUtils.Priority.NORMAL;
        private RotationUtils.EntityPoints points = RotationUtils.EntityPoints.CLOSEST;
        private float multipoint = 50f;
        private int predictTicks = 0;
        private boolean random = false;
        private boolean throughWalls = false;
        private Runnable onComplete;
        private Consumer<float[]> onTick;

        public AimBuilder(Module requester) {
            this.requester = requester;
        }

        public AimBuilder to(LivingEntity entity) {
            this.entityTarget = entity;
            this.vecTarget = null;
            return this;
        }

        public AimBuilder to(Vec3 pos) {
            this.vecTarget = pos;
            this.entityTarget = null;
            return this;
        }

        public AimBuilder to(BlockPos pos) {
            this.vecTarget = Vec3.atCenterOf(pos);
            this.entityTarget = null;
            return this;
        }

        public AimBuilder to(float yaw, float pitch) {
            this.directYaw = yaw;
            this.directPitch = pitch;
            return this;
        }

        public AimBuilder speed(float speed) {
            this.yawSpeed = speed;
            this.pitchSpeed = speed;
            return this;
        }

        public AimBuilder speed(float yawSpeed, float pitchSpeed) {
            this.yawSpeed = yawSpeed;
            this.pitchSpeed = pitchSpeed;
            return this;
        }

        public AimBuilder silent() {
            this.silent = true;
            return this;
        }

        public AimBuilder silent(boolean s) {
            this.silent = s;
            return this;
        }

        public AimBuilder camera() {
            this.silent = false;
            return this;
        }

        public AimBuilder priority(RotationUtils.Priority priority) {
            this.priority = priority;
            return this;
        }

        public AimBuilder aimType(RotationUtils.AimType aimType) {
            this.aimType = aimType;
            return this;
        }

        public AimBuilder windMouse() {
            this.aimType = RotationUtils.AimType.WINDMOUSE;
            return this;
        }

        public AimBuilder blatant() {
            this.aimType = RotationUtils.AimType.BLATANT;
            return this;
        }

        public AimBuilder points(RotationUtils.EntityPoints points) {
            this.points = points;
            return this;
        }

        public AimBuilder multipoint(float factor) {
            this.multipoint = factor;
            return this;
        }

        public AimBuilder predict(int ticks) {
            this.predictTicks = ticks;
            return this;
        }

        public AimBuilder random(boolean r) {
            this.random = r;
            return this;
        }

        public AimBuilder throughWalls(boolean t) {
            this.throughWalls = t;
            return this;
        }

        public AimBuilder onComplete(Runnable r) {
            this.onComplete = r;
            return this;
        }

        public AimBuilder onTick(Consumer<float[]> consumer) {
            this.onTick = consumer;
            return this;
        }

        public boolean execute() {
            if (mc.player == null) return false;

            if (directYaw != null && directPitch != null) {
                return aimFixed(directYaw, directPitch);
            }
            if (entityTarget != null) {
                Vec3 aimPoint;
                if (predictTicks > 0) {
                    aimPoint = RotationUtils.predictAimPoint(entityTarget, predictTicks, points);
                } else {
                    float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
                    float shrink = multipoint * 0.01f;
                    Optional<Vec3> opt = RotationUtils.getPossiblePoints(entityTarget, shrink, points, random, throughWalls, pt);
                    if (opt.isEmpty()) return false;
                    aimPoint = opt.get();
                }
                return aimAt(aimPoint);
            }
            if (vecTarget != null) {
                return aimAt(vecTarget);
            }
            return false;
        }

        // =================================================================
        //  Managed engine backends (kat.respect.b2.rotation)
        // =================================================================

        private boolean aimAt(Vec3 point) {
            RotationManager rm = RotationManager.INSTANCE;
            rm.rotationControlClaim.setPriority(requester, priority.getValue());
            if (!rm.rotationControlClaim.acquire(requester, true)) return false;

            MouseRotationController controller = reuseOrCreate(rm);
            if (!(controller instanceof AdaptiveRotationController adaptive)) return false;
            adaptive.setTarget(point);
            configureController(adaptive);
            rm.setController(adaptive);
            rm.setCameraMode(!silent);
            if (aimType == RotationUtils.AimType.BLATANT) {
                RotationAngles target = adaptive.calculateRotation(point);
                rm.snapControllerToTarget(target.getYaw(), target.getPitch());
            } else {
                rm.advanceAndApplyNow(1);
            }
            fireCallbacks();
            return true;
        }

        private boolean aimFixed(float yaw, float pitch) {
            RotationManager rm = RotationManager.INSTANCE;
            rm.rotationControlClaim.setPriority(requester, priority.getValue());
            if (!rm.rotationControlClaim.acquire(requester, true)) return false;

            MouseRotationController controller = reuseOrCreate(rm);
            if (!(controller instanceof AdaptiveRotationController adaptive)) return false;
            adaptive.setTargetRotation(yaw, pitch);
            configureController(adaptive);
            rm.setController(adaptive);
            rm.setCameraMode(!silent);
            if (aimType == RotationUtils.AimType.BLATANT) {
                rm.snapControllerToTarget(yaw, pitch);
            } else {
                rm.advanceAndApplyNow(1);
            }
            fireCallbacks();
            return true;
        }

        /**
         * Reuses the controller the requester already owns when re-aiming, so
         * per-tick execute() calls keep rotation continuity instead of
         * recreating the controller and resetting its state every tick.
         */
        private MouseRotationController reuseOrCreate(RotationManager rm) {
            MouseRotationController active = rm.getActiveController();
            if (active instanceof AdaptiveRotationController && rm.rotationControlClaim.isOwnedBy(requester)) {
                return active;
            }
            return new AdaptiveRotationController();
        }

        private void configureController(AdaptiveRotationController controller) {
            // Old speeds were degrees/second; the engine consumes pixels per
            // update with ~50 updates/tick, so deg/s maps to speed via /37.5
            // (matches Vape's scaleAngleToRotationSpeed).
            controller.setSpeed(Math.max(yawSpeed, pitchSpeed) / 37.5f);
            controller.setTolerance(3.0f);
            switch (aimType) {
                case WINDMOUSE -> {
                    controller.setLinearAcceleration(true);
                    controller.setRandomizeMovement(true);
                }
                case BLATANT -> controller.setClampStepToRemaining(true);
                case REGULAR -> {
                }
            }
        }

        private void fireCallbacks() {
            if (onTick != null) {
                onTick.accept(new float[]{
                        RotationManager.INSTANCE.getManagedYaw(),
                        RotationManager.INSTANCE.getManagedPitch()
                });
            }
            if (onComplete != null) {
                onComplete.run();
            }
        }
    }

    // =========================================================================
    //  2. Place Builder
    // =========================================================================

    public static class PlaceBuilder {
        private final Module requester;
        private BlockPos targetPos;
        private Item placeItem;
        private int explicitSlot = -1;

        private boolean autoNeighbor = true;
        private boolean autoSneak = true;
        private boolean absorbReplaceable = true;
        private boolean grimBypass = true;
        private boolean requireRaycast = true;
        private boolean swapBack = false;
        private int swapBackDelayTicks = 0;

        private float speed = 360f;
        private boolean silent = true;
        private RotationUtils.Priority priority = RotationUtils.Priority.HIGH;
        private Runnable onPlace;

        public PlaceBuilder(Module requester) {
            this.requester = requester;
        }

        public PlaceBuilder at(BlockPos pos) {
            this.targetPos = pos;
            return this;
        }

        public PlaceBuilder withItem(Item item) {
            this.placeItem = item;
            return this;
        }

        public PlaceBuilder withSlot(int slot) {
            this.explicitSlot = slot;
            return this;
        }

        public PlaceBuilder autoNeighbor(boolean auto) {
            this.autoNeighbor = auto;
            return this;
        }

        public PlaceBuilder autoSneak(boolean sneak) {
            this.autoSneak = sneak;
            return this;
        }

        public PlaceBuilder absorbReplaceable(boolean absorb) {
            this.absorbReplaceable = absorb;
            return this;
        }

        public PlaceBuilder grimBypass(boolean grim) {
            this.grimBypass = grim;
            return this;
        }

        public PlaceBuilder requireRaycast(boolean raycast) {
            this.requireRaycast = raycast;
            return this;
        }

        public PlaceBuilder swapBack(boolean back, int delayTicks) {
            this.swapBack = back;
            this.swapBackDelayTicks = delayTicks;
            return this;
        }

        public PlaceBuilder speed(float s) {
            this.speed = s;
            return this;
        }

        public PlaceBuilder silent() {
            this.silent = true;
            return this;
        }

        public PlaceBuilder silent(boolean s) {
            this.silent = s;
            return this;
        }

        public PlaceBuilder camera() {
            this.silent = false;
            return this;
        }

        public PlaceBuilder priority(RotationUtils.Priority p) {
            this.priority = p;
            return this;
        }

        public PlaceBuilder onPlace(Runnable callback) {
            this.onPlace = callback;
            return this;
        }

        public boolean execute() {
            if (mc.player == null || mc.level == null || targetPos == null) return false;

            BlockPos actualPlacePos = targetPos;
            BlockState currentState = mc.level.getBlockState(actualPlacePos);

            // Handle replaceable blocks (fire, tall grass, snow, water)
            if (absorbReplaceable && (currentState.isAir() || isReplaceableBlock(currentState))) {
                // Pos is already suitable for placement directly
            }

            // Find placement neighbor face
            BlockUtils.PlacementHit placementHit = null;
            if (autoNeighbor) {
                placementHit = BlockUtils.findPlacementHit(actualPlacePos, requireRaycast);
            }

            if (placementHit == null) {
                // Fallback: direct down face if solid underneath
                BlockPos below = actualPlacePos.below();
                if (mc.level.getBlockState(below).isFaceSturdy(mc.level, below, Direction.UP)) {
                    placementHit = new BlockUtils.PlacementHit(actualPlacePos,
                            new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false));
                }
            }

            if (placementHit == null) return false;

            // Slot selection & swapping
            int prevSlot = PacketUtils.getSelectedSlot();
            int targetSlot = explicitSlot;
            if (targetSlot < 0 && placeItem != null) {
                targetSlot = findItemSlot(placeItem);
            }
            if (targetSlot >= 0 && targetSlot != prevSlot) {
                PacketUtils.setSelectedSlot(targetSlot);
            }

            // Auto-Aim to placement hit location
            Vec3 hitVec = placementHit.hitResult().getLocation();
            RotationEngine.aim(requester)
                    .to(hitVec)
                    .speed(speed)
                    .silent(silent)
                    .priority(priority)
                    .aimType(RotationUtils.AimType.BLATANT)
                    .execute();

            // Auto-Sneak check
            BlockPos clickedBlockPos = placementHit.hitResult().getBlockPos();
            BlockState clickedBlockState = mc.level.getBlockState(clickedBlockPos);
            boolean needsSneak = autoSneak && isInteractableBlock(clickedBlockState) && !mc.player.isShiftKeyDown();

            if (needsSneak) {
                setSneaking(true);
            }

            // GrimAC DuplicateRotPlace check
            if (grimBypass) {
                convergenceTracker.markInteraction();
            }

            // Execute block interaction
            InteractionResult result = BlockUtils.interactWithBlock(placementHit.hitResult(), true);

            if (needsSneak) {
                setSneaking(false);
            }

            if (swapBack && targetSlot >= 0 && targetSlot != prevSlot) {
                PacketUtils.setSelectedSlot(prevSlot);
            }

            if (result.consumesAction()) {
                if (onPlace != null) onPlace.run();
                return true;
            }
            return false;
        }
    }

    // =========================================================================
    //  3. Attack Builder
    // =========================================================================

    public static class AttackBuilder {
        private final Module requester;
        private LivingEntity targetEntity;
        private Item weaponItem;
        private boolean bestWeapon = false;
        private boolean critOnly = false;
        private boolean shieldBreak = true;
        private boolean sprintReset = true;

        private float speed = 360f;
        private boolean silent = true;
        private RotationUtils.AimType aimType = RotationUtils.AimType.BLATANT;
        private RotationUtils.EntityPoints points = RotationUtils.EntityPoints.CLOSEST;
        private int predictTicks = 0;
        private Runnable onHit;

        public AttackBuilder(Module requester) {
            this.requester = requester;
        }

        public AttackBuilder target(LivingEntity target) {
            this.targetEntity = target;
            return this;
        }

        public AttackBuilder weapon(Item weapon) {
            this.weaponItem = weapon;
            return this;
        }

        public AttackBuilder bestWeapon(boolean best) {
            this.bestWeapon = best;
            return this;
        }

        public AttackBuilder critOnly(boolean crit) {
            this.critOnly = crit;
            return this;
        }

        public AttackBuilder shieldBreak(boolean breakShield) {
            this.shieldBreak = breakShield;
            return this;
        }

        public AttackBuilder sprintReset(boolean reset) {
            this.sprintReset = reset;
            return this;
        }

        public AttackBuilder speed(float s) {
            this.speed = s;
            return this;
        }

        public AttackBuilder silent() {
            this.silent = true;
            return this;
        }

        public AttackBuilder silent(boolean s) {
            this.silent = s;
            return this;
        }

        public AttackBuilder camera() {
            this.silent = false;
            return this;
        }

        public AttackBuilder aimType(RotationUtils.AimType type) {
            this.aimType = type;
            return this;
        }

        public AttackBuilder points(RotationUtils.EntityPoints points) {
            this.points = points;
            return this;
        }

        public AttackBuilder predict(int ticks) {
            this.predictTicks = ticks;
            return this;
        }

        public AttackBuilder onHit(Runnable callback) {
            this.onHit = callback;
            return this;
        }

        public boolean execute() {
            if (mc.player == null || targetEntity == null || !targetEntity.isAlive()) return false;

            // Crit check
            if (critOnly) {
                boolean isFalling = mc.player.fallDistance > 0.0f && !mc.player.onGround() && !mc.player.isInWater() && !mc.player.onClimbable();
                if (!isFalling) return false;
            }

            int prevSlot = PacketUtils.getSelectedSlot();

            // Shield break check
            boolean targetIsBlocking = targetEntity instanceof Player p && p.isUsingItem() && p.getUseItem().is(Items.SHIELD);
            if (shieldBreak && targetIsBlocking) {
                int axeSlot = findAxeSlot();
                if (axeSlot >= 0) {
                    PacketUtils.setSelectedSlot(axeSlot);
                }
            } else if (weaponItem != null) {
                int weaponSlot = findItemSlot(weaponItem);
                if (weaponSlot >= 0) {
                    PacketUtils.setSelectedSlot(weaponSlot);
                }
            } else if (bestWeapon) {
                int bestSlot = findBestWeaponSlot();
                if (bestSlot >= 0) {
                    PacketUtils.setSelectedSlot(bestSlot);
                }
            }

            // Aim to target
            RotationEngine.aim(requester)
                    .to(targetEntity)
                    .speed(speed)
                    .silent(silent)
                    .aimType(aimType)
                    .points(points)
                    .predict(predictTicks)
                    .execute();

            // Sprint reset (W-tap packet emulation for 100% knockback)
            if (sprintReset && mc.player.isSprinting()) {
                PacketUtils.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
                PacketUtils.sendAttack(targetEntity);
                PacketUtils.sendSwing(InteractionHand.MAIN_HAND);
                PacketUtils.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_SPRINTING));
            } else {
                PacketUtils.sendAttack(targetEntity);
                PacketUtils.sendSwing(InteractionHand.MAIN_HAND);
            }

            if (onHit != null) {
                onHit.run();
            }
            return true;
        }
    }

    // =========================================================================
    //  4. Interact / Use Builder
    // =========================================================================

    public static class InteractBuilder {
        private final Module requester;
        private BlockPos blockPos;
        private Entity entityTarget;
        private Item useItem;
        private InteractionHand hand = InteractionHand.MAIN_HAND;
        private boolean autoSneak = true;
        private boolean swapBack = false;
        private int swapBackDelay = 0;

        private float speed = 360f;
        private boolean silent = true;
        private Runnable onComplete;

        public InteractBuilder(Module requester) {
            this.requester = requester;
        }

        public InteractBuilder on(BlockPos pos) {
            this.blockPos = pos;
            return this;
        }

        public InteractBuilder on(Entity entity) {
            this.entityTarget = entity;
            return this;
        }

        public InteractBuilder withItem(Item item) {
            this.useItem = item;
            return this;
        }

        public InteractBuilder hand(InteractionHand hand) {
            this.hand = hand;
            return this;
        }

        public InteractBuilder autoSneak(boolean sneak) {
            this.autoSneak = sneak;
            return this;
        }

        public InteractBuilder swapBack(boolean back, int delay) {
            this.swapBack = back;
            this.swapBackDelay = delay;
            return this;
        }

        public InteractBuilder speed(float s) {
            this.speed = s;
            return this;
        }

        public InteractBuilder silent() {
            this.silent = true;
            return this;
        }

        public InteractBuilder silent(boolean s) {
            this.silent = s;
            return this;
        }

        public InteractBuilder camera() {
            this.silent = false;
            return this;
        }

        public InteractBuilder onComplete(Runnable r) {
            this.onComplete = r;
            return this;
        }

        public boolean execute() {
            if (mc.player == null) return false;

            int prevSlot = PacketUtils.getSelectedSlot();
            int targetSlot = useItem != null ? findItemSlot(useItem) : -1;
            if (targetSlot >= 0 && targetSlot != prevSlot) {
                PacketUtils.setSelectedSlot(targetSlot);
            }

            if (blockPos != null && mc.level != null) {
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(blockPos), Direction.UP, blockPos, false);
                RotationEngine.aim(requester)
                        .to(hit.getLocation())
                        .speed(speed)
                        .silent(silent)
                        .aimType(RotationUtils.AimType.BLATANT)
                        .execute();

                BlockState state = mc.level.getBlockState(blockPos);
                boolean needsSneak = autoSneak && isInteractableBlock(state) && !mc.player.isShiftKeyDown();

                if (needsSneak) {
                    setSneaking(true);
                }

                BlockUtils.interactWithBlock(hit, true);

                if (needsSneak) {
                    setSneaking(false);
                }
            } else if (entityTarget != null) {
                RotationEngine.aim(requester)
                        .to(entityTarget.position().add(0, entityTarget.getBbHeight() / 2, 0))
                        .speed(speed)
                        .silent(silent)
                        .aimType(RotationUtils.AimType.BLATANT)
                        .execute();

                PacketUtils.sendInteract(entityTarget, hand);
            } else {
                // Item use in air (pearl, food, firework)
                if (mc.gameMode != null) {
                    mc.gameMode.useItem(mc.player, hand);
                }
            }

            if (swapBack && targetSlot >= 0 && targetSlot != prevSlot) {
                PacketUtils.setSelectedSlot(prevSlot);
            }

            if (onComplete != null) {
                onComplete.run();
            }
            return true;
        }
    }

    // =========================================================================
    //  5. Break Block Builder
    // =========================================================================

    public static class BreakBuilder {
        private final Module requester;
        private BlockPos blockPos;
        private boolean bestTool = true;
        private boolean instant = true;
        private float speed = 360f;
        private boolean silent = true;
        private Runnable onBreak;

        public BreakBuilder(Module requester) {
            this.requester = requester;
        }

        public BreakBuilder at(BlockPos pos) {
            this.blockPos = pos;
            return this;
        }

        public BreakBuilder bestTool(boolean tool) {
            this.bestTool = tool;
            return this;
        }

        public BreakBuilder instant(boolean inst) {
            this.instant = inst;
            return this;
        }

        public BreakBuilder speed(float s) {
            this.speed = s;
            return this;
        }

        public BreakBuilder silent() {
            this.silent = true;
            return this;
        }

        public BreakBuilder onBreak(Runnable r) {
            this.onBreak = r;
            return this;
        }

        public boolean execute() {
            if (mc.player == null || mc.level == null || blockPos == null) return false;

            if (bestTool) {
                BlockState state = mc.level.getBlockState(blockPos);
                int toolSlot = findBestToolSlot(state);
                if (toolSlot >= 0) {
                    PacketUtils.setSelectedSlot(toolSlot);
                }
            }

            RotationEngine.aim(requester)
                    .to(Vec3.atCenterOf(blockPos))
                    .speed(speed)
                    .silent(silent)
                    .aimType(RotationUtils.AimType.BLATANT)
                    .execute();

            if (mc.gameMode != null) {
                if (instant) {
                    mc.gameMode.destroyBlock(blockPos);
                } else {
                    mc.gameMode.startDestroyBlock(blockPos, Direction.UP);
                }
            }

            PacketUtils.sendSwing(InteractionHand.MAIN_HAND);
            if (onBreak != null) onBreak.run();
            return true;
        }
    }

    // =========================================================================
    //  6. Restore Builder
    // =========================================================================

    public static class RestoreBuilder {
        private final Module requester;
        private float speed = 180f;
        private boolean silent = true;
        private RotationUtils.AimType aimType = RotationUtils.AimType.REGULAR;
        private boolean scaleSpeed = true;
        private Runnable onComplete;

        public RestoreBuilder(Module requester) {
            this.requester = requester;
        }

        public RestoreBuilder speed(float s) {
            this.speed = s;
            return this;
        }

        public RestoreBuilder instant() {
            this.aimType = RotationUtils.AimType.BLATANT;
            return this;
        }

        public RestoreBuilder silent(boolean s) {
            this.silent = s;
            return this;
        }

        public RestoreBuilder onComplete(Runnable r) {
            this.onComplete = r;
            return this;
        }

        public boolean execute() {
            RotationManager rm = RotationManager.INSTANCE;
            if (requester != null) {
                rm.releaseOwned(requester);
            } else if (rm.getActiveController() != null) {
                rm.releaseController(rm.getActiveController());
            }
            if (rm.isStillReturning()) {
                return true;
            }
            if (onComplete != null) {
                onComplete.run();
            }
            return false;
        }
    }

    // =========================================================================
    //  Inventory & Block Helpers
    // =========================================================================

    public static int findItemSlot(Item item) {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    public static int findAxeSlot() {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(ItemTags.AXES)) {
                return i;
            }
        }
        return -1;
    }

    public static int findBestWeaponSlot() {
        if (mc.player == null) return -1;
        int bestSlot = -1;
        float bestDamage = -1f;

        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            Item item = stack.getItem();
            if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || item instanceof MaceItem) {
                float dmg = 4f;
                if (item instanceof MaceItem) dmg = 10f;
                else if (item == Items.NETHERITE_SWORD) dmg = 8f;
                else if (item == Items.DIAMOND_SWORD) dmg = 7f;
                else if (stack.is(ItemTags.AXES)) dmg = 6f;

                if (dmg > bestDamage) {
                    bestDamage = dmg;
                    bestSlot = i;
                }
            }
        }
        return bestSlot;
    }

    public static int findBestToolSlot(BlockState state) {
        if (mc.player == null) return -1;
        int bestSlot = -1;
        float bestSpeed = 1.0f;

        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    public static boolean isReplaceableBlock(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.FIRE
                || block == Blocks.SOUL_FIRE
                || block == Blocks.SHORT_GRASS
                || block == Blocks.TALL_GRASS
                || block == Blocks.SEAGRASS
                || block == Blocks.SNOW
                || block == Blocks.WATER
                || state.canBeReplaced();
    }

    public static boolean isInteractableBlock(BlockState state) {
        Block block = state.getBlock();
        return block instanceof ChestBlock
                || block instanceof EnderChestBlock
                || block instanceof BarrelBlock
                || block instanceof ShulkerBoxBlock
                || block instanceof CraftingTableBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof AnvilBlock
                || block instanceof HopperBlock
                || block instanceof DispenserBlock
                || block instanceof DropperBlock
                || block instanceof EnchantingTableBlock
                || block instanceof BrewingStandBlock
                || block instanceof BeaconBlock
                || block instanceof LoomBlock
                || block instanceof CartographyTableBlock
                || block instanceof GrindstoneBlock
                || block instanceof StonecutterBlock
                || block instanceof SmithingTableBlock
                || block instanceof LecternBlock
                || block instanceof DoorBlock
                || block instanceof TrapDoorBlock
                || block instanceof FenceGateBlock
                || block instanceof LeverBlock
                || block instanceof ButtonBlock
                || block instanceof NoteBlock
                || block instanceof RepeaterBlock
                || block instanceof ComparatorBlock
                || block instanceof DaylightDetectorBlock
                || block instanceof BedBlock
                || block instanceof RespawnAnchorBlock
                || block instanceof BellBlock
                || block instanceof JukeboxBlock
                || block instanceof CakeBlock;
    }
}
