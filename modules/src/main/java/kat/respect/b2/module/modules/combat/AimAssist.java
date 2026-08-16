package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.modules.render.FreeLook;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.rotation.RotationManager;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.Random;

/**
 * AimAssist — Advanced humanized aim assistance inspired by Vape V4 and Echo.
 * Features multi-point hitbox resolution, weapon gating, GCD quantization, and
 * adaptive velocity dampening for seamless, undetected targeting.
 */
public final class AimAssist extends Module {

    public enum Priority { ANGLE, DISTANCE, LOWEST_HP, HIGHEST_HP }

    public enum Activation { ALWAYS, HOLD_KEY, MOUSE_DOWN }

    public enum ApplyTo { ACTUAL, SILENT }

    public enum Vertical { FULL, HALF, OFF }

    private final NumberSetting range = new NumberSetting("Range", "Maximum distance to acquire a target.", 4.5, 1.0, 8.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", "Activation cone around your crosshair in degrees. 0 = 360.", 70.0, 0.0, 180.0, 1.0);
    private final EnumSetting<Priority> priority = new EnumSetting<>("Priority", "Which target wins when several are in range.", Priority.ANGLE);
    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", false);
    private final BooleanSetting invisible = new BooleanSetting("Target Invisible", "Allow invisible players as targets.", false);
    private final BooleanSetting throughWalls = new BooleanSetting("Through Walls", "Keep targets behind blocks.", false);
    private final BooleanSetting weaponsOnly = new BooleanSetting("Weapons Only", "Only assist when holding a weapon (sword, axe, mace, spear).", true);
    private final BooleanSetting ignoreFriends = new BooleanSetting("Ignore Friends", true);
    private final BooleanSetting ignoreTeams = new BooleanSetting("Ignore Teammates", true);
    private final BooleanSetting prediction = new BooleanSetting("Prediction", "Aim ahead of moving targets.", true);
    private final NumberSetting predictionMs = new NumberSetting("Prediction Time", "How far ahead to aim, in ms.", 100.0, 0.0, 300.0, 10.0);

    private final EnumSetting<Activation> activation = new EnumSetting<>("Activation", "When the assist is allowed to pull.", Activation.ALWAYS);
    private final KeySetting holdKey = new KeySetting("Hold Key", "Key held to enable the assist (Activation: Hold Key).", -1);
    private final BooleanSetting requireMouseDown = new BooleanSetting("Require Mouse Down", "Only assist while the attack button is held.", false);
    private final BooleanSetting ignoreUsing = new BooleanSetting("Ignore While Using", "Pause assist while eating, drinking or blocking.", true);

    private final EnumSetting<ApplyTo> applyTo = new EnumSetting<>("Apply To", "Actual = moves camera view. Silent = packet-only aim.", ApplyTo.ACTUAL);
    private final NumberSetting speed = new NumberSetting("Speed", "Aim pull speed; degrees/s of pull at base rate.", 15.0, 1.0, 50.0, 0.5);
    private final NumberSetting speedRandom = new NumberSetting("Speed Random", "Percent random variation on speed (0 = off).", 10.0, 0.0, 100.0, 5.0);
    private final NumberSetting yawSpeed = new NumberSetting("Yaw Speed", "Multiplier for horizontal pull.", 1.0, 0.1, 2.0, 0.05);
    private final NumberSetting pitchSpeed = new NumberSetting("Pitch Speed", "Multiplier for vertical pull.", 0.75, 0.1, 2.0, 0.05);
    private final EnumSetting<Vertical> verticalMode = new EnumSetting<>("Vertical Aim", "How much the assist touches pitch.", Vertical.FULL);
    private final EnumSetting<RotationUtils.EntityPoints> aimPoint = new EnumSetting<>("Aim Point", "Hitbox scan mode", RotationUtils.EntityPoints.CLOSEST);
    private final NumberSetting deadzone = new NumberSetting("Deadzone", "Stop pulling once within this many degrees of the target.", 1.2, 0.0, 10.0, 0.2);
    private final NumberSetting smoothness = new NumberSetting("Smoothness", "Lower = snappier, higher = floatier.", 1.0, 0.2, 3.0, 0.05);
    private final NumberSetting reactionDelay = new NumberSetting("Reaction Delay", "Pause after acquiring before pulling, in ms (0 = off).", 0.0, 0.0, 300.0, 10.0);
    private final NumberSetting jitter = new NumberSetting("Jitter", "Micro-jitter wobble on aim in degrees (0 = off).", 0.0, 0.0, 1.0, 0.05);

    private static final Minecraft mc = Minecraft.getInstance();
    private static final float TICK_DT = 1.0f / 20.0f;

    private final Random random = new Random();

    private LivingEntity target;
    private long targetAcquiredAt;
    private long reactionEndTime;
    private long speedReRandAt;
    private float speedMul = 1f;

    private float outYaw;
    private float outPitch;
    private float yawVel;
    private float pitchVel;
    private boolean pulling;
    private float jitterPhase;

    public AimAssist() {
        super("AimAssist", "Humanized, smooth, and consistent aim assistance", Category.COMBAT);
        addSettings(
                range, fov, priority, players, mobs, invisible, throughWalls,
                weaponsOnly, ignoreFriends, ignoreTeams, prediction, predictionMs,
                activation, holdKey, requireMouseDown, ignoreUsing,
                applyTo, speed, speedRandom, yawSpeed, pitchSpeed,
                verticalMode, aimPoint, deadzone, smoothness,
                reactionDelay, jitter
        );
    }

    @Override
    protected void onEnable() {
        resetState();
    }

    @Override
    protected void onDisable() {
        RotationHandler.clearSilent();
        resetState();
    }

    private void resetState() {
        target = null;
        pulling = false;
        yawVel = 0;
        pitchVel = 0;
        jitterPhase = 0;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (!isEnabled()) return;

        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.screen != null) {
            clearSession();
            return;
        }

        if (weaponsOnly.getValue() && !isHoldingWeapon(player)) {
            clearSession();
            return;
        }

        if (ignoreUsing.getValue() && player.isUsingItem()) {
            clearSession();
            return;
        }

        if (!isActivated(player)) {
            clearSession();
            return;
        }

        long now = System.currentTimeMillis();

        if (target != null && !isValidTarget(target)) {
            target = null;
        }
        if (target == null) {
            LivingEntity newTarget = findTarget(player, level);
            if (newTarget != null) acquire(newTarget, now);
        }

        if (target == null) {
            clearSession();
            return;
        }

        Vec3 aimPos = resolveAimPoint(target, player);
        if (aimPos == null) {
            clearSession();
            return;
        }

        float[] desired = RotationUtils.calculate(player.getEyePosition(), aimPos);
        float desiredYaw = desired[0];
        float desiredPitch = desired[1];

        boolean silent = applyTo.getValue() == ApplyTo.SILENT;
        float curYaw = pulling ? outYaw
                : (silent && RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot());
        float curPitch = pulling ? outPitch
                : (silent && RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot());

        if (!pulling) {
            outYaw = curYaw;
            outPitch = curPitch;
            yawVel = 0;
            pitchVel = 0;
            pulling = true;
        }

        if (now < reactionEndTime) {
            hold(silent, player);
            return;
        }

        float yawErr = Mth.wrapDegrees(desiredYaw - curYaw);
        float pitchErr = desiredPitch - curPitch;
        if (Math.abs(yawErr) < deadzone.getValue().floatValue()
                && Math.abs(pitchErr) < deadzone.getValue().floatValue()) {
            hold(silent, player);
            return;
        }

        if (now > speedReRandAt) {
            speedReRandAt = now + 250 + (int) (random.nextFloat() * 350);
            speedMul = 1f + (random.nextFloat() * 2f - 1f) * speedRandom.getValue().floatValue() / 100f;
        }
        float effSpeed = Math.max(0.5f, speed.getValue().floatValue() * speedMul);

        // Increase tracking speed dynamically when strafing to maintain fluid pull
        if (player.input != null && (player.input.keyPresses.left() || player.input.keyPresses.right())) {
            effSpeed *= 1.25f;
        }

        float smoothTime = Mth.clamp((1.0f / effSpeed) * 0.85f * smoothness.getValue().floatValue(), 0.01f, 0.6f);
        float maxYawVel = effSpeed * yawSpeed.getValue().floatValue() * 20f;
        float maxPitchVel = effSpeed * pitchSpeed.getValue().floatValue() * 20f
                * (verticalMode.getValue() == Vertical.FULL ? 1f : verticalMode.getValue() == Vertical.HALF ? 0.5f : 0f);

        float[] dampYaw = smoothDampAngle(outYaw, desiredYaw, yawVel, smoothTime, maxYawVel, TICK_DT);
        outYaw = dampYaw[0];
        yawVel = dampYaw[1];

        if (verticalMode.getValue() != Vertical.OFF) {
            float[] dampPitch = smoothDamp(outPitch, desiredPitch, pitchVel, smoothTime, maxPitchVel, TICK_DT);
            outPitch = dampPitch[0];
            pitchVel = dampPitch[1];
        } else {
            outPitch = player.getXRot();
            pitchVel = 0;
        }

        float j = jitter.getValue().floatValue();
        if (j > 0.001f) {
            jitterPhase += 0.25f;
            outYaw += (float) (Math.sin(jitterPhase) * j * 0.4);
            outPitch += (float) (Math.sin(jitterPhase * 1.6 + 1.2) * j * 0.3);
        }

        outPitch = Mth.clamp(outPitch, -90f, 90f);
        apply(outYaw, outPitch, silent, player);
    }

    private Vec3 resolveAimPoint(LivingEntity target, LocalPlayer player) {
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Optional<Vec3> opt = RotationUtils.getPossiblePoints(target, 0.45f, aimPoint.getValue(), false, throughWalls.getValue(), pt);
        Vec3 base = opt.orElseGet(() -> target.getBoundingBox().getCenter());

        if (prediction.getValue()) {
            Vec3 vel = target.getDeltaMovement();
            double t = predictionMs.getValue() / 1000.0;
            base = base.add(vel.x * t, vel.y * t * 0.5, vel.z * t);
        }
        return base;
    }

    private boolean isHoldingWeapon(LocalPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.isEmpty()) return false;
        return main.is(ItemTags.SWORDS)
                || main.is(ItemTags.AXES)
                || main.getItem() instanceof MaceItem
                || main.getItem() instanceof TridentItem;
    }

    private void hold(boolean silent, LocalPlayer player) {
        if (silent) {
            float pitch = verticalMode.getValue() == Vertical.OFF ? player.getXRot() : outPitch;
            RotationHandler.setSilent(outYaw, pitch, 10f, RotationHandler.PRIORITY_HIGH);
        }
    }

    private void apply(float yaw, float pitch, boolean silent, LocalPlayer player) {
        if (silent) {
            RotationHandler.setSilent(yaw, pitch, 10f, RotationHandler.PRIORITY_HIGH);
        } else {
            // Apply smoothly with mouse sensitivity quantization (GCD alignment)
            float mouseSensitivity = mc.options != null ? mc.options.sensitivity().get().floatValue() : 0.5f;
            float f = mouseSensitivity * 0.6f + 0.2f;
            float gcd = f * f * f * 8.0f * 0.15f;

            float deltaYaw = yaw - player.getYRot();
            float deltaPitch = pitch - player.getXRot();

            int stepsX = Math.round(deltaYaw / gcd);
            int stepsY = Math.round(deltaPitch / gcd);

            float fixedYaw = player.getYRot() + stepsX * gcd;
            float fixedPitch = Mth.clamp(player.getXRot() + stepsY * gcd, -90.0f, 90.0f);

            player.setYRot(fixedYaw);
            player.setXRot(fixedPitch);
            player.yHeadRot = fixedYaw;
            player.yBodyRot = fixedYaw;

            FreeLook freeLook = FreeLook.get();
            if (freeLook != null) freeLook.steerCamera(fixedYaw, fixedPitch);
        }
    }

    private void acquire(LivingEntity newTarget, long now) {
        target = newTarget;
        targetAcquiredAt = now;
        reactionEndTime = now + reactionDelay.getValue().longValue();
    }

    private void clearSession() {
        if (!pulling && target == null) return;
        pulling = false;
        target = null;
        yawVel = 0;
        pitchVel = 0;
        if (applyTo.getValue() == ApplyTo.SILENT) {
            RotationHandler.clearSilent();
        }
    }

    private boolean isActivated(LocalPlayer player) {
        switch (activation.getValue()) {
            case HOLD_KEY -> {
                if (!holdKey.isPressed()) return false;
            }
            case MOUSE_DOWN -> {
                if (!mc.options.keyAttack.isDown()) return false;
            }
        }
        if (requireMouseDown.getValue() && !mc.options.keyAttack.isDown()) return false;
        return true;
    }

    private LivingEntity findTarget(LocalPlayer player, Level level) {
        double rangeD = range.getValue();
        double fovD = fov.getValue();
        Vec3 eyes = player.getEyePosition();
        Vec3 look = player.getLookAngle();

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(null, player.getBoundingBox().inflate(rangeD))) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(living)) continue;

            Vec3 dir = living.getBoundingBox().getCenter().subtract(eyes).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(dir), -1.0, 1.0)));
            if (fovD > 0 && angle > fovD) continue;

            double score;
            switch (priority.getValue()) {
                case ANGLE -> score = angle;
                case LOWEST_HP -> score = living.getHealth();
                case HIGHEST_HP -> score = -living.getHealth();
                default -> score = player.distanceTo(living);
            }
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity.getHealth() <= 0) return false;
        if (entity == mc.player || entity == mc.getCameraEntity()) return false;
        if (AntiBot.isBot(entity)) return false;

        if (entity instanceof Player p) {
            if (!players.getValue()) return false;
            if (p.isCreative() || p.isSpectator()) return false;
            if (ignoreFriends.getValue() && FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            if (ignoreTeams.getValue()) {
                Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
                if (teams != null && teams.isTeammate(p)) return false;
            }
        } else if (!mobs.getValue()) {
            return false;
        }

        if (!invisible.getValue() && entity.isInvisible()) return false;
        if (!throughWalls.getValue() && !mc.player.hasLineOfSight(entity)) return false;

        return mc.player.distanceTo(entity) <= range.getValue();
    }

    public LivingEntity getTarget() {
        return target;
    }

    private float[] smoothDampAngle(float current, float target, float currentVelocity,
                                    float smoothTime, float maxSpeed, float deltaTime) {
        float diff = Mth.wrapDegrees(target - current);
        return smoothDamp(current, current + diff, currentVelocity, smoothTime, maxSpeed, deltaTime);
    }

    private float[] smoothDamp(float current, float target, float currentVelocity,
                                float smoothTime, float maxSpeed, float deltaTime) {
        smoothTime = Math.max(0.0001f, smoothTime);
        float num = 2.0f / smoothTime;
        float num2 = num * deltaTime;
        float num3 = 1.0f / (1.0f + num2 + 0.48f * num2 * num2 + 0.235f * num2 * num2 * num2);
        float num4 = current - target;
        float num5 = target;
        float num6 = maxSpeed * smoothTime;
        num4 = Mth.clamp(num4, -num6, num6);
        float target2 = current - num4;
        float num7 = (currentVelocity + num * num4) * deltaTime;
        currentVelocity = (currentVelocity - num * num7) * num3;
        float num8 = target2 + (num4 + num7) * num3;
        if (num5 - current > 0.0f == num8 > num5) {
            num8 = num5;
            currentVelocity = (num8 - num5) / deltaTime;
        }
        return new float[]{num8, currentVelocity};
    }
}
