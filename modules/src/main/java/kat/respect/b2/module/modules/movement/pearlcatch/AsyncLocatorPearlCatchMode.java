package kat.respect.b2.module.modules.movement.pearlcatch;

import kat.respect.b2.module.modules.movement.PearlCatch;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.ItemUseUtil;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Async Locator Pearl Catch Mode.
 * Reverse-engineered from async-locator-1.0.3 (HitsOnly engine).
 * 
 * Implements continuous fractional-tick trajectory forward-projection with:
 * - Real-time ping latency compensation (ping in ms / 50.0)
 * - 100-step analytical root-finding intercept solver
 * - Wind charge collision offset (-0.2 Y)
 * - Exact Minecraft mouse sensitivity step (GCD) quantization
 * - Instant silent angle dispatch
 */
public class AsyncLocatorPearlCatchMode {

    public enum State {
        IDLE,
        PREPARE_PEARL,
        THROW_PEARL,
        SWAP_WIND_CHARGE,
        AIM_AND_INTERCEPT,
        SWITCH_BACK
    }

    private static final Minecraft mc = Minecraft.getInstance();
    private static final float ANGLE_TOLERANCE_DEGREES = 4.0F;
    private static final int MAX_TRACKING_TICKS = 60;
    private static final double WIND_CHARGE_SPEED = 1.5;
    private static final double PEARL_DRAG = 0.99;
    private static final double PEARL_GRAVITY = 0.03;
    private static final double PLAYER_DRAG = 0.98;
    private static final double PLAYER_GRAVITY = 0.08;

    private final PearlCatch parent;

    private State state = State.IDLE;
    private int tickCounter = 0;
    private int pearlThrowTick = -1;
    private int swapRootSlot = -1;

    private Vec3 pearlThrowPos = Vec3.ZERO;
    private Vec3 pearlThrowVel = Vec3.ZERO;

    private float targetYaw = 0.0F;
    private float targetPitch = 0.0F;
    private float currentSilentYaw = 0.0F;
    private float currentSilentPitch = 0.0F;
    private boolean hasAimTarget = false;
    private int alignedTicks = 0;

    public AsyncLocatorPearlCatchMode(PearlCatch parent) {
        this.parent = parent;
    }

    public boolean isIdle() {
        return state == State.IDLE;
    }

    public void startAsyncSequence() {
        if (state != State.IDLE) return;
        if (mc.player == null || mc.level == null) return;
        if (hasPearlCatchCooldown()) return;

        int pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);
        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (pearlSlot == -1 || windChargeSlot == -1) return;

        swapRootSlot = PacketUtils.getSelectedSlot();
        state = State.PREPARE_PEARL;
        tickCounter = 0;
        alignedTicks = 0;
        hasAimTarget = false;
    }

    public void handleTick() {
        if (state == State.IDLE || mc.player == null || mc.level == null) return;

        if (mc.screen != null) {
            resetState(true);
            return;
        }

        tickCounter++;
        if (tickCounter > MAX_TRACKING_TICKS && state == State.AIM_AND_INTERCEPT) {
            resetState(true);
        }
    }

    public void onMotionPre() {
        if (mc.player == null || mc.level == null) return;

        switch (state) {
            case PREPARE_PEARL -> {
                int pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);
                if (pearlSlot == -1) {
                    resetState(false);
                    return;
                }
                PacketUtils.setSelectedSlot(pearlSlot);
                state = State.THROW_PEARL;
            }
            case THROW_PEARL -> {
                if (mc.player.getMainHandItem().getItem() != Items.ENDER_PEARL) {
                    resetState(false);
                    return;
                }

                // Record exact throw position and initial velocity
                Vec3 playerVel = mc.player.getDeltaMovement();
                Vec3 lookVec = getRotationVector(mc.player.getYRot(), mc.player.getXRot());
                pearlThrowPos = mc.player.getEyePosition();
                pearlThrowVel = lookVec.scale(1.5).add(mc.player.onGround() ? new Vec3(playerVel.x, 0.0, playerVel.z) : playerVel);
                pearlThrowTick = mc.player.tickCount;

                ItemUseUtil.useItemInAir();

                state = State.SWAP_WIND_CHARGE;
            }
            case SWAP_WIND_CHARGE -> {
                int windSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
                if (windSlot == -1) {
                    resetState(true);
                    return;
                }
                PacketUtils.setSelectedSlot(windSlot);
                alignedTicks = 0;
                hasAimTarget = false;
                state = State.AIM_AND_INTERCEPT;
            }
            case AIM_AND_INTERCEPT -> {
                if (mc.player.getMainHandItem().getItem() != Items.WIND_CHARGE) {
                    resetState(true);
                    return;
                }

                if (calculateAsyncIntercept()) {
                    applyQuantizedSilentRotation();

                    float yawDiff = Math.abs(Mth.wrapDegrees(currentSilentYaw - targetYaw));
                    float pitchDiff = Math.abs(currentSilentPitch - targetPitch);

                    if (yawDiff <= ANGLE_TOLERANCE_DEGREES && pitchDiff <= ANGLE_TOLERANCE_DEGREES) {
                        alignedTicks++;
                        if (alignedTicks >= 1) {
                            // Execute throw
                            ItemUseUtil.useItemInAir();

                            if (parent.getSwitchBack().getValue() && swapRootSlot != -1) {
                                state = State.SWITCH_BACK;
                            } else {
                                resetState(false);
                            }
                        }
                    } else {
                        alignedTicks = 0;
                    }
                } else {
                    alignedTicks = 0;
                }
            }
            case SWITCH_BACK -> {
                if (swapRootSlot != -1) {
                    PacketUtils.setSelectedSlot(swapRootSlot);
                }
                resetState(false);
            }
            default -> {}
        }
    }

    /**
     * Solves the continuous ping-compensated trajectory intersection.
     */
    private boolean calculateAsyncIntercept() {
        if (pearlThrowTick < 0 || mc.player == null) return false;

        double pingTicks = getPlayerPingTicks();

        // 1. Forward-project player movement over ping duration
        Vec3 playerVel = mc.player.getDeltaMovement();
        double vertVel = playerVel.y;
        if (!mc.player.isFallFlying()) {
            int fullTicks = (int) pingTicks;
            for (int i = 0; i < fullTicks; i++) {
                vertVel = (vertVel - PLAYER_GRAVITY) * PLAYER_DRAG;
            }
            double rem = pingTicks - fullTicks;
            if (rem > 0.0) {
                vertVel += ((vertVel - PLAYER_GRAVITY) * PLAYER_DRAG - vertVel) * rem;
            }
        }

        Vec3 futurePlayerVel = new Vec3(playerVel.x, mc.player.onGround() ? 0.0 : vertVel, playerVel.z);
        Vec3 futurePlayerEye = mc.player.getEyePosition().add(playerVel.scale(pingTicks));

        // 2. Forward-project pearl trajectory over elapsed ticks + ping
        double totalPearlAge = Math.max(0.0, (double)(mc.player.tickCount - pearlThrowTick) + pingTicks);
        Vec3 curPearlPos = pearlThrowPos;
        Vec3 curPearlVel = pearlThrowVel;
        int fullPearlTicks = (int) totalPearlAge;
        for (int i = 0; i < fullPearlTicks; i++) {
            curPearlVel = new Vec3(curPearlVel.x, curPearlVel.y - PEARL_GRAVITY, curPearlVel.z).scale(PEARL_DRAG);
            curPearlPos = curPearlPos.add(curPearlVel);
        }
        double remPearl = totalPearlAge - fullPearlTicks;
        if (remPearl > 0.0) {
            Vec3 nextPearlVel = new Vec3(curPearlVel.x, curPearlVel.y - PEARL_GRAVITY, curPearlVel.z).scale(PEARL_DRAG);
            curPearlPos = curPearlPos.add(nextPearlVel.scale(remPearl));
        }

        // 3. Solve for continuous intercept distance root
        double interceptTime = solveRootInterceptTime(futurePlayerEye, futurePlayerVel, curPearlPos, curPearlVel);
        if (interceptTime <= 0.0) {
            return false;
        }

        // 4. Compute target intercept position (accounting for -0.2 Y hitbox center of wind charge)
        Vec3 interceptPearlPos = projectFuturePosition(curPearlPos, curPearlVel, interceptTime);
        Vec3 targetPoint = new Vec3(interceptPearlPos.x, interceptPearlPos.y - 0.2, interceptPearlPos.z);

        Vec3 aimVector = targetPoint.subtract(futurePlayerEye).subtract(futurePlayerVel.scale(interceptTime));
        if (aimVector.lengthSqr() < 1.0E-6) {
            return false;
        }

        float[] rots = RotationUtil.getRotationsTo(Vec3.ZERO, aimVector);
        targetYaw = rots[0];
        targetPitch = Mth.clamp(rots[1], -90.0F, 90.0F);
        hasAimTarget = true;
        return true;
    }

    /**
     * 100-step iterative secant root solver for wind charge vs pearl intercept.
     */
    private double solveRootInterceptTime(Vec3 eyePos, Vec3 eyeVel, Vec3 pearlPos, Vec3 pearlVel) {
        Vec3 pPos = pearlPos;
        Vec3 pVel = pearlVel;
        double prevDist = pearlPos.subtract(eyePos).length();

        for (int i = 1; i <= 100; i++) {
            pVel = new Vec3(pVel.x, pVel.y - PEARL_GRAVITY, pVel.z).scale(PEARL_DRAG);
            pPos = pPos.add(pVel);

            double windTravelDist = WIND_CHARGE_SPEED * Math.max(0.0, (double) i - 1.0);
            double distDelta = pPos.subtract(eyePos).subtract(eyeVel.scale(i)).length() - windTravelDist;

            if (distDelta <= 0.0) {
                double diff = prevDist - distDelta;
                double frac = diff <= 1.0E-9 ? 0.0 : prevDist / diff;
                return (double)(i - 1) + frac;
            }
            prevDist = distDelta;
        }

        return 0.0;
    }

    private Vec3 projectFuturePosition(Vec3 startPos, Vec3 startVel, double ticks) {
        int n = (int) Math.floor(ticks);
        Vec3 pos = startPos;
        Vec3 vel = startVel;
        for (int i = 0; i < n; i++) {
            vel = new Vec3(vel.x, vel.y - PEARL_GRAVITY, vel.z).scale(PEARL_DRAG);
            pos = pos.add(vel);
        }
        double rem = ticks - n;
        if (rem > 0.0) {
            vel = new Vec3(vel.x, vel.y - PEARL_GRAVITY, vel.z).scale(PEARL_DRAG);
            pos = pos.add(vel.scale(rem));
        }
        return pos;
    }

    /**
     * Smooths and quantizes angles using Minecraft's mouse sensitivity GCD.
     */
    private void applyQuantizedSilentRotation() {
        if (!hasAimTarget || mc.player == null) return;

        float gcd = getMouseSensitivityStep();
        int maxStepsPerTick = Math.max(1, (int)(60.0F / gcd));

        float startYaw = (currentSilentYaw != 0.0F) ? currentSilentYaw : mc.player.getYRot();
        float startPitch = (currentSilentPitch != 0.0F) ? currentSilentPitch : mc.player.getXRot();

        float yawDelta = Mth.wrapDegrees(targetYaw - startYaw);
        int stepsYaw = Math.round(yawDelta / gcd);
        stepsYaw = Mth.clamp(stepsYaw, -maxStepsPerTick, maxStepsPerTick);
        currentSilentYaw = startYaw + (float) stepsYaw * gcd;

        float pitchDelta = targetPitch - startPitch;
        int stepsPitch = Math.round(pitchDelta / gcd);
        stepsPitch = Mth.clamp(stepsPitch, -maxStepsPerTick, maxStepsPerTick);
        currentSilentPitch = Mth.clamp(startPitch + (float) stepsPitch * gcd, -90.0F, 90.0F);

        RotationHandler.setSilent(currentSilentYaw, currentSilentPitch, 180.0F, RotationHandler.PRIORITY_HIGH);
        if (!parent.getSilentAim().getValue()) {
            mc.player.setYRot(currentSilentYaw);
            mc.player.setXRot(currentSilentPitch);
        }
    }

    private float getMouseSensitivityStep() {
        double sens = mc.options.sensitivity().get();
        double d2 = sens * 0.6 + 0.2;
        double d3 = d2 * d2 * d2 * 8.0;
        return (float) d3 * 0.15F;
    }

    private double getPlayerPingTicks() {
        try {
            if (mc.getConnection() != null && mc.player != null) {
                PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
                if (info != null && info.getLatency() > 0) {
                    return (double) Math.min(info.getLatency(), 400) / 50.0;
                }
            }
        } catch (Throwable ignored) {}
        return 1.0; // default 50ms = 1 tick
    }

    private Vec3 getRotationVector(float yaw, float pitch) {
        float f = pitch * ((float)Math.PI / 180F);
        float g = -yaw * ((float)Math.PI / 180F);
        float h = Mth.cos(g);
        float i = Mth.sin(g);
        float j = Mth.cos(f);
        float k = Mth.sin(f);
        return new Vec3(i * j, -k, h * j);
    }

    public void resetState(boolean restoreSlot) {
        if (restoreSlot && swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
        }
        state = State.IDLE;
        tickCounter = 0;
        pearlThrowTick = -1;
        swapRootSlot = -1;
        hasAimTarget = false;
        alignedTicks = 0;
        currentSilentYaw = 0.0F;
        currentSilentPitch = 0.0F;
    }

    private boolean hasPearlCatchCooldown() {
        if (mc.player == null) return true;
        return mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))
                || mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE));
    }
}
