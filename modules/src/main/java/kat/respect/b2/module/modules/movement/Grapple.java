package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.CustomGetVelocity;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtil;
import kat.respect.b2.util.TrajectoryLaunchUtils;
import kat.respect.b2.util.simulation.PearlSimulation;
import kat.respect.b2.util.simulation.WindChargeSimulation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Grapple — the midair mace gap-closer.
 *
 * You and the opponent are both airborne, a few blocks apart, both starting
 * to fall. Grapple throws an ender pearl at where the opponent's hitbox is
 * going to be (velocity + gravity extrapolated over the flight time, launch
 * angle solved iteratively against a full projectile simulation and refined
 * until the pearl lands within {@link #MAX_LAUNCH_MISS} blocks of them —
 * ideally hitting them mid-flight). The pearl teleports you straight onto
 * the opponent, and the mace slam finishes the job.
 *
 * Like PearlCatch it can follow up with a wind charge that intercepts the
 * pearl mid-flight to carry the boost through the teleport.
 */
public final class Grapple extends Module {

    private static final float PEARL_SPEED = 1.5F;
    private static final float WIND_CHARGE_SPEED = 1.5F;
    private static final double PEARL_GRAVITY = 0.03;
    private static final double PLAYER_GRAVITY = 0.08;
    private static final int PEARL_WIND_ALIGNMENT_OFFSET = 2;
    private static final int TRACKING_TIMEOUT_TICKS = 60;
    private static final int TRACKING_SEARCH_AHEAD_TICKS = 50;
    private static final double COARSE_ACCEPT_DISTANCE = 1.5;
    private static final double REFINED_ACCEPT_DISTANCE = 1.2;
    private static final double AIM_OFFSET_RADIANS = 0.035;
    /** A solved launch that misses the predicted position by more than this is not thrown at all. */
    private static final double MAX_LAUNCH_MISS = 1.5;
    private static final int LAUNCH_SOLVE_ITERATIONS = 6;

    private final KeySetting activateKey = new KeySetting("Activate Key", GLFW.GLFW_KEY_UNKNOWN);
    private final NumberSetting range = new NumberSetting("Range", "Max distance to the enemy", 12.0, 4.0, 64.0, 1.0);
    private final NumberSetting fov = new NumberSetting("FOV", "Targeting field of view in degrees (360 = off)", 360.0, 10.0, 360.0, 5.0);
    private final BooleanSetting windChargeBoost = new BooleanSetting("Wind Charge Boost", "Throw a wind charge that intercepts the pearl mid-flight to boost the grapple", true);
    private final BooleanSetting gravityPredict = new BooleanSetting("Gravity Prediction", "Account for the enemy's fall when predicting their position", true);
    private final BooleanSetting silentAim = new BooleanSetting("Silent Aim", "Aim with silent rotations", true);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", "Restore the previous hotbar slot after the sequence", true);
    private final NumberSetting predictionTicks = new NumberSetting("Prediction Range", "Max ticks the pearl path is simulated ahead", 60.0, 20.0, 100.0, 1.0);

    private enum State { IDLE, THROW_PEARL, WAIT, TRACKING, PRE_THROW, THROW_WIND_CHARGE, SWITCH_BACK }

    private State state = State.IDLE;
    private boolean activateKeyWasDown = false;
    private boolean wasTracking = false;
    private int tickCounter = 0;
    private int pearlThrowTick = -1;
    private int noSolutionTicks = 0;
    private int swapRootSlot = -1;
    private int activeTargetSlot = -1;

    private Vec3 launchDirection;
    private Vec3 targetAimPoint;
    private InterceptPlan targetPlan;
    private final List<Vec3> predictedPearlPath = new ArrayList<>();

    public Grapple() {
        super("Grapple", "Throws an ender pearl at the opponent's predicted position so it teleports you onto them — midair mace gap-closer.", Category.MOVEMENT);
        addSettings(activateKey, range, fov, windChargeBoost, gravityPredict, silentAim, switchBack, predictionTicks);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        AutoInventoryTotem.blocked = false;
        cleanupRotation();
        resetState(false);
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        boolean keyDown = KeyUtils.isKeyPressed(activateKey.getValue());
        if (keyDown && !activateKeyWasDown) {
            startSequence();
        }
        activateKeyWasDown = keyDown;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) return;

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

    // ------------------------------------------------------------------
    // Sequence control
    // ------------------------------------------------------------------

    private void startSequence() {
        if (state != State.IDLE) return;
        if (hasGrappleCooldown()) return;

        int pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);
        if (pearlSlot == -1) return;
        if (windChargeBoost.getValue()) {
            int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
            if (windChargeSlot == -1) return;
        }

        Player target = findTarget();
        if (target == null) return;

        Vec3 solved = solveLaunch(target);
        if (solved == null) return;

        if (!swapToIfNeeded(pearlSlot)) return;

        launchDirection = solved;
        updatePearlPrediction();
        AutoInventoryTotem.blocked = true;
        state = State.THROW_PEARL;
        tickCounter = 0;
        noSolutionTicks = 0;
    }

    private void handlePearlThrow() {
        // Aim the solved direction, then throw — the use-item packet is rewritten
        // with the silent rotation, so the server-side pearl flies at the solved aim.
        aimLaunchDirection();
        ((IMinecraftAccessor) mc).invokeStartUseItem();
        pearlThrowTick = mc.player.tickCount;

        if (windChargeBoost.getValue()) {
            state = State.WAIT;
        } else {
            state = State.SWITCH_BACK;
        }
        tickCounter = 0;
    }

    private void handleWait() {
        tickCounter++;
        if (tickCounter < 1) return;

        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) {
            resetState(true);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(true);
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
            resetState(true);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(true);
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
            resetState(true);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(true);
            return;
        }

        int ticksSinceThrow = mc.player.tickCount - pearlThrowTick;
        updateInterceptSolution(ticksSinceThrow);
        if (targetAimPoint == null) {
            state = State.TRACKING;
            return;
        }

        aimAt(targetAimPoint);
        if (!hasReachedAimPoint(targetAimPoint)) {
            state = State.TRACKING;
            return;
        }

        tickCounter++;
        if (tickCounter >= 1) {
            handleThrowWindCharge();
        }
    }

    private void handleThrowWindCharge() {
        aimAt(targetAimPoint);
        ((IMinecraftAccessor) mc).invokeStartUseItem();

        if (switchBack.getValue()) {
            state = State.SWITCH_BACK;
            tickCounter = 0;
        } else {
            resetState(false);
        }
    }

    private void handleSwitchBack() {
        tickCounter++;
        if (tickCounter < 1) return;

        resetState(switchBack.getValue());
    }

    private void resetState(boolean restore) {
        if (restore && swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
        }
        AutoInventoryTotem.blocked = false;
        swapRootSlot = -1;
        activeTargetSlot = -1;
        state = State.IDLE;
        tickCounter = 0;
        noSolutionTicks = 0;
        pearlThrowTick = -1;
        launchDirection = null;
        targetAimPoint = null;
        targetPlan = null;
        predictedPearlPath.clear();
    }

    private boolean hasGrappleCooldown() {
        return mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))
            || mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE));
    }

    // ------------------------------------------------------------------
    // Target + launch solving
    // ------------------------------------------------------------------

    private Player findTarget() {
        Player best = null;
        double bestScore = Double.MAX_VALUE;

        for (Player p : mc.level.players()) {
            if (p == mc.player || !p.isAlive() || p.isSpectator()) continue;
            double dist = p.distanceTo(mc.player);
            if (dist > range.getValue()) continue;

            if (fov.getValue() < 360.0) {
                float[] rot = RotationUtil.getRotationsTo(mc.player.getEyePosition(), p.getEyePosition());
                double yawDiff = Math.abs(Mth.wrapDegrees(rot[0] - mc.player.getYRot()));
                double pitchDiff = Math.abs(rot[1] - mc.player.getXRot());
                if (Math.hypot(yawDiff, pitchDiff) > fov.getValue() / 2.0) continue;
            }

            if (!mc.player.hasLineOfSight(p)) continue;

            if (dist < bestScore) {
                bestScore = dist;
                best = p;
            }
        }
        return best;
    }

    /** Where the enemy will be {@code ticks} ticks from now. */
    private Vec3 predictEnemy(Player target, double ticks) {
        Vec3 delta = target.getDeltaMovement();
        Vec3 predicted = target.position().add(delta.x * ticks, delta.y * ticks, delta.z * ticks);

        if (gravityPredict.getValue() && !target.onGround()) {
            // v(t) = v0 - g*t  =>  y(t) = y0 + v0*t - 0.5*g*t^2
            predicted = predicted.add(0.0, -0.5 * PLAYER_GRAVITY * ticks * ticks, 0.0);
        }
        return predicted;
    }

    /**
     * Iteratively solves the pearl launch direction against the enemy's predicted
     * position: guess a flight time, predict the enemy there, solve the
     * gravity-compensated aim, then verify with a full PearlSimulation (drag,
     * gravity, collisions included) and re-solve with the measured flight time.
     * Returns null when no aim gets within MAX_LAUNCH_MISS — an inaccurate throw
     * is never sent.
     */
    private Vec3 solveLaunch(Player target) {
        Vec3 spawn = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        Vec3 inherited = TrajectoryLaunchUtils.getInheritedVelocity(mc.player);

        Vec3 toTarget = target.position().subtract(spawn);
        double t = Mth.clamp(toTarget.length() / PEARL_SPEED, 2.0, predictionTicks.getValue());

        Vec3 bestDir = null;
        double bestMiss = Double.MAX_VALUE;

        for (int iter = 0; iter < LAUNCH_SOLVE_ITERATIONS; iter++) {
            Vec3 targetPos = predictEnemy(target, t);
            Vec3 delta = targetPos.subtract(spawn);

            // Constant-speed, no-drag first order: v0 = delta/t + 0.5*g*t*up.
            Vec3 v0 = delta.scale(1.0 / t).add(0.0, 0.5 * PEARL_GRAVITY * t, 0.0);
            if (v0.lengthSqr() < 1.0E-6) break;
            Vec3 dir = v0.normalize();

            Vec3 vel = dir.scale(PEARL_SPEED).add(inherited);
            PearlSimulation sim = new PearlSimulation(spawn, vel, mc.player);
            Vec3 lastPos = sim.getPosition();
            int flight = 0;
            for (int i = 0; i < (int) Math.ceil(t) + 12 && !sim.hasHit(); i++) {
                sim.simulateTick();
                lastPos = sim.getPosition();
                flight = i + 1;
            }

            double miss = lastPos.distanceTo(targetPos);
            if (miss < bestMiss) {
                bestMiss = miss;
                bestDir = dir;
            }
            if (miss < 0.8) break;

            t = Mth.clamp(Math.max(2.0, flight), 2.0, predictionTicks.getValue());
        }

        // Fine angular refinement around the best direction.
        if (bestDir != null) {
            for (double pitchOff = -2.0; pitchOff <= 2.0; pitchOff += 1.0) {
                for (double yawOff = -1.5; yawOff <= 1.5; yawOff += 1.5) {
                    Vec3 test = rotateVector(bestDir, Math.toRadians(pitchOff), Math.toRadians(yawOff));
                    double miss = evaluateLaunch(spawn, inherited, test, target, t);
                    if (miss < bestMiss) {
                        bestMiss = miss;
                        bestDir = test;
                    }
                }
            }
        }

        if (bestDir == null || bestMiss > MAX_LAUNCH_MISS) return null;
        return bestDir;
    }

    private double evaluateLaunch(Vec3 spawn, Vec3 inherited, Vec3 dir, Player target, double ticks) {
        Vec3 vel = dir.scale(PEARL_SPEED).add(inherited);
        PearlSimulation sim = new PearlSimulation(spawn, vel, mc.player);
        Vec3 lastPos = sim.getPosition();
        int flight = 0;
        for (int i = 0; i < (int) Math.ceil(ticks) + 12 && !sim.hasHit(); i++) {
            sim.simulateTick();
            lastPos = sim.getPosition();
            flight = i + 1;
        }
        Vec3 targetPos = predictEnemy(target, flight);
        return lastPos.distanceTo(targetPos);
    }

    private Vec3 rotateVector(Vec3 vec, double pitchOffset, double yawOffset) {
        double x = vec.x;
        double y = vec.y;
        double z = vec.z;

        double cosYaw = Math.cos(yawOffset);
        double sinYaw = Math.sin(yawOffset);
        double newX = x * cosYaw - z * sinYaw;
        double newZ = x * sinYaw + z * cosYaw;

        double cosPitch = Math.cos(pitchOffset);
        double sinPitch = Math.sin(pitchOffset);
        double newY = y * cosPitch - newZ * sinPitch;
        newZ = y * sinPitch + newZ * cosPitch;

        Vec3 rotated = new Vec3(newX, newY, newZ);
        return rotated.lengthSqr() < 1.0E-8 ? vec : rotated.normalize();
    }

    // ------------------------------------------------------------------
    // Pearl path + wind charge intercept (PearlCatch machinery)
    // ------------------------------------------------------------------

    private void updatePearlPrediction() {
        predictedPearlPath.clear();

        Vec3 spawnPos = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        Vec3 velocity = launchDirection
            .scale(PEARL_SPEED)
            .add(TrajectoryLaunchUtils.getInheritedVelocity(mc.player));

        PearlSimulation simulation = new PearlSimulation(spawnPos, velocity, mc.player);
        predictedPearlPath.add(simulation.getPosition());
        for (int i = 0; i < predictionTicks.getValue().intValue() && !simulation.hasHit(); i++) {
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

        InterceptPlan result = solveInterceptWithPrediction(currentPearlTick, getPredictedEyePos(), mc.player.getDeltaMovement());
        if (result == null) {
            targetAimPoint = null;
            targetPlan = null;
            return false;
        }

        targetAimPoint = result.aimPoint;
        targetPlan = result;
        return true;
    }

    private InterceptPlan solveInterceptWithPrediction(int currentPearlTick, Vec3 predictedEyePos, Vec3 predictedVel) {
        Vec3 inheritedVelocity = getInheritedVelocity(predictedVel);
        InterceptPlan bestResult = null;

        int maxTravelTicks = Math.min(
            TRACKING_SEARCH_AHEAD_TICKS,
            predictedPearlPath.size() - currentPearlTick - PEARL_WIND_ALIGNMENT_OFFSET - 1
        );

        for (int travelTicks = 1; travelTicks <= maxTravelTicks; travelTicks++) {
            int pearlTick = currentPearlTick + travelTicks + PEARL_WIND_ALIGNMENT_OFFSET;
            InterceptPlan directPlan = buildInterceptPlan(predictedEyePos, inheritedVelocity, pearlTick, travelTicks);
            bestResult = pickBetter(bestResult, directPlan);

            // Exact continuous-time solve; it succeeds even where the integer
            // speed check fails, so try it before falling back to the coarse plan.
            InterceptPlan continuousPlan = solveContinuousIntercept(predictedEyePos, inheritedVelocity, pearlTick, travelTicks);
            bestResult = pickBetter(bestResult, continuousPlan);
            if (continuousPlan != null && continuousPlan.missDistance < REFINED_ACCEPT_DISTANCE) {
                return continuousPlan;
            }

            if (directPlan != null && directPlan.missDistance < REFINED_ACCEPT_DISTANCE) {
                return refineAim(predictedEyePos, inheritedVelocity, directPlan);
            }
        }

        return bestResult;
    }

    private InterceptPlan solveContinuousIntercept(Vec3 windStartPos, Vec3 inheritedVelocity, int pearlTick, int travelTicks) {
        if (pearlTick + 1 >= predictedPearlPath.size()) return null;

        Vec3 p0 = predictedPearlPath.get(pearlTick);
        Vec3 p1 = predictedPearlPath.get(pearlTick + 1);
        Vec3 pearlSegVel = p1.subtract(p0);
        Vec3 relativeVel = pearlSegVel.subtract(inheritedVelocity);
        Vec3 a0 = p0.subtract(windStartPos).subtract(inheritedVelocity.scale(travelTicks));

        double speed = WIND_CHARGE_SPEED;
        double a = relativeVel.lengthSqr() - speed * speed;
        double b = 2.0 * (a0.dot(relativeVel) - speed * speed * travelTicks);
        double c = a0.lengthSqr() - speed * speed * travelTicks * travelTicks;

        double delta = solveSubTickQuadratic(a, b, c);
        if (Double.isNaN(delta)) return null;

        Vec3 required = a0.add(relativeVel.scale(delta));
        double requiredLength = required.length();
        if (requiredLength < 1.0E-6) return null;
        Vec3 aim = required.scale(1.0 / requiredLength);

        return validateSubTickAim(windStartPos, inheritedVelocity, aim, pearlTick, travelTicks, delta);
    }

    private double solveSubTickQuadratic(double a, double b, double c) {
        if (Math.abs(a) < 1.0E-8) {
            if (Math.abs(b) < 1.0E-8) return Double.NaN;
            double d = -c / b;
            return d >= 0.0 && d < 1.0 ? d : Double.NaN;
        }

        double discriminant = b * b - 4.0 * a * c;
        if (discriminant < 0.0) return Double.NaN;
        double sqrt = Math.sqrt(discriminant);
        double root = (-b - sqrt) / (2.0 * a);
        if (root >= 0.0 && root < 1.0) return root;
        root = (-b + sqrt) / (2.0 * a);
        return root >= 0.0 && root < 1.0 ? root : Double.NaN;
    }

    private InterceptPlan validateSubTickAim(Vec3 windStartPos, Vec3 inheritedVelocity, Vec3 aim, int pearlTick, int travelTicks, double delta) {
        Vec3 windVelocity = aim.scale(WIND_CHARGE_SPEED).add(inheritedVelocity);
        WindChargeSimulation simulation = new WindChargeSimulation(windStartPos, windVelocity, mc.player);

        Vec3 windPos = windStartPos;
        for (int i = 0; i < travelTicks && !simulation.hasHit(); i++) {
            simulation.simulateTick();
            windPos = simulation.getPosition();
        }

        Vec3 p0 = predictedPearlPath.get(pearlTick);
        Vec3 p1 = predictedPearlPath.get(pearlTick + 1);
        Vec3 pearlPos;
        if (simulation.hasHit()) {
            pearlPos = closestPointOnSegment(windPos, p0, p1);
        } else {
            windPos = windPos.add(windVelocity.scale(delta));
            pearlPos = p0.add(p1.subtract(p0).scale(delta));
        }

        double missDistance = windPos.distanceTo(pearlPos);
        if (missDistance > COARSE_ACCEPT_DISTANCE) return null;

        return new InterceptPlan(windStartPos.add(aim.scale(100.0)), aim, missDistance, pearlTick, travelTicks);
    }

    private Vec3 closestPointOnSegment(Vec3 point, Vec3 start, Vec3 end) {
        Vec3 segment = end.subtract(start);
        double t = point.subtract(start).dot(segment) / segment.lengthSqr();
        return start.add(segment.scale(Mth.clamp(t, 0.0, 1.0)));
    }

    private InterceptPlan refineAim(Vec3 windStartPos, Vec3 inheritedVelocity, InterceptPlan coarse) {
        InterceptPlan bestResult = coarse;

        for (double yawOff = -AIM_OFFSET_RADIANS; yawOff <= AIM_OFFSET_RADIANS; yawOff += AIM_OFFSET_RADIANS) {
            for (double pitchOff = -AIM_OFFSET_RADIANS; pitchOff <= AIM_OFFSET_RADIANS; pitchOff += AIM_OFFSET_RADIANS) {
                Vec3 testAim = rotateVector(coarse.aimDirection, pitchOff, yawOff);
                InterceptPlan testPlan = validateAim(windStartPos, inheritedVelocity, testAim, coarse.pearlTick, coarse.travelTicks);
                bestResult = pickBetter(bestResult, testPlan);
            }
        }

        return bestResult;
    }

    private InterceptPlan buildInterceptPlan(Vec3 windStartPos, Vec3 inheritedVelocity, int pearlTick, int travelTicks) {
        Vec3 targetPearlPos = predictedPearlPath.get(pearlTick);
        Vec3 requiredProjectileMovement = targetPearlPos
            .subtract(windStartPos)
            .subtract(inheritedVelocity.scale(travelTicks));

        double requiredDistance = requiredProjectileMovement.length();
        if (requiredDistance < 1.0E-6) return null;

        double speedError = Math.abs(requiredDistance - WIND_CHARGE_SPEED * travelTicks);
        if (speedError > COARSE_ACCEPT_DISTANCE) return null;

        Vec3 aim = requiredProjectileMovement.scale(1.0 / requiredDistance);
        return validateAim(windStartPos, inheritedVelocity, aim, pearlTick, travelTicks);
    }

    private InterceptPlan validateAim(Vec3 windStartPos, Vec3 inheritedVelocity, Vec3 aim, int pearlTick, int travelTicks) {
        Vec3 windVelocity = aim.scale(WIND_CHARGE_SPEED).add(inheritedVelocity);
        WindChargeSimulation simulation = new WindChargeSimulation(windStartPos, windVelocity, mc.player);

        Vec3 windPos = windStartPos;
        for (int i = 0; i < travelTicks && !simulation.hasHit(); i++) {
            simulation.simulateTick();
            windPos = simulation.getPosition();
        }

        double missDistance = windPos.distanceTo(predictedPearlPath.get(pearlTick));
        if (missDistance > COARSE_ACCEPT_DISTANCE) return null;

        return new InterceptPlan(windStartPos.add(aim.scale(100.0)), aim, missDistance, pearlTick, travelTicks);
    }

    private InterceptPlan pickBetter(InterceptPlan current, InterceptPlan candidate) {
        if (candidate == null) return current;
        if (current == null) return candidate;
        return candidate.missDistance < current.missDistance ? candidate : current;
    }

    // ------------------------------------------------------------------
    // Aiming
    // ------------------------------------------------------------------

    private Vec3 getInheritedVelocity(Vec3 rawVelocity) {
        return mc.player.onGround() ? new Vec3(rawVelocity.x, 0.0, rawVelocity.z) : rawVelocity;
    }

    private Vec3 getPredictedEyePos() {
        Vec3 predictedPos = mc.player.position().add(mc.player.getDeltaMovement());
        return new Vec3(predictedPos.x, predictedPos.y + mc.player.getEyeHeight(), predictedPos.z);
    }

    private void aimLaunchDirection() {
        if (launchDirection == null) return;
        Vec3 spawn = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        float[] rot = RotationUtil.getRotationsTo(spawn, spawn.add(launchDirection));
        applyRotation(rot);
        wasTracking = true;
    }

    private void handleAim() {
        if ((state == State.TRACKING || state == State.PRE_THROW) && targetAimPoint != null) {
            aimAt(targetAimPoint);

            if (state == State.TRACKING && hasReachedAimPoint(targetAimPoint)) {
                state = State.PRE_THROW;
                tickCounter = 0;
            }
        } else if (state == State.IDLE && wasTracking) {
            cleanupRotation();
        }
    }

    private void aimAt(Vec3 aimPoint) {
        float[] targetRot = RotationUtil.getRotationsTo(getPredictedEyePos(), aimPoint);
        applyRotation(targetRot);
        wasTracking = true;
    }

    private void applyRotation(float[] rot) {
        if (silentAim.getValue()) {
            RotationHandler.setSilent(rot[0], rot[1], 10.0F, RotationHandler.PRIORITY_HIGH);
        } else {
            mc.player.setYRot(rot[0]);
            mc.player.setXRot(rot[1]);
        }
    }

    private void cleanupRotation() {
        if (!wasTracking) return;
        wasTracking = false;
    }

    private float[] getCurrentAimRotations() {
        if (silentAim.getValue()) {
            return new float[]{RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch()};
        }
        return new float[]{mc.player.getYRot(), mc.player.getXRot()};
    }

    private boolean hasReachedAimPoint(Vec3 aimPoint) {
        if (mc.player == null) return false;
        Vec3 origin = getPredictedEyePos();
        float[] targetRot = RotationUtil.getRotationsTo(origin, aimPoint);
        float[] currentRot = getCurrentAimRotations();

        float yawDiff = Math.abs(Mth.wrapDegrees(targetRot[0] - currentRot[0]));
        float pitchDiff = Math.abs(targetRot[1] - currentRot[1]);
        return yawDiff <= 2.0f && pitchDiff <= 2.0f;
    }

    // ------------------------------------------------------------------
    // Slot swapping
    // ------------------------------------------------------------------

    private boolean ensureWindChargeSelected(int windChargeSlot) {
        if (activeTargetSlot == windChargeSlot) {
            return true;
        }
        if (swapTo(windChargeSlot)) {
            return true;
        }
        return PacketUtils.getSelectedSlot() == windChargeSlot;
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

    private record InterceptPlan(Vec3 aimPoint, Vec3 aimDirection, double missDistance, int pearlTick, int travelTicks) {}
}
