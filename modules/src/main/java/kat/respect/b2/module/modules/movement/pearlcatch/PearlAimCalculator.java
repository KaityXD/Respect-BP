package kat.respect.b2.module.modules.movement.pearlcatch;

import kat.respect.b2.module.modules.movement.PearlCatch;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtil;
import kat.respect.b2.util.TrajectoryLaunchUtils;
import kat.respect.b2.util.simulation.PearlSimulation;
import kat.respect.b2.util.simulation.WindChargeSimulation;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class PearlAimCalculator {

    public static final float PEARL_SPEED = 1.5F;
    public static final float WIND_CHARGE_SPEED = 1.5F;
    public static final int PEARL_WIND_ALIGNMENT_OFFSET = 2;
    public static final int TRACKING_SEARCH_AHEAD_TICKS = 50;
    public static final double COARSE_ACCEPT_DISTANCE = 1.5;
    public static final double REFINED_ACCEPT_DISTANCE = 1.2;
    public static final double AIM_OFFSET_RADIANS = 0.035;
    public static final float MIN_AIM_SPEED = 400.0F;
    public static final float MAX_AIM_SPEED = 1800.0F;
    public static final float AIM_SPEED_BUFFER = 1.35F;

    public static final float THROW_AIM_BUDGET_TICKS = 10.0F;
    public static final int LAND_AIM_MAX_SIM_TICKS = 400;
    public static final double LAND_AIM_ACCEPT_MISS = 1.5;

    private static final Minecraft mc = Minecraft.getInstance();

    public record InterceptPlan(Vec3 aimPoint, Vec3 aimDirection, double missDistance, int pearlTick, int travelTicks) {}

    private final PearlCatch parent;
    private boolean wasTracking = false;

    public PearlAimCalculator(PearlCatch parent) {
        this.parent = parent;
    }

    public boolean wasTracking() {
        return wasTracking;
    }

    public void setWasTracking(boolean tracking) {
        this.wasTracking = tracking;
    }

    public void cleanupRotation() {
        if (!wasTracking) return;
        wasTracking = false;
    }

    public boolean isBlatantAim() {
        return parent.getAimMath().is(PearlCatch.AimMath.BLATANT);
    }

    public Vec3 getInheritedVelocity(Vec3 rawVelocity) {
        return mc.player.onGround() ? new Vec3(rawVelocity.x, 0.0, rawVelocity.z) : rawVelocity;
    }

    public Vec3 getPredictedEyePos() {
        Vec3 predictedPos = mc.player.position().add(mc.player.getDeltaMovement());
        return new Vec3(predictedPos.x, predictedPos.y + mc.player.getEyeHeight(), predictedPos.z);
    }

    public Vec3 getAimOrigin() {
        return isBlatantAim() ? getPredictedEyePos() : mc.player.getEyePosition();
    }

    public void aimAt(Vec3 aimPoint, InterceptPlan targetPlan, int pearlThrowTick) {
        float[] targetRot = RotationUtil.getRotationsTo(getAimOrigin(), aimPoint);
        aimAtAngles(targetRot[0], targetRot[1], getDynamicAimSpeed(targetRot[0], targetRot[1], targetPlan, pearlThrowTick));
    }

    public void aimAtAngles(float targetYaw, float targetPitch, float speed) {
        RotationHandler.setSilent(targetYaw, targetPitch, speed, RotationHandler.PRIORITY_HIGH);
        if (!parent.getSilentAim().getValue()) {
            mc.player.setYRot(RotationHandler.getSilentYaw());
            mc.player.setXRot(RotationHandler.getSilentPitch());
        }
        wasTracking = true;
    }

    public float getDynamicAimSpeed(float targetYaw, float targetPitch, InterceptPlan targetPlan, int pearlThrowTick) {
        if (mc.player == null) return MIN_AIM_SPEED;

        if (isBlatantAim() && parent.getSilentAim().getValue()) return 10.0F;

        if (!parent.getSilentAim().getValue()) return 9.9F;

        float[] currentRot = getCurrentAimRotations();
        float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - currentRot[0]));
        float pitchDiff = Math.abs(targetPitch - currentRot[1]);
        return computeAimSpeed(yawDiff, pitchDiff, getAimBudgetTicks(targetPlan, pearlThrowTick));
    }

    public float getThrowAimSpeed(float throwYaw, float throwPitch) {
        float[] currentRot = getCurrentAimRotations();
        float yawDiff = Math.abs(Mth.wrapDegrees(throwYaw - currentRot[0]));
        float pitchDiff = Math.abs(throwPitch - currentRot[1]);
        return computeAimSpeed(yawDiff, pitchDiff, THROW_AIM_BUDGET_TICKS);
    }

    public float computeAimSpeed(float yawDiff, float pitchDiff, float budgetTicks) {
        float largestDiff = Math.max(yawDiff, pitchDiff);
        float seconds = budgetTicks / 20.0F;
        float internalMultiplier = getRotationSpeedMultiplier();
        float requiredSpeed = largestDiff / Math.max(0.001F, seconds * internalMultiplier);
        float speed = Mth.clamp(requiredSpeed * AIM_SPEED_BUFFER, MIN_AIM_SPEED, MAX_AIM_SPEED);

        return Mth.clamp(speed / 200.0F, 1.0F, 9.9F);
    }

    public int getAimBudgetTicks(InterceptPlan targetPlan, int pearlThrowTick) {
        if (targetPlan == null) return 1;

        int launchTick = targetPlan.pearlTick() - targetPlan.travelTicks();
        int remaining = launchTick - Math.max(0, mc.player.tickCount - pearlThrowTick);
        return Mth.clamp(remaining, 1, 8);
    }

    public float getRotationSpeedMultiplier() {
        return parent.getSilentAim().getValue() ? 2.5F : 0.5F;
    }

    public float[] getCurrentAimRotations() {
        if (parent.getSilentAim().getValue()) {
            return new float[]{RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch()};
        }

        return new float[]{mc.player.getYRot(), mc.player.getXRot()};
    }

    public boolean hasReachedAimPoint(Vec3 aimPoint) {
        if (mc.player == null) return false;

        Vec3 origin;
        if (isBlatantAim()) {
            origin = getPredictedEyePos();
        } else {
            float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            origin = mc.player.getEyePosition(pt);
        }
        float[] targetRot = RotationUtil.getRotationsTo(origin, aimPoint);
        float[] currentRot = getCurrentAimRotations();

        float yawDiff = Math.abs(Mth.wrapDegrees(targetRot[0] - currentRot[0]));
        float pitchDiff = Math.abs(targetRot[1] - currentRot[1]);

        float threshold = !parent.getSilentAim().getValue() ? 5.0f : (isBlatantAim() ? 2.0f : 3.0f);
        return yawDiff <= threshold && pitchDiff <= threshold;
    }

    public boolean hasReachedAngles(float targetYaw, float targetPitch) {
        float[] currentRot = getCurrentAimRotations();
        float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - currentRot[0]));
        float pitchDiff = Math.abs(targetPitch - currentRot[1]);
        return yawDiff <= 1.5f && pitchDiff <= 1.5f;
    }

    public float[] computeLandAimThrow() {
        if (mc.player == null || mc.level == null) return null;
        float throwYaw = mc.player.getYRot();
        float throwPitch = mc.player.getXRot();

        Vec3 eye = mc.player.getEyePosition(1.0F);
        Vec3 end = eye.add(mc.player.getViewVector(1.0F).scale(300.0));
        HitResult hit = mc.level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player
        ));
        if (hit.getType() != HitResult.Type.BLOCK) return null;

        Vec3 landTarget = hit.getLocation();

        Vec3 spawnPos = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        Vec3 inherited = TrajectoryLaunchUtils.getInheritedVelocity(mc.player);
        double targetDistXZ = Math.hypot(landTarget.x - spawnPos.x, landTarget.z - spawnPos.z);

        float bestPitch = throwPitch;
        double bestMiss = Double.MAX_VALUE;

        for (float pitch = 80.0F; pitch >= -80.0F; pitch -= 1.0F) {
            double miss = simulatePearlLandingMiss(pitch, throwYaw, spawnPos, inherited, targetDistXZ, landTarget);
            if (miss < bestMiss) {
                bestMiss = miss;
                bestPitch = pitch;
                if (miss < LAND_AIM_ACCEPT_MISS) break;
            }
        }

        if (bestMiss > LAND_AIM_ACCEPT_MISS * 2.0) return null;

        float refineHigh = Math.min(80.0F, bestPitch + 2.0F);
        float refineLow = Math.max(-80.0F, bestPitch - 2.0F);
        for (float pitch = refineHigh; pitch >= refineLow; pitch -= 0.25F) {
            double miss = simulatePearlLandingMiss(pitch, throwYaw, spawnPos, inherited, targetDistXZ, landTarget);
            if (miss < bestMiss) {
                bestMiss = miss;
                bestPitch = pitch;
            }
        }

        return new float[]{throwYaw, bestPitch};
    }

    private double simulatePearlLandingMiss(float pitch, float throwYaw, Vec3 spawnPos, Vec3 inherited, double targetDistXZ, Vec3 landTarget) {
        Vec3 dir = Vec3.directionFromRotation(pitch, throwYaw);
        PearlSimulation simulation = new PearlSimulation(spawnPos, dir.scale(PEARL_SPEED).add(inherited), mc.player);

        for (int i = 0; i < LAND_AIM_MAX_SIM_TICKS; i++) {
            if (simulation.hasHit()) break;

            if (i > 0) {
                Vec3 pos = simulation.getPosition();
                if (Math.hypot(pos.x - spawnPos.x, pos.z - spawnPos.z) > targetDistXZ + 4.0) break;
            }
            simulation.simulateTick();
        }

        Vec3 landPos = simulation.getPosition();
        return Math.hypot(landPos.x - landTarget.x, landPos.z - landTarget.z)
                + Math.abs(landPos.y - landTarget.y) * 0.25;
    }

    public InterceptPlan solveInterceptWithPrediction(int currentPearlTick, Vec3 predictedEyePos, Vec3 predictedVel, List<Vec3> predictedPearlPath) {
        Vec3 inheritedVelocity = getInheritedVelocity(predictedVel);
        InterceptPlan bestResult = null;

        int maxTravelTicks = Math.min(
                TRACKING_SEARCH_AHEAD_TICKS,
                predictedPearlPath.size() - currentPearlTick - PEARL_WIND_ALIGNMENT_OFFSET - 1
        );

        for (int travelTicks = 1; travelTicks <= maxTravelTicks; travelTicks++) {
            int pearlTick = currentPearlTick + travelTicks + PEARL_WIND_ALIGNMENT_OFFSET;
            InterceptPlan directPlan = buildInterceptPlan(predictedEyePos, inheritedVelocity, pearlTick, travelTicks, predictedPearlPath);
            bestResult = pickBetter(bestResult, directPlan);

            if (isBlatantAim()) {
                InterceptPlan continuousPlan = solveContinuousIntercept(predictedEyePos, inheritedVelocity, pearlTick, travelTicks, predictedPearlPath);
                bestResult = pickBetter(bestResult, continuousPlan);
                if (continuousPlan != null && continuousPlan.missDistance() < REFINED_ACCEPT_DISTANCE) {
                    return continuousPlan;
                }
            }

            if (directPlan != null && directPlan.missDistance() < REFINED_ACCEPT_DISTANCE) {
                return refineAim(predictedEyePos, inheritedVelocity, directPlan, predictedPearlPath);
            }
        }

        return bestResult;
    }

    private InterceptPlan solveContinuousIntercept(Vec3 windStartPos, Vec3 inheritedVelocity, int pearlTick, int travelTicks, List<Vec3> predictedPearlPath) {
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

        return validateSubTickAim(windStartPos, inheritedVelocity, aim, pearlTick, travelTicks, delta, predictedPearlPath);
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

    private InterceptPlan validateSubTickAim(Vec3 windStartPos, Vec3 inheritedVelocity, Vec3 aim, int pearlTick, int travelTicks, double delta, List<Vec3> predictedPearlPath) {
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

    private InterceptPlan refineAim(Vec3 windStartPos, Vec3 inheritedVelocity, InterceptPlan coarse, List<Vec3> predictedPearlPath) {
        InterceptPlan bestResult = coarse;

        for (double yawOff = -AIM_OFFSET_RADIANS; yawOff <= AIM_OFFSET_RADIANS; yawOff += AIM_OFFSET_RADIANS) {
            for (double pitchOff = -AIM_OFFSET_RADIANS; pitchOff <= AIM_OFFSET_RADIANS; pitchOff += AIM_OFFSET_RADIANS) {
                Vec3 testAim = rotateVector(coarse.aimDirection(), pitchOff, yawOff);
                InterceptPlan testPlan = validateAim(windStartPos, inheritedVelocity, testAim, coarse.pearlTick(), coarse.travelTicks(), predictedPearlPath);
                bestResult = pickBetter(bestResult, testPlan);
            }
        }

        return bestResult;
    }

    private InterceptPlan buildInterceptPlan(Vec3 windStartPos, Vec3 inheritedVelocity, int pearlTick, int travelTicks, List<Vec3> predictedPearlPath) {
        Vec3 targetPearlPos = predictedPearlPath.get(pearlTick);
        Vec3 requiredProjectileMovement = targetPearlPos
                .subtract(windStartPos)
                .subtract(inheritedVelocity.scale(travelTicks));

        double requiredDistance = requiredProjectileMovement.length();
        if (requiredDistance < 1.0E-6) return null;

        double speedError = Math.abs(requiredDistance - WIND_CHARGE_SPEED * travelTicks);
        if (speedError > COARSE_ACCEPT_DISTANCE) return null;

        Vec3 aim = requiredProjectileMovement.scale(1.0 / requiredDistance);
        return validateAim(windStartPos, inheritedVelocity, aim, pearlTick, travelTicks, predictedPearlPath);
    }

    private InterceptPlan validateAim(Vec3 windStartPos, Vec3 inheritedVelocity, Vec3 aim, int pearlTick, int travelTicks, List<Vec3> predictedPearlPath) {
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
        return candidate.missDistance() < current.missDistance() ? candidate : current;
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
}
