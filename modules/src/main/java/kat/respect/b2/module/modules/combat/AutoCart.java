package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.SmoothRotation;
import kat.respect.b2.util.TrajectoryLaunchUtils;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class AutoCart extends Module {

    public enum AimMode { CAMERA, SILENT }

    public enum Trigger { USE_KEY, HOLD_KEY }

    private enum Step {
        IDLE, AIM, CHARGE, RELEASE, WAIT_RAIL, PLACE_RAIL, WAIT_CART, PLACE_CART, RESTORE
    }

    private final EnumSetting<AimMode> aimMode = new EnumSetting<>("Aim Mode",
            "CAMERA = rotates the real view, the arrow goes where it aims. SILENT = packet rotations only.", AimMode.CAMERA);
    private final EnumSetting<Trigger> trigger = new EnumSetting<>("Trigger",
            "USE_KEY = auto-runs when you press use with a flame bow. HOLD_KEY = hold a key.", Trigger.USE_KEY);
    private final KeySetting triggerKey = new KeySetting("Trigger Key", "Key held to run the sequence (Trigger: Hold Key).", -1);
    private final BooleanSetting autoAim = new BooleanSetting("Auto Aim", "Aim at the target automatically", true);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", "Degrees per second while aiming (CAMERA mode)", 180.0, 30.0, 360.0, 5.0);
    private final NumberSetting chargeTicks = new NumberSetting("Charge Ticks", "Bow charge for the weak shot", 2.0, 1.0, 6.0, 1.0);
    private final NumberSetting range = new NumberSetting("Range", "Max distance to acquire the target", 8.0, 2.0, 16.0, 0.5);
    private final NumberSetting fov = new NumberSetting("FOV", "Target cone around your crosshair", 90.0, 0.0, 180.0, 1.0);
    private final BooleanSetting prediction = new BooleanSetting("Prediction", "Predict the arrow landing point for the cart", true);
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", "Ticks between actions after the shot", 1.0, 0.0, 5.0, 1.0);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous hotbar slot", true);

    private Step step = Step.IDLE;
    private int stepCounter = 0;
    private int waitTicks = 0;
    private LivingEntity target;
    private int originalSlot = -1;
    private BlockHitResult landingHit;
    private boolean triggerKeyWasDown = false;
    private boolean charging = false;
    private final SmoothRotation smoothRotation = new SmoothRotation();

    public AutoCart() {
        super("AutoCart", "Cart pvp: flame bow weak shot, predicts the arrow landing, places rail + TNT minecart there to explode", Category.COMBAT);
        triggerKey.setVisibility(() -> trigger.getValue() == Trigger.HOLD_KEY);
        rotationSpeed.setVisibility(() -> aimMode.getValue() == AimMode.CAMERA);
        addSettings(aimMode, trigger, triggerKey, autoAim, rotationSpeed, chargeTicks, range, fov, prediction, placeDelay, swapBack);
    }

    @Override
    protected void onEnable() {
        resetSequence();
    }

    @Override
    protected void onDisable() {
        abortSequence();
        resetSequence();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null || mc.screen != null) {
            abortSequence();
            return;
        }

        if (step == Step.IDLE) {
            if (shouldTrigger()) {
                startSequence();
            }
            return;
        }

        if (step == Step.AIM || step == Step.CHARGE) {
            if (target == null || !target.isAlive() || !isHoldingFlameBow()) {
                abortSequence();
                return;
            }
        }

        tickSequence();
    }

    /** Frame-driven camera aim: advances the smooth rotation once per rendered frame. */
    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || step != Step.AIM || aimMode.getValue() != AimMode.CAMERA) return;
        smoothRotation.update();
        smoothRotation.apply();
    }

    private boolean shouldTrigger() {
        switch (trigger.getValue()) {
            case HOLD_KEY -> {
                boolean down = triggerKey.isPressed();
                if (down && !triggerKeyWasDown) {
                    triggerKeyWasDown = true;
                    return true;
                }
                if (!down) triggerKeyWasDown = false;
                return false;
            }
            default -> {
                return mc.options.keyUse.consumeClick() && isHoldingFlameBow();
            }
        }
    }

    private void startSequence() {
        originalSlot = PacketUtils.getSelectedSlot();
        target = findTarget();
        if (target == null) {
            resetSequence();
            return;
        }
        if (autoAim.getValue() && aimMode.getValue() == AimMode.CAMERA) {
            step = Step.AIM;
        } else {
            startCharge();
        }
    }

    private void tickSequence() {
        switch (step) {
            case AIM -> {
                if (++stepCounter > 80) {
                    abortSequence();
                    return;
                }
                Vec3 aimPoint = computeAimPoint(target);
                if (aimMode.getValue() == AimMode.CAMERA) {
                    // Frame-driven camera aim: the Render3DEvent handler advances
                    // the rotation each frame; here we just feed it the target.
                    smoothRotation
                            .setSpeed(rotationSpeed.getValue().floatValue())
                            .setTolerance(1.0f)
                            .setTarget(aimPoint);
                    if (smoothRotation.isDone()) {
                        startCharge();
                        return;
                    }
                } else {
                    float[] rots = rotationsTo(aimPoint);
                    float currentYaw = mc.player.getYRot();
                    float currentPitch = mc.player.getXRot();

                    if (Math.abs(Mth.wrapDegrees(rots[0] - currentYaw)) < 1.0f
                            && Math.abs(rots[1] - currentPitch) < 1.0f) {
                        startCharge();
                        return;
                    }

                    float maxStep = Math.max(1.0f, rotationSpeed.getValue().floatValue() / 20.0f);
                    float nextYaw = currentYaw + Mth.clamp(Mth.wrapDegrees(rots[0] - currentYaw), -maxStep, maxStep);
                    float nextPitch = Mth.clamp(currentPitch + Mth.clamp(rots[1] - currentPitch, -maxStep, maxStep), -90f, 90f);
                    mc.player.setYRot(nextYaw);
                    mc.player.yRotO = nextYaw;
                    mc.player.setXRot(nextPitch);
                    mc.player.xRotO = nextPitch;
                }
            }
            case CHARGE -> {
                stepCounter++;
                if (stepCounter >= chargeTicks.getValue().intValue()) {
                    releaseShot();
                }
            }
            case RELEASE -> {
                mc.gameMode.releaseUsingItem(mc.player);
                mc.options.keyUse.setDown(false);
                RotationHandler.clearSilent();
                charging = false;

                if (prediction.getValue()) {
                    landingHit = predictLanding();
                }
                if (landingHit == null || landingHit.getType() != HitResult.Type.BLOCK) {
                    step = Step.RESTORE;
                    return;
                }
                landingHit = normalizeLandingHit(landingHit);
                if (landingHit == null) {
                    step = Step.RESTORE;
                    return;
                }

                int railSlot = findItemSlot(Items.RAIL);
                int cartSlot = findItemSlot(Items.TNT_MINECART);
                if (railSlot == -1 || cartSlot == -1) {
                    step = Step.RESTORE;
                    return;
                }

                waitTicks = placeDelay.getValue().intValue();
                step = Step.WAIT_RAIL;
            }
            case WAIT_RAIL -> {
                if (--waitTicks <= 0) step = Step.PLACE_RAIL;
            }
            case PLACE_RAIL -> {
                int railSlot = findItemSlot(Items.RAIL);
                if (railSlot != -1) {
                    PacketUtils.setSelectedSlot(railSlot);
                    if (PacketUtils.placeBlock(landingHit)) {
                        waitTicks = placeDelay.getValue().intValue();
                        step = Step.WAIT_CART;
                    } else {
                        // Rotation-place fail-safe: the sent rotation does not
                        // match the landing spot — skip the place and restore.
                        step = Step.RESTORE;
                    }
                } else {
                    step = Step.RESTORE;
                }
            }
            case WAIT_CART -> {
                if (--waitTicks <= 0) step = Step.PLACE_CART;
            }
            case PLACE_CART -> {
                int cartSlot = findItemSlot(Items.TNT_MINECART);
                if (cartSlot != -1) {
                    PacketUtils.setSelectedSlot(cartSlot);
                    if (PacketUtils.sendUseItemOn(new BlockHitResult(
                            Vec3.atCenterOf(landingHit.getBlockPos()), Direction.UP, landingHit.getBlockPos(), false), InteractionHand.MAIN_HAND)) {
                        waitTicks = placeDelay.getValue().intValue();
                        step = Step.RESTORE;
                    } else {
                        // Rotation-place fail-safe — skip the place and restore.
                        step = Step.RESTORE;
                    }
                } else {
                    step = Step.RESTORE;
                }
            }
            case RESTORE -> {
                if (swapBack.getValue() && originalSlot != -1) {
                    PacketUtils.setSelectedSlot(originalSlot);
                }
                resetSequence();
            }
        }
    }

    private void startCharge() {
        step = Step.CHARGE;
        stepCounter = 0;
        charging = true;
        mc.options.keyUse.setDown(true);
        ((IMinecraftAccessor) mc).invokeStartUseItem();
        if (autoAim.getValue() && aimMode.getValue() == AimMode.SILENT) {
            Vec3 aimPoint = computeAimPoint(target);
            float[] rots = rotationsTo(aimPoint);
            RotationHandler.setSilent(rots[0], rots[1], 10.0f, RotationHandler.PRIORITY_HIGHEST);
        }
    }

    private void releaseShot() {
        step = Step.RELEASE;
        charging = false;
    }

    private BlockHitResult predictLanding() {
        Vec3 spawn = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0f);
        float yaw = mc.player.getYRot();
        float pitch = mc.player.getXRot();
        float power = getPowerForTime(stepCounter);

        Vec3 dir = Vec3.directionFromRotation(pitch, yaw);
        Vec3 vel = dir.scale(3.0 * power);
        Vec3 pos = spawn;

        for (int t = 0; t < 400; t++) {
            Vec3 next = pos.add(vel);
            BlockHitResult hit = mc.level.clip(new ClipContext(
                    pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS) {
                return hit;
            }
            pos = next;
            vel = vel.scale(0.99).add(0, -0.05, 0);
        }
        return null;
    }

    private BlockHitResult normalizeLandingHit(BlockHitResult hit) {
        net.minecraft.core.BlockPos ground = hit.getBlockPos();
        if (hit.getDirection() != Direction.UP) {
            net.minecraft.core.BlockPos below = ground.below();
            if (!mc.level.getBlockState(below).isAir() && !mc.level.getBlockState(below).canBeReplaced()) {
                ground = below;
            }
        }
        if (mc.level.getBlockState(ground).isAir() || mc.level.getBlockState(ground).canBeReplaced()) {
            return null;
        }
        return new BlockHitResult(
                Vec3.atCenterOf(ground).add(0, 1.0, 0), Direction.UP, ground, false);
    }

    private float getPowerForTime(int charge) {
        float f = (float) charge / 20.0f;
        f = (f * f + f * 2.0f) / 3.0f;
        return Mth.clamp(f, 0.0f, 1.0f);
    }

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

    private Vec3 computeAimPoint(LivingEntity entity) {
        Vec3 feet = entity.position();
        Vec3 toTarget = feet.subtract(mc.player.position());
        toTarget = new Vec3(toTarget.x, 0, toTarget.z).normalize();
        return feet.add(toTarget.scale(0.6)).add(0, 0.3, 0);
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

    private boolean isHoldingFlameBow() {
        ItemStack stack = mc.player.getMainHandItem();
        if (!stack.is(Items.BOW)) return false;
        var enchants = stack.getEnchantments();
        if (enchants == null) return false;
        for (var entry : enchants.entrySet()) {
            if (entry.getKey().getRegisteredName().toLowerCase().contains("flame")) {
                return true;
            }
        }
        return false;
    }

    private int findItemSlot(net.minecraft.world.item.Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(item)) {
                return i;
            }
        }
        return -1;
    }

    private void abortSequence() {
        if (charging) {
            mc.options.keyUse.setDown(false);
            charging = false;
        }
        RotationHandler.clearSilent();
        if (step != Step.IDLE && swapBack.getValue() && originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        resetSequence();
    }

    private void resetSequence() {
        step = Step.IDLE;
        stepCounter = 0;
        waitTicks = 0;
        target = null;
        originalSlot = -1;
        landingHit = null;
        charging = false;
        smoothRotation.reset();
    }
}
