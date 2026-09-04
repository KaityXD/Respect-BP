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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * AutoCart ("our own"): flame-bow cart pvp. Places a rail + TNT minecart, then
 * draws the bow for {@code Charge Ticks} and releases a flaming arrow into the
 * cart — the arrow ignites the TNT cart and it blows up.
 *
 * Placement is never "AI": with Auto Aim ON the spot is picked next to the
 * locked target and every action is silent-aimed. With Auto Aim OFF no target
 * is scanned and no spot is chosen — the rail goes on the block under your
 * crosshair and you aim the shot yourself. The module only automates the
 * placement and the draw/release.
 */
public final class AutoCart extends Module {

    private enum Step {
        IDLE, PLACE_RAIL, PLACE_CART, CHARGE, RELEASE, RESTORE
    }

    private final KeySetting triggerKey = new KeySetting("Trigger", "Hold this key to run the sequence", GLFW.GLFW_KEY_UNKNOWN);
    private final NumberSetting range = new NumberSetting("Range", "Max distance to acquire the target (Auto Aim)", 8.0, 2.0, 16.0, 0.5);
    private final NumberSetting fov = new NumberSetting("FOV", "Target cone around your crosshair (Auto Aim)", 90.0, 0.0, 180.0, 1.0);
    private final BooleanSetting autoAim = new BooleanSetting("Auto Aim",
            "ON: lock a target and place + shoot at it. OFF: place where you look, aim the shot yourself", true);
    private final NumberSetting chargeTicks = new NumberSetting("Charge Ticks", "Bow charge for the shot (low = short flat shot)", 2.0, 1.0, 6.0, 1.0);
    private final NumberSetting delay = new NumberSetting("Delay", "Ticks between sequence actions", 1.0, 0.0, 5.0, 1.0);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous hotbar slot", true);

    private Step step = Step.IDLE;
    private final TimerUtil timer = new TimerUtil();
    private boolean triggerWasDown = false;
    private boolean charging = false;

    private int originalSlot = -1;
    private int bowSlot = -1;
    private int railSlot = -1;
    private int cartSlot = -1;
    private BlockPos supportPos = null;
    private BlockPos railPos = null;

    public AutoCart() {
        super("AutoCart", "Automates TNT minecart combat deployment and flame-bow detonation using silent rotation targeting and tick-synchronized item interaction packets", Category.COMBAT);
        addSettings(triggerKey, range, fov, autoAim, chargeTicks, delay, swapBack);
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
        if (autoAim.getValue()) {
            LivingEntity target = findTarget();
            if (target == null) {
                resetSequence();
                return;
            }
            supportPos = findSupportBlock(target);
        } else {
            // Manual: the rail goes exactly where the player is looking.
            supportPos = findLookedAtSupportBlock();
            if (supportPos == null) {
                resetSequence();
                return;
            }
        }
        if (supportPos == null) {
            resetSequence();
            return;
        }
        railPos = supportPos.above();

        bowSlot = findFlameBowSlot();
        railSlot = findItemSlot(Items.RAIL);
        cartSlot = findItemSlot(Items.TNT_MINECART);

        if (bowSlot == -1) {
            resetSequence();
            return;
        }
        if (railSlot == -1 || cartSlot == -1) {
            resetSequence();
            return;
        }
        if (mc.player.getProjectile(mc.player.getInventory().getItem(bowSlot)).isEmpty()) {
            resetSequence();
            return;
        }

        originalSlot = PacketUtils.getSelectedSlot();
        AutoInventoryTotem.blocked = true;
        timer.reset();
        step = Step.PLACE_RAIL;
    }

    private void tickSequence() {
        switch (step) {
            case PLACE_RAIL -> tickPlaceRail();
            case PLACE_CART -> tickPlaceCart();
            case CHARGE -> tickCharge();
            case RELEASE -> tickRelease();
            case RESTORE -> tickRestore();
        }
    }

    private void tickPlaceRail() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (mc.level.getBlockState(railPos).getBlock() == Blocks.RAIL) {
            timer.reset();
            step = Step.PLACE_CART;
            return;
        }
        PacketUtils.setSelectedSlot(railSlot);
        aimAt(Vec3.atCenterOf(supportPos).add(0, 0.5, 0));
        PacketUtils.placeBlock(new BlockHitResult(
                Vec3.atCenterOf(supportPos).add(0, 0.5, 0), Direction.UP, supportPos, false));
        timer.reset();
        step = Step.PLACE_CART;
    }

    private void tickPlaceCart() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;
        if (findCartEntity() != null) {
            timer.reset();
            step = Step.CHARGE;
            return;
        }
        PacketUtils.setSelectedSlot(cartSlot);
        aimAt(Vec3.atCenterOf(railPos).add(0, 0.3, 0));
        PacketUtils.sendUseItemOn(new BlockHitResult(
                Vec3.atCenterOf(railPos), Direction.UP, railPos, false), InteractionHand.MAIN_HAND);
        timer.reset();
        step = Step.CHARGE;
    }

    private void tickCharge() {
        if (!charging) {
            PacketUtils.setSelectedSlot(bowSlot);
            mc.options.keyUse.setDown(true);
            ((IMinecraftAccessor) mc).invokeStartUseItem();
            charging = true;
            timer.reset();
            return;
        }

        if (timer.delay(chargeTicks.getValue().floatValue() * 50f)) {
            timer.reset();
            step = Step.RELEASE;
        }
    }

    private void tickRelease() {
        if (!timer.delay(delay.getValue().floatValue() * 50f)) return;

        // Aim first, then release in the same tick: the move packet carries the
        // silent rotation and the release packet is processed right after it.
        aimAt(findCartAimPoint());
        mc.gameMode.releaseUsingItem(mc.player);
        mc.options.keyUse.setDown(false);
        RotationHandler.clearSilent();
        charging = false;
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
        charging = false;
        if (step != Step.IDLE && swapBack.getValue() && originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        resetSequence();
    }

    private void resetSequence() {
        step = Step.IDLE;
        originalSlot = -1;
        bowSlot = -1;
        railSlot = -1;
        cartSlot = -1;
        supportPos = null;
        railPos = null;
        charging = false;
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

    /** Any hotbar slot holding a bow with the Flame enchantment. */
    private int findFlameBowSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.is(Items.BOW)) continue;
            var enchants = stack.getEnchantments();
            if (enchants == null) continue;
            for (var entry : enchants.entrySet()) {
                if (entry.getKey().getRegisteredName().toLowerCase().contains("flame")) {
                    return i;
                }
            }
        }
        return -1;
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
