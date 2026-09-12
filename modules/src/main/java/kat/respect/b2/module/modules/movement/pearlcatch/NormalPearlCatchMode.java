package kat.respect.b2.module.modules.movement.pearlcatch;

import kat.respect.b2.module.modules.movement.PearlCatch;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.ItemUseUtil;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.TrajectoryLaunchUtils;
import kat.respect.b2.util.simulation.PearlSimulation;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public class NormalPearlCatchMode {

    public enum State { IDLE, THROW_PEARL, WAIT, TRACKING, PRE_THROW, THROW_WIND_CHARGE, SWITCH_BACK }
    public enum NormalMode { HIGH, LOW }

    private static final int PRE_THROW_AIM_TICKS = 1;
    private static final int TRACKING_TIMEOUT_TICKS = 60;
    private static final int THROW_AIM_TIMEOUT_TICKS = 80;

    private static final Minecraft mc = Minecraft.getInstance();

    private final PearlCatch parent;
    private final PearlAimCalculator aimCalc;

    private State state = State.IDLE;
    private int tickCounter = 0;
    private int pearlThrowTick = -1;
    private int noSolutionTicks = 0;
    private int sampledDelayTicks = 2;

    private int swapRootSlot = -1;
    private int activeTargetSlot = -1;

    private Vec3 targetAimPoint;
    private PearlAimCalculator.InterceptPlan targetPlan;
    private final List<Vec3> predictedPearlPath = new ArrayList<>();

    private float throwYaw = 0.0F;
    private float throwPitch = 0.0F;
    private boolean hasThrowSolution = false;

    public NormalPearlCatchMode(PearlCatch parent, PearlAimCalculator aimCalc) {
        this.parent = parent;
        this.aimCalc = aimCalc;
    }

    public boolean isIdle() {
        return state == State.IDLE;
    }

    public void startNormalSequence(NormalMode mode) {
        if (state != State.IDLE || !parent.getInstantMode().isIdle()) return;
        if (hasPearlCatchCooldown()) return;

        int pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);
        if (pearlSlot == -1) return;

        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) return;

        if (parent.getPearlAim().is(PearlCatch.PearlAim.LAND_AIM)) {
            float[] angles = aimCalc.computeLandAimThrow();
            if (angles != null) {
                throwYaw = angles[0];
                throwPitch = angles[1];
                hasThrowSolution = true;
            } else {
                hasThrowSolution = false;
            }
        }

        if (!swapToIfNeeded(pearlSlot)) return;
        sampledDelayTicks = mode == NormalMode.HIGH ? Math.max(0, (int) Math.round(parent.getHighDelay().getRandomValue())) : 0;
        state = State.THROW_PEARL;
        tickCounter = 0;
        noSolutionTicks = 0;
    }

    public void onMotionPre() {
        switch (state) {
            case THROW_PEARL -> handlePearlThrow();
            case WAIT -> handleWait();
            case TRACKING -> handleTracking();
            case PRE_THROW -> handlePreThrow();
            case THROW_WIND_CHARGE -> handleThrowWindCharge();
            case SWITCH_BACK -> handleSwitchBack();
            default -> {}
        }

        handleAim();
    }

    private void handlePearlThrow() {
        int pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);
        if (pearlSlot == -1) {
            resetState(false);
            return;
        }

        if (!swapToIfNeeded(pearlSlot)) {
            resetState(false);
            return;
        }

        if (parent.getPearlAim().is(PearlCatch.PearlAim.LAND_AIM) && hasThrowSolution) {
            aimCalc.aimAtAngles(throwYaw, throwPitch, aimCalc.getThrowAimSpeed(throwYaw, throwPitch));
            if (!aimCalc.hasReachedAngles(throwYaw, throwPitch)) {
                if (++tickCounter > THROW_AIM_TIMEOUT_TICKS) {
                    resetState(false);
                }
                return;
            }
            tickCounter = 0;
        }

        updatePearlPrediction();
        pearlThrowTick = mc.player.tickCount;

        ItemUseUtil.useItemInAir();
        state = State.WAIT;
        tickCounter = 0;
    }

    private void handleWait() {
        tickCounter++;
        if (tickCounter < sampledDelayTicks) return;

        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) {
            resetState(false);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(false);
            return;
        }

        if (!parent.getAutoAim().getValue()) {
            state = State.THROW_WIND_CHARGE;
            return;
        }

        int ticksSinceThrow = Math.max(0, mc.player.tickCount - pearlThrowTick);
        if (!updateInterceptSolution(ticksSinceThrow)) {
            state = State.THROW_WIND_CHARGE;
            return;
        }

        state = State.TRACKING;
    }

    private void handleTracking() {
        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) {
            resetState(false);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(false);
            return;
        }

        int ticksSinceThrow = mc.player.tickCount - pearlThrowTick;
        if (ticksSinceThrow > TRACKING_TIMEOUT_TICKS || ticksSinceThrow >= predictedPearlPath.size() - 5) {
            state = State.THROW_WIND_CHARGE;
            return;
        }

        boolean found = updateInterceptSolution(ticksSinceThrow);
        if (found) {
            noSolutionTicks = 0;
            return;
        }

        noSolutionTicks++;
        if (noSolutionTicks > 5) {
            state = State.THROW_WIND_CHARGE;
        }
    }

    private void handlePreThrow() {
        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) {
            resetState(false);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(false);
            return;
        }

        int ticksSinceThrow = mc.player.tickCount - pearlThrowTick;
        updateInterceptSolution(ticksSinceThrow);
        if (targetAimPoint == null) {
            state = State.TRACKING;
            return;
        }

        boolean deadlineReached = targetPlan != null
                && ticksSinceThrow >= targetPlan.pearlTick() - targetPlan.travelTicks() - 1;

        aimCalc.aimAt(targetAimPoint, targetPlan, pearlThrowTick);
        if (!aimCalc.hasReachedAimPoint(targetAimPoint) && !deadlineReached) {
            state = State.TRACKING;
            return;
        }

        tickCounter++;
        if (tickCounter >= PRE_THROW_AIM_TICKS) {
            handleThrowWindCharge();
        }
    }

    private void handleThrowWindCharge() {
        ItemUseUtil.useItemInAir();

        if (parent.getSwitchBack().getValue()) {
            state = State.SWITCH_BACK;
            tickCounter = 0;
        } else {
            resetState(false);
        }
    }

    private void handleSwitchBack() {
        tickCounter++;
        if (tickCounter < 1) return;

        resetState(parent.getSwitchBack().getValue());
    }

    private void handleAim() {
        if (!parent.getAutoAim().getValue()) return;

        if ((state == State.TRACKING || state == State.PRE_THROW) && targetAimPoint != null) {
            aimCalc.aimAt(targetAimPoint, targetPlan, pearlThrowTick);

            if (state == State.TRACKING && aimCalc.hasReachedAimPoint(targetAimPoint)) {
                state = State.PRE_THROW;
                tickCounter = 0;
            }
        } else if (state == State.IDLE && aimCalc.wasTracking()) {
            aimCalc.cleanupRotation();
        }
    }

    private void updatePearlPrediction() {
        predictedPearlPath.clear();

        Vec3 spawnPos = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        Vec3 direction;
        if (parent.getPearlAim().is(PearlCatch.PearlAim.LAND_AIM) && hasThrowSolution) {
            direction = Vec3.directionFromRotation(throwPitch, throwYaw);
        } else {
            direction = TrajectoryLaunchUtils.getLaunchDirection(mc.player, 1.0F);
        }
        Vec3 velocity = direction.scale(PearlAimCalculator.PEARL_SPEED)
                .add(TrajectoryLaunchUtils.getInheritedVelocity(mc.player));

        PearlSimulation simulation = new PearlSimulation(spawnPos, velocity, mc.player);
        predictedPearlPath.add(simulation.getPosition());
        for (int i = 0; i < parent.getPredictionTicks().getValue().intValue() && !simulation.hasHit(); i++) {
            simulation.simulateTick();
            predictedPearlPath.add(simulation.getPosition());
        }
    }

    private boolean updateInterceptSolution(int currentPearlTick) {
        if (predictedPearlPath.isEmpty()) {
            targetAimPoint = null;
            targetPlan = null;
            return false;
        }

        PearlAimCalculator.InterceptPlan result = aimCalc.solveInterceptWithPrediction(
                currentPearlTick,
                aimCalc.getPredictedEyePos(),
                mc.player.getDeltaMovement(),
                predictedPearlPath
        );

        if (result == null) {
            targetAimPoint = null;
            targetPlan = null;
            return false;
        }

        targetAimPoint = result.aimPoint();
        targetPlan = result;
        return true;
    }

    private boolean ensureWindChargeSelected(int windChargeSlot) {
        if (activeTargetSlot == windChargeSlot) {
            return true;
        }

        if (swapTo(windChargeSlot)) {
            return true;
        }

        return PacketUtils.getSelectedSlot() == windChargeSlot;
    }

    public void resetState(boolean restore) {
        if (restore && swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
        }
        swapRootSlot = -1;
        activeTargetSlot = -1;
        state = State.IDLE;
        tickCounter = 0;
        noSolutionTicks = 0;
        pearlThrowTick = -1;
        sampledDelayTicks = 2;
        targetAimPoint = null;
        targetPlan = null;
        predictedPearlPath.clear();
        throwYaw = 0.0F;
        throwPitch = 0.0F;
        hasThrowSolution = false;
    }

    private boolean swapTo(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        if (PacketUtils.getSelectedSlot() == slot) return false;
        if (swapRootSlot == -1) swapRootSlot = PacketUtils.getSelectedSlot();
        PacketUtils.setSelectedSlot(slot);
        activeTargetSlot = slot;
        return true;
    }

    private boolean swapToIfNeeded(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        if (PacketUtils.getSelectedSlot() == slot) return true;
        return swapTo(slot);
    }

    private boolean hasPearlCatchCooldown() {
        return mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))
                || mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE));
    }
}
