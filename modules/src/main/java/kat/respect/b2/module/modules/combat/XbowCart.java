package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.ChatUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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
 * Xbow cart ("expo"): silent-rotation macro that places a rail + TNT minecart
 * next to the target, lights a fire between the player and the cart, then
 * fires a charged crossbow through it. The arrow passes through the fire,
 * ignites, and hits the cart — a flaming arrow detonates a TNT minecart with
 * an explosion scaled by the arrow's velocity, and a crossbow always fires at
 * max velocity.
 */
public final class XbowCart extends Module {

    private enum Step {
        IDLE, LOAD, PLACE_RAIL, PLACE_CART, IGNITE, FIRE, RESTORE
    }

    private final KeySetting triggerKey = new KeySetting("Trigger", "Hold this key to run the sequence", GLFW.GLFW_KEY_UNKNOWN);
    private final NumberSetting range = new NumberSetting("Range", "Max distance to acquire the target", 8.0, 2.0, 16.0, 0.5);
    private final NumberSetting fov = new NumberSetting("FOV", "Target cone around your crosshair", 90.0, 0.0, 180.0, 1.0);
    private final BooleanSetting autoAim = new BooleanSetting("Auto Aim", "Silent rotations toward each step target", true);
    private final BooleanSetting autoLoad = new BooleanSetting("Auto Load", "Charge the crossbow first if it is not loaded", true);
    private final BooleanSetting ignite = new BooleanSetting("Ignite", "Light a fire between you and the cart so the arrow ignites", true);
    private final NumberSetting delay = new NumberSetting("Delay", "Ticks between sequence actions", 1.0, 0.0, 5.0, 1.0);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous hotbar slot", true);
    private final BooleanSetting notifications = new BooleanSetting("Notifications", "Chat feedback when the sequence fails", true);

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
        super("XbowCart", "Crossbow cart: places rail + TNT minecart near the target, ignites it and fires a charged crossbow through fire", Category.COMBAT);
        addSettings(triggerKey, range, fov, autoAim, autoLoad, ignite, delay, swapBack, notifications);
    }

    @Override
    protected void onEnable() {
        resetSequence();
    }

    @Override
    protected void onDisable() {
        abortSequence(false);
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null) {
            if (step != Step.IDLE) abortSequence(false);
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
        LivingEntity target = findTarget();
        if (target == null) {
            notify("No target found in range/FOV");
            resetSequence();
            return;
        }

        xbowSlot = findItemSlot(Items.CROSSBOW);
        railSlot = findItemSlot(Items.RAIL);
        cartSlot = findItemSlot(Items.TNT_MINECART);
        fnSlot = ignite.getValue() ? findItemSlot(Items.FLINT_AND_STEEL) : -1;

        if (xbowSlot == -1 || railSlot == -1 || cartSlot == -1) {
            notify("Missing crossbow/rail/TNT minecart in hotbar");
            resetSequence();
            return;
        }
        if (ignite.getValue() && fnSlot == -1) {
            notify("Missing flint and steel in hotbar");
            resetSequence();
            return;
        }

        ItemStack xbow = mc.player.getInventory().getItem(xbowSlot);
        if (!CrossbowItem.isCharged(xbow)) {
            if (!autoLoad.getValue()) {
                notify("Crossbow not loaded (enable Auto Load)");
                resetSequence();
                return;
            }
            if (mc.player.getProjectile(xbow).isEmpty()) {
                notify("No arrows for the crossbow");
                resetSequence();
                return;
            }
        }

        supportPos = findSupportBlock(target);
        if (supportPos == null) {
            notify("No valid placement spot near target");
            resetSequence();
            return;
        }
        railPos = supportPos.above();
        firePos = ignite.getValue() ? findFireBlock() : null;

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
            abortSequence(true);
            notify("Crossbow load timed out");
        }
    }

    private void tickPlaceRail() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (mc.level.getBlockState(railPos).getBlock() == net.minecraft.world.level.block.Blocks.RAIL) {
            timer.reset();
            step = Step.PLACE_CART;
            return;
        }
        PacketUtils.setSelectedSlot(railSlot);
        aimAt(Vec3.atCenterOf(supportPos).add(0, 0.5, 0));
        BlockHitResult hit = new BlockHitResult(
                Vec3.atCenterOf(supportPos).add(0, 0.5, 0), Direction.UP, supportPos, false);
        PacketUtils.placeBlock(hit);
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
        PacketUtils.setSelectedSlot(cartSlot);
        aimAt(Vec3.atCenterOf(railPos).add(0, 0.3, 0));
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
        PacketUtils.setSelectedSlot(fnSlot);
        aimAt(Vec3.atCenterOf(firePos).add(0, 0.5, 0));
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
            abortSequence(true);
            notify("Crossbow is not loaded");
            return;
        }

        PacketUtils.setSelectedSlot(xbowSlot);
        aimAt(findCartAimPoint());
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

    private void abortSequence(boolean silent) {
        mc.options.keyUse.setDown(false);
        if (mc.player != null && mc.gameMode != null && mc.player.isUsingItem()) {
            mc.gameMode.releaseUsingItem(mc.player);
        }
        RotationHandler.clearSilent();
        if (step != Step.IDLE && swapBack.getValue() && originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        if (!silent) {
            notify("Sequence aborted");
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
        AutoInventoryTotem.blocked = false;
    }

    // ===================================================================
    //  Aiming
    // ===================================================================

    private void aimAt(Vec3 point) {
        if (!autoAim.getValue() || point == null) return;
        float[] rots = rotationsTo(point);
        RotationHandler.setSilent(rots[0], rots[1], 10.0f, RotationHandler.PRIORITY_HIGHEST);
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

    private LivingEntity findTarget() {
        double rangeD = range.getValue();
        double fovD = fov.getValue();
        Vec3 eyes = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle();

        LivingEntity best = null;
        double bestAngle = Double.MAX_VALUE;

        for (Entity entity : mc.level.getEntities(null, mc.player.getBoundingBox().inflate(rangeD))) {
            if (!(entity instanceof Player living) || !living.isAlive()) continue;
            if (living == mc.player || living == mc.getCameraEntity()) continue;
            if (living.isCreative() || living.isSpectator()) continue;
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(living.getGameProfile().name())) continue;
            if (mc.player.distanceTo(living) > rangeD) continue;
            if (!mc.player.hasLineOfSight(living)) continue;

            Vec3 dir = living.getBoundingBox().getCenter().subtract(eyes).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(dir), -1.0, 1.0)));
            if (fovD > 0 && angle > fovD) continue;

            if (angle < bestAngle) {
                bestAngle = angle;
                best = living;
            }
        }
        return best;
    }

    /** Solid block to place the rail on: under the target's feet, then nearby. */
    private BlockPos findSupportBlock(LivingEntity target) {
        BlockPos feet = target.blockPosition();
        double reach = mc.player.blockInteractionRange() + 0.5;

        BlockPos[] candidates = new BlockPos[]{
                feet, feet.below(),
                feet.north(), feet.south(), feet.east(), feet.west(),
                feet.north().below(), feet.south().below(), feet.east().below(), feet.west().below()
        };

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : candidates) {
            if (!isValidSupport(pos, reach)) continue;
            double dist = mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos));
            if (dist < bestDist) {
                bestDist = dist;
                best = pos;
            }
        }
        return best;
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

    private Vec3 findCartAimPoint() {
        AbstractMinecart cart = findCartEntity();
        if (cart != null) return cart.position().add(0, 0.3, 0);
        return Vec3.atCenterOf(railPos).add(0, 0.3, 0);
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

    private void notify(String message) {
        if (notifications.getValue()) {
            ChatUtils.info(message);
        }
    }
}
