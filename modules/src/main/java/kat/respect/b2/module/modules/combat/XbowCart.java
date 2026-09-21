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

public final class XbowCart extends Module {

    public enum Mode {
        SILENT, CAMERA
    }

    public enum CartType {
        TNT, NORMAL, CHEST, FURNACE, HOPPER
    }

    private enum Step {
        IDLE, LOAD, PLACE_RAIL, PLACE_CART, IGNITE, FIRE, RESTORE
    }

    private final KeySetting triggerKey = new KeySetting("Trigger", "Hold this key to run the sequence", GLFW.GLFW_KEY_UNKNOWN);
    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "SILENT = packet rotations, camera free. CAMERA = the real view turns to each placement spot", Mode.SILENT);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", "Degrees per second while aiming (CAMERA mode)", 180.0, 30.0, 360.0, 5.0);
    private final BooleanSetting autoLoad = new BooleanSetting("Auto Load", "Charge the crossbow first if it is not loaded", true);
    private final EnumSetting<CartType> cartType = new EnumSetting<>("Cart", "Which minecart to place on the rail", CartType.TNT);
    private final BooleanSetting doubleCart = new BooleanSetting("Double Cart", "Place a second minecart on the same rail for double damage", false);
    private final BooleanSetting ignite = new BooleanSetting("Ignite", "Light a fire between you and the cart so the arrow ignites", true);
    private final NumberSetting delay = new NumberSetting("Delay", "Ticks between sequence actions", 1.0, 0.0, 5.0, 1.0);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous hotbar slot", true);

    private static final int MAX_CART_PLACE_ATTEMPTS = 10;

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
    private int cartPlaceAttempts = 0;
    private BlockPos supportPos = null;
    private BlockPos railPos = null;
    private BlockPos firePos = null;
    private int rotationWaitTicks = 0;

    public XbowCart() {
        super("XbowCart", "Shoots minecarts with a crossbow for huge damage", Category.COMBAT);
        rotationSpeed.setVisibility(() -> mode.getValue() == Mode.CAMERA);
        addSettings(triggerKey, mode, rotationSpeed, autoLoad, cartType, doubleCart, ignite, delay, swapBack);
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

        // Vape-style input claim: prevent user from placing blocks or using items the other way while sequence runs
        if (step != Step.LOAD) {
            mc.options.keyUse.setDown(false);
            mc.options.keyUse.consumeClick();
        }

        tickSequence();
    }

    private void startSequence() {

        supportPos = findLookedAtSupportBlock();
        if (supportPos == null) {
            resetSequence();
            return;
        }
        railPos = supportPos.above();
        firePos = ignite.getValue() ? findFireBlock() : null;

        xbowSlot = findChargedXbowSlot();
        if (xbowSlot == -1) xbowSlot = findItemSlot(Items.CROSSBOW);
        railSlot = findItemSlot(Items.RAIL);
        cartSlot = findItemSlot(cartItem());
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
        cartPlaceAttempts = 0;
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
            rotationWaitTicks = 0;
            step = Step.PLACE_CART;
            return;
        }

        Vec3 targetAim = getPlacementAimPoint(supportPos, Direction.UP);
        aimTowards(targetAim);

        BlockHitResult hit = rayTracePlacement(supportPos, Direction.UP);
        if (hit == null) {
            if (rotationWaitTicks++ < 4) return;
            hit = new BlockHitResult(targetAim, Direction.UP, supportPos, false);
        }
        rotationWaitTicks = 0;

        PacketUtils.setSelectedSlot(railSlot);
        PacketUtils.placeBlock(hit);
        timer.reset();
        step = Step.PLACE_CART;
    }

    private void tickPlaceCart() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        int needed = doubleCart.getValue() ? 2 : 1;
        if (countCartEntities() >= needed) {
            timer.reset();
            rotationWaitTicks = 0;
            step = Step.IGNITE;
            return;
        }

        cartSlot = findItemSlot(cartItem());
        if (cartSlot == -1 || cartPlaceAttempts >= MAX_CART_PLACE_ATTEMPTS) {
            abortSequence();
            return;
        }

        Vec3 targetAim = Vec3.atCenterOf(railPos).add(0, 0.1, 0);
        aimTowards(targetAim);

        BlockHitResult hit = rayTracePlacement(railPos, null);
        if (hit == null) {
            if (rotationWaitTicks++ < 4) return;
            hit = new BlockHitResult(targetAim, Direction.UP, railPos, false);
        }
        rotationWaitTicks = 0;

        PacketUtils.setSelectedSlot(cartSlot);
        PacketUtils.sendUseItemOn(hit, InteractionHand.MAIN_HAND);
        cartPlaceAttempts++;
        timer.reset();
    }

    private void tickIgnite() {
        if (firePos == null) {
            if (timer.delay(delay.getValue().floatValue() * 50f)) {
                timer.reset();
                rotationWaitTicks = 0;
                step = Step.FIRE;
            }
            return;
        }
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (mc.level.getBlockState(firePos.above()).getBlock() instanceof net.minecraft.world.level.block.FireBlock) {
            timer.reset();
            rotationWaitTicks = 0;
            step = Step.FIRE;
            return;
        }

        Vec3 targetAim = getPlacementAimPoint(firePos, Direction.UP);
        aimTowards(targetAim);

        BlockHitResult hit = rayTracePlacement(firePos, Direction.UP);
        if (hit == null) {
            if (rotationWaitTicks++ < 4) return;
            hit = new BlockHitResult(targetAim, Direction.UP, firePos, false);
        }
        rotationWaitTicks = 0;

        PacketUtils.setSelectedSlot(fnSlot);
        PacketUtils.placeBlock(hit);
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
        if (mode.getValue() == Mode.SILENT) {

            Vec3 aimPoint = cartAimPoint();
            if (aimPoint != null) {
                float[] rots = rotationsTo(aimPoint);
                PacketUtils.sendRotation(rots[0], rots[1], mc.player.onGround());
            }
        } else {

            if (!aimReady(cartAimPoint())) return;
        }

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
        cartPlaceAttempts = 0;
        supportPos = null;
        railPos = null;
        firePos = null;
        loadingSwapped = false;
        loadStarted = false;
        loadRetried = false;
        RotationHandler.clearSilent();
        rotationEngine.reset();
        AutoInventoryTotem.blocked = false;
        rotationWaitTicks = 0;
    }

    private Vec3 getPlacementAimPoint(BlockPos pos, Direction face) {
        Vec3 center = Vec3.atCenterOf(pos);
        if (face == null) return center;
        return center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
    }

    private BlockHitResult rayTracePlacement(BlockPos targetPos, Direction expectedFace) {
        if (mc.player == null || mc.level == null || targetPos == null) return null;

        Vec3 eyes = mc.player.getEyePosition();
        Vec3 lookVec;
        if (mode.getValue() == Mode.SILENT && RotationHandler.isSilentActive()) {
            float yaw = RotationHandler.getSilentYaw();
            float pitch = RotationHandler.getSilentPitch();
            float f = -Mth.cos(-pitch * Mth.DEG_TO_RAD);
            float f1 = Mth.sin(-pitch * Mth.DEG_TO_RAD);
            float f2 = -Mth.sin(-yaw * Mth.DEG_TO_RAD);
            float f3 = Mth.cos(-yaw * Mth.DEG_TO_RAD);
            lookVec = new Vec3(f2 * f, f1, f3 * f);
        } else {
            lookVec = mc.player.getLookAngle();
        }

        double reach = mc.player.blockInteractionRange() + 0.5;
        Vec3 end = eyes.add(lookVec.scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        if (hit.getType() != HitResult.Type.BLOCK) return null;
        if (!hit.getBlockPos().equals(targetPos)) return null;
        if (expectedFace != null && hit.getDirection() != expectedFace) return null;

        return hit;
    }

    private void aimTowards(Vec3 point) {
        if (point == null) return;
        if (mode.getValue() == Mode.SILENT) {
            float[] rots = rotationsTo(point);
            RotationHandler.setSilent(rots[0], rots[1], 15.0f, RotationHandler.PRIORITY_HIGHEST);
            return;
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
    }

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

    private int countCartEntities() {
        if (railPos == null || mc.level == null) return 0;
        int count = 0;
        for (Entity entity : mc.level.getEntities(null, new AABB(railPos).inflate(1.5, 1.5, 1.5))) {
            if (entity instanceof AbstractMinecart cart && cart.isAlive()) {
                count++;
            }
        }
        return count;
    }

    private Item cartItem() {
        return switch (cartType.getValue()) {
            case TNT -> Items.TNT_MINECART;
            case NORMAL -> Items.MINECART;
            case CHEST -> Items.CHEST_MINECART;
            case FURNACE -> Items.FURNACE_MINECART;
            case HOPPER -> Items.HOPPER_MINECART;
        };
    }

    private int findChargedXbowSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(Items.CROSSBOW) && CrossbowItem.isCharged(stack)) {
                return i;
            }
        }
        return -1;
    }

    private Vec3 cartAimPoint() {
        if (railPos != null && mc.level != null) {
            for (Entity entity : mc.level.getEntities(null, new AABB(railPos).inflate(1.5, 1.5, 1.5))) {
                if (entity instanceof AbstractMinecart cart && cart.isAlive()) {
                    return cart.position().add(0, 0.4, 0);
                }
            }
            return Vec3.atCenterOf(railPos).add(0, 0.4, 0);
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
