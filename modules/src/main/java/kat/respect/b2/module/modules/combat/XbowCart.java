package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.AdaptiveRotationEngine;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * Xbow cart ("expo"): places a rail + TNT minecart on the block under your
 * crosshair, lights a fire between the player and the cart, then fires a
 * charged crossbow through it. The arrow passes through the fire, ignites, and
 * hits the cart — a flaming arrow detonates a TNT minecart with an explosion
 * scaled by the arrow's velocity, and a crossbow always fires at max velocity.
 *
 * Like SafeAnchor, the rotation is driven by a Mode: SILENT rewrites the
 * packets (camera stays free — anti-cheat safe placements), CAMERA turns the
 * real view to each placement spot at a configurable speed and waits until the
 * aim is on it. Placement is always where you look; the crossbow shot is never
 * aimed by the module — the arrow flies where you look.
 */
public final class XbowCart extends Module {

    public enum Mode {
        SILENT, CAMERA
    }

    private enum Step {
        IDLE, LOAD, PLACE_RAIL, PLACE_CART, IGNITE, FIRE, RESTORE
    }

    private final KeySetting triggerKey = new KeySetting("Trigger", "Hold this key to run the sequence", GLFW.GLFW_KEY_UNKNOWN);
    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "SILENT = packet rotations, camera free. CAMERA = the real view turns to each placement spot", Mode.SILENT);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", "Degrees per second while aiming (CAMERA mode)", 180.0, 30.0, 360.0, 5.0);
    private final BooleanSetting autoLoad = new BooleanSetting("Auto Load", "Charge the crossbow first if it is not loaded", true);
    private final BooleanSetting ignite = new BooleanSetting("Ignite", "Light a fire between you and the cart so the arrow ignites", true);
    private final NumberSetting delay = new NumberSetting("Delay", "Ticks between sequence actions", 1.0, 0.0, 5.0, 1.0);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous hotbar slot", true);

    private final AdaptiveRotationEngine rotationEngine = new AdaptiveRotationEngine();

    private Step step = Step.IDLE;
    private final TimerUtil timer = new TimerUtil();
    private boolean triggerWasDown = false;
    private boolean loadingSwapped = false;
    private boolean loadStarted = false;
    private boolean loadRetried = false;

    private int originalSlot = -1;
    private int xbowSlot = -1;
    private int railSlot = -1;
    private int cartSlot = -1;
    private int fnSlot = -1;
    private BlockPos supportPos = null;
    private BlockPos railPos = null;
    private BlockPos firePos = null;

    public XbowCart() {
        super("XbowCart", "Executes high-burst TNT cart combos via multi-stage rail placement, flint ignition, and crossbow release powered by an anti-cheat safe silent rotation engine", Category.COMBAT);
        rotationSpeed.setVisibility(() -> mode.getValue() == Mode.CAMERA);
        addSettings(triggerKey, mode, rotationSpeed, autoLoad, ignite, delay, swapBack);
    }

    @Override
    protected void onEnable() {
        resetSequence();
    }

    @Override
    protected void onDisable() {
        abortSequence();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null) {
            if (step != Step.IDLE) abortSequence();
            return;
        }

        boolean down = triggerKey.isPressed();
        if (step == Step.IDLE) {
            if (down && !triggerWasDown) {
                startSequence();
            }
            triggerWasDown = down;
            return;
        }
        triggerWasDown = down;

        tickSequence();
    }

    // ===================================================================
    //  Sequence
    // ===================================================================

    private void startSequence() {
        // Placement is always where the player is looking — no target locking.
        supportPos = findLookedAtSupportBlock();
        if (supportPos == null) {
            resetSequence();
            return;
        }
        railPos = supportPos.above();
        firePos = ignite.getValue() ? findFireBlock() : null;

        xbowSlot = findItemSlot(Items.CROSSBOW);
        railSlot = findItemSlot(Items.RAIL);
        cartSlot = findItemSlot(Items.TNT_MINECART);
        fnSlot = ignite.getValue() ? findItemSlot(Items.FLINT_AND_STEEL) : -1;

        if (xbowSlot == -1 || railSlot == -1 || cartSlot == -1) {
            resetSequence();
            return;
        }
        if (ignite.getValue() && fnSlot == -1) {
            resetSequence();
            return;
        }

        ItemStack xbow = mc.player.getInventory().getItem(xbowSlot);
        if (!CrossbowItem.isCharged(xbow)) {
            if (!autoLoad.getValue()) {
                resetSequence();
                return;
            }
            if (mc.player.getProjectile(xbow).isEmpty()) {
                resetSequence();
                return;
            }
        }

        originalSlot = PacketUtils.getSelectedSlot();
        AutoInventoryTotem.blocked = true;
        loadRetried = false;
        loadingSwapped = false;
        loadStarted = false;
        timer.reset();

        step = CrossbowItem.isCharged(xbow) ? Step.PLACE_RAIL : Step.LOAD;
    }

    private void tickSequence() {
        switch (step) {
            case LOAD -> tickLoad();
            case PLACE_RAIL -> tickPlaceRail();
            case PLACE_CART -> tickPlaceCart();
            case IGNITE -> tickIgnite();
            case FIRE -> tickFire();
            case RESTORE -> tickRestore();
        }
    }

    private void tickLoad() {
        ItemStack held = mc.player.getMainHandItem();

        if (!loadingSwapped) {
            PacketUtils.setSelectedSlot(xbowSlot);
            mc.options.keyUse.setDown(true);
            loadingSwapped = true;
            timer.reset();
            return;
        }

        if (!loadStarted) {
            if (!timer.delay(50f)) return;
            ((IMinecraftAccessor) mc).invokeStartUseItem();
            loadStarted = true;
            timer.reset();
            return;
        }

        if (CrossbowItem.isCharged(held) && !mc.player.isUsingItem()) {
            mc.options.keyUse.setDown(false);
            loadStarted = false;
            loadingSwapped = false;
            timer.reset();
            step = Step.PLACE_RAIL;
            return;
        }

        if (mc.player.isUsingItem() && mc.player.getUseItemRemainingTicks() <= 0) {
            mc.gameMode.releaseUsingItem(mc.player);
            return;
        }

        if (timer.delay(4000f)) {
            abortSequence();
        }
    }

    private void tickPlaceRail() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (mc.level.getBlockState(railPos).getBlock() == net.minecraft.world.level.block.Blocks.RAIL) {
            timer.reset();
            step = Step.PLACE_CART;
            return;
        }
        if (!aimReady(Vec3.atCenterOf(supportPos).add(0, 0.5, 0))) return;
        PacketUtils.setSelectedSlot(railSlot);
        PacketUtils.placeBlock(new BlockHitResult(
                Vec3.atCenterOf(supportPos).add(0, 0.5, 0), Direction.UP, supportPos, false));
        timer.reset();
        step = Step.PLACE_CART;
    }

    private void tickPlaceCart() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (findCartEntity() != null) {
            timer.reset();
            step = Step.IGNITE;
            return;
        }
        if (!aimReady(Vec3.atCenterOf(railPos).add(0, 0.3, 0))) return;
        PacketUtils.setSelectedSlot(cartSlot);
        PacketUtils.sendUseItemOn(new BlockHitResult(
                Vec3.atCenterOf(railPos), Direction.UP, railPos, false), InteractionHand.MAIN_HAND);
        timer.reset();
        step = Step.IGNITE;
    }

    private void tickIgnite() {
        if (firePos == null) {
            if (timer.delay(delay.getValue().floatValue() * 50f)) {
                timer.reset();
                step = Step.FIRE;
            }
            return;
        }
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (mc.level.getBlockState(firePos.above()).getBlock() instanceof net.minecraft.world.level.block.FireBlock) {
            timer.reset();
            step = Step.FIRE;
            return;
        }
        if (!aimReady(Vec3.atCenterOf(firePos).add(0, 0.5, 0))) return;
        PacketUtils.setSelectedSlot(fnSlot);
        PacketUtils.placeBlock(new BlockHitResult(
                Vec3.atCenterOf(firePos).add(0, 0.5, 0), Direction.UP, firePos, false));
        timer.reset();
        step = Step.FIRE;
    }

    private void tickFire() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;

        ItemStack xbow = mc.player.getInventory().getItem(xbowSlot);
        if (!CrossbowItem.isCharged(xbow)) {
            if (autoLoad.getValue() && !loadRetried) {
                loadRetried = true;
                loadingSwapped = false;
                loadStarted = false;
                timer.reset();
                step = Step.LOAD;
                return;
            }
            abortSequence();
            return;
        }

        PacketUtils.setSelectedSlot(xbowSlot);
        // The shot is never silently aimed: the arrow flies where you look.
        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        timer.reset();
        step = Step.RESTORE;
    }

    private void tickRestore() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (mc.player.isUsingItem()) {
            mc.gameMode.releaseUsingItem(mc.player);
        }
        mc.options.keyUse.setDown(false);
        if (swapBack.getValue() && originalSlot != -1) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        resetSequence();
    }

    private void abortSequence() {
        mc.options.keyUse.setDown(false);
        if (mc.player != null && mc.gameMode != null && mc.player.isUsingItem()) {
            mc.gameMode.releaseUsingItem(mc.player);
        }
        RotationHandler.clearSilent();
        rotationEngine.reset();
        if (step != Step.IDLE && swapBack.getValue() && originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        resetSequence();
    }

    private void resetSequence() {
        step = Step.IDLE;
        originalSlot = -1;
        xbowSlot = -1;
        railSlot = -1;
        cartSlot = -1;
        fnSlot = -1;
        supportPos = null;
        railPos = null;
        firePos = null;
        loadingSwapped = false;
        loadStarted = false;
        loadRetried = false;
        RotationHandler.clearSilent();
        rotationEngine.reset();
        AutoInventoryTotem.blocked = false;
    }

    // ===================================================================
    //  Aiming (SafeAnchor-style: Mode drives the rotation engine)
    // ===================================================================

    /**
     * Aims at the given placement spot and reports whether the rotation is on
     * it. SILENT: packet rotations, instant, camera stays free. CAMERA: the
     * real view converges through the engine at the configured speed and this
     * returns false until it has.
     */
    private boolean aimReady(Vec3 point) {
        if (point == null) return true;
        if (mode.getValue() == Mode.SILENT) {
            float[] rots = rotationsTo(point);
            RotationHandler.setSilent(rots[0], rots[1], 10.0f, RotationHandler.PRIORITY_HIGHEST);
            return true;
        }

        float engineSpeed = Mth.clamp((float) (rotationSpeed.getValue() / 36.0 * 9.5), 0.1f, 9.5f);
        rotationEngine
                .setSpeed(engineSpeed)
                .setTolerance(1.0f)
                .setClampStepToRemaining(true)
                .setScaleAxesProportionally(true)
                .setAccelerationMode(AdaptiveRotationEngine.AccelerationMode.CUBIC)
                .setJitterEnabled(false);
        rotationEngine.setWorldTarget(point.x, point.y, point.z);

        int iterations = Math.max(10, Math.round(rotationSpeed.getValue().floatValue() * 6.0f));
        rotationEngine.update(iterations);

        mc.player.setYRot(rotationEngine.getCurrentYaw());
        mc.player.yRotO = rotationEngine.getPreviousYaw();
        mc.player.setXRot(rotationEngine.getCurrentPitch());
        mc.player.xRotO = rotationEngine.getPreviousPitch();
        return rotationEngine.isComplete();
    }

    private float[] rotationsTo(Vec3 aimPoint) {
        Vec3 eyes = mc.player.getEyePosition();
        double dx = aimPoint.x - eyes.x;
        double dy = aimPoint.y - eyes.y;
        double dz = aimPoint.z - eyes.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f);
        float pitch = Mth.clamp((float) -Math.toDegrees(Math.atan2(dy, dist)), -90.0f, 90.0f);
        return new float[]{yaw, pitch};
    }

    // ===================================================================
    //  World queries
    // ===================================================================

    /** The block under the crosshair: no target, no decision — place where you look. */
    private BlockPos findLookedAtSupportBlock() {
        double reach = mc.player.blockInteractionRange() + 0.5;
        Vec3 eyes = mc.player.getEyePosition();
        Vec3 end = eyes.add(mc.player.getLookAngle().scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eyes, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos support = hit.getDirection() == Direction.UP ? hit.getBlockPos() : hit.getBlockPos().below();
        return isValidSupport(support, reach) ? support : null;
    }

    private boolean isValidSupport(BlockPos pos, double reach) {
        if (pos == null || mc.level == null) return false;
        var state = mc.level.getBlockState(pos);
        if (state.isAir() || !state.isFaceSturdy(mc.level, pos, Direction.UP)) return false;
        var above = mc.level.getBlockState(pos.above());
        if (!above.isAir() && !above.canBeReplaced()) return false;
        if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > reach) return false;
        return hasLineOfSight(pos);
    }

    /** Neighbor block to light on fire, between the player and the cart. */
    private BlockPos findFireBlock() {
        if (railPos == null) return null;
        double reach = mc.player.blockInteractionRange() + 0.5;
        Vec3 cartPos = Vec3.atCenterOf(railPos);

        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            for (BlockPos base : new BlockPos[]{supportPos.relative(dir), railPos.relative(dir)}) {
                if (mc.player.blockPosition().equals(base) || mc.player.blockPosition().equals(base.above())) continue;
                var state = mc.level.getBlockState(base);
                if (state.isAir() || !state.isFaceSturdy(mc.level, base, Direction.UP)) continue;
                if (!hasLineOfSight(base)) continue;
                double dist = mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(base));
                if (dist > reach) continue;
                double score = dist + 0.4 * Vec3.atCenterOf(base).distanceTo(cartPos);
                if (score < bestScore) {
                    bestScore = score;
                    best = base;
                }
            }
        }
        return best;
    }

    private boolean hasLineOfSight(BlockPos pos) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 target = Vec3.atCenterOf(pos).add(0, 0.5, 0);
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }

    private AbstractMinecart findCartEntity() {
        if (railPos == null || mc.level == null) return null;
        for (Entity entity : mc.level.getEntities(null, new AABB(railPos).inflate(1.5, 1.5, 1.5))) {
            if (entity instanceof AbstractMinecart cart && cart.isAlive()) {
                return cart;
            }
        }
        return null;
    }

    private int findItemSlot(Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(item)) {
                return i;
            }
        }
        return -1;
    }
}
