package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.KineticHitEvent;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.automace.AutoMaceTargeting;
import kat.respect.b2.module.modules.combat.automace.RocketDiveHandler;
import kat.respect.b2.module.modules.combat.automace.ShieldBreakHandler;
import kat.respect.b2.module.modules.combat.automace.SpearDtapHandler;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.MLRotationEngine;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;

public class AutoMace extends Module {

    public enum Mode { SILENT, LEGIT }
    public enum ShieldMode { NONE, STUN_SLAM, DRAIN }
    public enum AimMode { NORMAL, ML_BASED }
    public enum TargetPointMode { CLOSEST, NEAREST_VECTOR, CENTER }
    public enum PriorityMode { DISTANCE, LOWEST_HP, HIGHEST_HP }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Targeting mode", Mode.SILENT);
    private final EnumSetting<PriorityMode> targetPriority = new EnumSetting<>("Priority", "Target selection priority sorting", PriorityMode.DISTANCE);
    private final NumberSetting range = new NumberSetting("Range", "Targeting range", 5.0, 1.0, 10.0, 0.1);
    private final NumberSetting aimRange = new NumberSetting("Aim Range", "The range at which the client starts rotating to look at targets", 5.5, 1.0, 10.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", "Targeting field of view limit in degrees (360 = off)", 360.0, 5.0, 360.0, 5.0);
    private final BooleanSetting sameTarget = new BooleanSetting("Same Target", "Slam the shared target locked by other combat modules", false);
    private final EnumSetting<AimMode> aimMode = new EnumSetting<>("Aim Mode", "Rotation mode", AimMode.NORMAL);
    private final EnumSetting<TargetPointMode> targetPointMode = new EnumSetting<>("Aim Point", "Hitbox target point", TargetPointMode.NEAREST_VECTOR);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotations interpolation speed", 1.0, 0.1, 20.0, 0.1);

    private final EnumSetting<ShieldMode> shieldMode = new EnumSetting<>("Shield Break", "How to handle shields", ShieldMode.NONE);
    private final BooleanSetting fastStunSlam = new BooleanSetting("Fast Stun Slam", "Perform Axe shield break and Mace swap instantly in the same tick", true);
    private final NumberSetting stunSlamDelay = new NumberSetting("Stun Slam Delay", "Delay between Axe and Mace hit (ms)", 0.0, 0.0, 300.0, 5.0);
    private final BooleanSetting directPackets = new BooleanSetting("Direct Packets", "Bypass vanilla click cooldowns with direct attack packets", true);
    private final NumberSetting minFallDistance = new NumberSetting("Min Fall Distance", "Blocks fallen before attacking", 3.0, 1.0, 10.0, 0.5);
    private final BooleanSetting checkFalling = new BooleanSetting("Check Falling", "Only attack when falling", true);
    private final NumberSetting densityThreshold = new NumberSetting("Density Threshold", "Fall distance to prioritize Density over Breach", 5.0, 1.0, 20.0, 0.5);
    private final RangeSetting reactionDelay = new RangeSetting("Reaction Delay", 0.0, 500.0, 50.0, 150.0, 10.0);
    private final RangeSetting drainClicks = new RangeSetting("Drain Clicks/Tick", 1.0, 20.0, 5.0, 10.0, 1.0);

    private final BooleanSetting autoRocket = new BooleanSetting("Auto Rocket", "Automatically use fireworks to chase and slam targets", false);
    private final BooleanSetting rocketLoop = new BooleanSetting("Rocket Loop", "Loop the rocket dive until target is lost", false);
    private final NumberSetting rocketTargetRange = new NumberSetting("Rocket Target Range", "Max range to search rocket targets", 48.0, 8.0, 128.0, 1.0);
    private final NumberSetting rocketAttackRange = new NumberSetting("Rocket Attack Range", "Range to attack during rocket dive", 4.0, 2.5, 6.0, 0.1);
    private final NumberSetting rocketSnapFov = new NumberSetting("Rocket Snap FOV", "FOV limit for rocket target selection", 360.0, 10.0, 360.0, 1.0);
    private final NumberSetting rocketHeightAboveTarget = new NumberSetting("Rocket Height Above Target", "How high above target to climb", 8.0, 0.0, 30.0, 0.5);
    private final NumberSetting rocketFireworkDelay = new NumberSetting("Rocket Firework Delay", "Min delay between firework uses", 650.0, 100.0, 2500.0, 25.0);
    private final NumberSetting rocketDropDelay = new NumberSetting("Rocket Drop Delay", "Delay between dropping elytra and attacking", 120.0, 0.0, 1000.0, 10.0);
    private final NumberSetting rocketAttackDelay = new NumberSetting("Rocket Attack Delay", "Delay between rocket dive attacks", 100.0, 0.0, 500.0, 10.0);
    private final NumberSetting rocketReequipDelay = new NumberSetting("Rocket Re-equip Delay", "Delay before re-equipping elytra", 150.0, 0.0, 1000.0, 10.0);
    private final NumberSetting rocketGlideDelay = new NumberSetting("Rocket Glide Delay", "Delay before trying to glide", 100.0, 0.0, 1000.0, 10.0);
    private final NumberSetting rocketAimOffset = new NumberSetting("Rocket Aim Offset", "Dive at a point this far in front of the target instead of dead center", 1.5, 0.0, 4.0, 0.1);
    private final BooleanSetting rocketJuice = new BooleanSetting("Rocket Juice", "Reuse remaining firework boost (duration 3) to chain hits without another rocket", true);
    private final BooleanSetting rocketPathfind = new BooleanSetting("Rocket Pathfind", "Steer around blocks blocking the dive path", true);
    private final BooleanSetting rocketRecover = new BooleanSetting("Rocket Recover", "Re-jump and re-glide if you hit the ground mid-combo (ping)", true);

    private final BooleanSetting targetPlayers = new BooleanSetting("Target Players", "Attack players", true);
    private final BooleanSetting targetMobs = new BooleanSetting("Target Mobs", "Attack mobs", false);
    private final BooleanSetting webCheck = new BooleanSetting("Web Check", "Skip targets standing inside cobwebs", true);
    private final EnumSetting<kat.respect.b2.util.CombatTargetUtil.Obstruction> obstruction = new EnumSetting<>("Obstruction",
            "Skip targets covered by another hitbox (end crystals, boats, ...)", kat.respect.b2.util.CombatTargetUtil.Obstruction.CRYSTALS);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", "Switch to Mace automatically", true);
    private final BooleanSetting stayOnMace = new BooleanSetting("Stay on Mace", "Keep mace equipped after attack", false);
    private final BooleanSetting swapBackOnHit = new BooleanSetting("Swap Back on Hit", "Restore the previous slot right after the hit instead of waiting to land", true);
    private final BooleanSetting retrySlam = new BooleanSetting("Retry Slam", "Re-attack the target shortly after a mace hit while still falling (mid-air slam combos)", true);
    private final NumberSetting retryDelay = new NumberSetting("Retry Delay", "Delay (ms) after a mace hit before retrying", 250.0, 0.0, 1000.0, 25.0);

    private final BooleanSetting spearDtap = new BooleanSetting("Spear Mace Dtap", "While you hold right click to charge a spear, wait for the server-confirmed spear damage tick, then swap to the best mace and attack in the same tick on the next tick", false);

    private double fallStartY = -1;
    private boolean isFalling = false;
    private boolean maceHit = false;
    private int savedSlot = -1;
    private long lastMaceHitTime = 0L;
    private long swapBackAt = 0L;

    private static boolean autoAttacking = false;

    private long targetTime = 0L;
    private boolean wasTargetingLastFrame = false;
    private long currentReactionDelay = 0L;
    private long lastAttackTime = 0L;

    private final MLRotationEngine mlEngine = new MLRotationEngine();
    private final RocketDiveHandler rocketDiveHandler = new RocketDiveHandler(this);
    private final ShieldBreakHandler shieldBreakHandler = new ShieldBreakHandler(this);
    private final AutoMaceTargeting targeting = new AutoMaceTargeting(this);
    private final SpearDtapHandler spearDtapHandler = new SpearDtapHandler(this, shieldBreakHandler, targeting);

    public AutoMace() {
        super("AutoMace", "killaura but for mace", Category.COMBAT);

        rocketLoop.setVisibility(autoRocket::getValue);
        rocketTargetRange.setVisibility(autoRocket::getValue);
        rocketAttackRange.setVisibility(autoRocket::getValue);
        rocketSnapFov.setVisibility(autoRocket::getValue);
        rocketHeightAboveTarget.setVisibility(autoRocket::getValue);
        rocketFireworkDelay.setVisibility(autoRocket::getValue);
        rocketDropDelay.setVisibility(autoRocket::getValue);
        rocketAttackDelay.setVisibility(autoRocket::getValue);
        rocketReequipDelay.setVisibility(autoRocket::getValue);
        rocketGlideDelay.setVisibility(autoRocket::getValue);
        rocketAimOffset.setVisibility(autoRocket::getValue);
        rocketJuice.setVisibility(autoRocket::getValue);
        rocketPathfind.setVisibility(autoRocket::getValue);
        rocketRecover.setVisibility(autoRocket::getValue);

        addSettings(mode, targetPriority, range, aimRange, fov, sameTarget, aimMode, targetPointMode, aimSpeed, checkFalling, minFallDistance, densityThreshold, autoRocket, rocketLoop, rocketTargetRange, rocketAttackRange, rocketSnapFov, rocketHeightAboveTarget, rocketFireworkDelay, rocketDropDelay, rocketAttackDelay, rocketReequipDelay, rocketGlideDelay, rocketAimOffset, rocketJuice, rocketPathfind, rocketRecover, shieldMode, fastStunSlam, stunSlamDelay, directPackets, reactionDelay, drainClicks, targetPlayers, targetMobs, webCheck, obstruction, autoSwitch, stayOnMace, swapBackOnHit, retrySlam, retryDelay, spearDtap);
    }

    @Override
    protected void onEnable() {
        resetFall();
        rocketDiveHandler.resetDive(false);
        savedSlot = -1;
        wasTargetingLastFrame = false;
        lastAttackTime = 0L;
        lastMaceHitTime = 0L;
        swapBackAt = 0L;
        mlEngine.reset();
        spearDtapHandler.reset();
        shieldBreakHandler.reset();
    }

    @Override
    protected void onDisable() {
        if (!stayOnMace.getValue() && savedSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(savedSlot);
        }
        spearDtapHandler.onDisable();
        rocketDiveHandler.resetDive(true);
        resetFall();
        shieldBreakHandler.reset();
        lastMaceHitTime = 0L;
        swapBackAt = 0L;
        RotationHandler.clearSilent();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) return;

        SafeAnchor safeAnchor = ModuleManager.INSTANCE.getModule(SafeAnchor.class);
        if (safeAnchor != null && safeAnchor.isEnabled() && safeAnchor.isMacroActive()) {
            return;
        }

        MaceSwap maceSwap = ModuleManager.INSTANCE.getModule(MaceSwap.class);
        if (maceSwap != null && maceSwap.isEnabled() && maceSwap.isStunSlamInProgress()) {
            return;
        }

        updateFall();

        if (swapBackAt != 0L && !stayOnMace.getValue() && savedSlot != -1
                && System.currentTimeMillis() >= swapBackAt) {
            PacketUtils.setSelectedSlot(savedSlot);
            savedSlot = -1;
            swapBackAt = 0L;
        }

        spearDtapHandler.onMotionPre();

        if (autoRocket.getValue()) {
            rocketDiveHandler.handleDive();
        } else if (!rocketDiveHandler.isIdle()) {
            rocketDiveHandler.resetDive(true);
        }

        if (autoRocket.getValue() && !rocketDiveHandler.isIdle()) {
            return;
        }

        if (mc.player.isFallFlying()) {
            wasTargetingLastFrame = false;
            return;
        }

        if (shieldBreakHandler.findAnyMaceSlot() == -1) {
            wasTargetingLastFrame = false;
            return;
        }

        double fallDist = fallStartY == -1 ? 0 : Math.max(0, fallStartY - mc.player.getY());

        if (!checkFalling.getValue() && maceHit && mc.player.getAttackStrengthScale(0.0F) >= 1.0F) {
            maceHit = false;
            shieldBreakHandler.setSlamState(0);
        }

        if (checkFalling.getValue()) {
            if (!isFalling || mc.player.getDeltaMovement().y >= -0.1) {
                wasTargetingLastFrame = false;
                return;
            }

            if (fallDist < minFallDistance.getValue().floatValue()) {
                wasTargetingLastFrame = false;
                return;
            }
        }

        Entity target;
        if (mode.getValue() == Mode.LEGIT) {
            target = mc.crosshairPickEntity;
            if (!targeting.isAttackable(target)) {
                wasTargetingLastFrame = false;
                return;
            }
        } else {
            target = targeting.findOptimalTarget();
            if (target != null) {
                float[] rawRotations = targeting.calculateAdvancedRotations(mc.player, target);
                float[] finalRotations;
                float silentSpeed;

                if (aimMode.getValue() == AimMode.ML_BASED) {
                    float[] mlResult = mlEngine.computeTick(rawRotations[0], rawRotations[1], mc.player.getYRot(), mc.player.getXRot());
                    finalRotations = targeting.applyGCDMouseFix(mc.player.getYRot(), mc.player.getXRot(), mlResult[0], mlResult[1]);
                    silentSpeed = mlResult[2] * aimSpeed.getValue().floatValue();
                } else {
                    finalRotations = targeting.applyGCDMouseFix(mc.player.getYRot(), mc.player.getXRot(), rawRotations[0], rawRotations[1]);
                    silentSpeed = aimSpeed.getValue().floatValue();
                }

                if (mode.getValue() == Mode.SILENT) {
                    silentSpeed = 10.0f;
                }
                RotationHandler.setSilent(finalRotations[0], finalRotations[1], silentSpeed);

                float silentYaw = RotationHandler.getSilentYaw();
                float silentPitch = RotationHandler.getSilentPitch();
                float yawDeviation = Math.abs(RotationHandler.getAngleDifference(silentYaw, rawRotations[0]));
                float pitchDeviation = Math.abs(silentPitch - rawRotations[1]);

                boolean aimed = (yawDeviation <= 55.0f && pitchDeviation <= 55.0f) || silentSpeed >= 9.9f || mode.getValue() == Mode.SILENT;
                if (!aimed) {
                    return;
                }

                if (mc.player.distanceTo(target) > range.getValue()) {
                    wasTargetingLastFrame = false;
                    return;
                }
            } else {
                wasTargetingLastFrame = false;
                return;
            }
        }

        if (target != null) {
            if (!wasTargetingLastFrame) {
                targetTime = System.currentTimeMillis();
                currentReactionDelay = (long) (reactionDelay.getMinValue() + Math.random() * (reactionDelay.getMaxValue() - reactionDelay.getMinValue()));
                wasTargetingLastFrame = true;
            }

            if (maceHit && retrySlam.getValue()
                    && isFalling && mc.player.getDeltaMovement().y < -0.1
                    && fallDist >= minFallDistance.getValue().floatValue()
                    && mc.player.getAttackStrengthScale(0.0F) >= 0.9F
                    && System.currentTimeMillis() - lastMaceHitTime >= retryDelay.getValue().longValue()) {
                maceHit = false;
                shieldBreakHandler.setSlamState(0);
            }

            if (System.currentTimeMillis() - targetTime >= currentReactionDelay) {
                handleMaceAttack(target, fallDist);
            }
        }
    }

    @EventHandler
    public void onKineticHit(KineticHitEvent event) {
        spearDtapHandler.onKineticHit(event);
    }

    private void updateFall() {
        boolean onGround = mc.player.onGround();
        double currentY = mc.player.getY();
        double yVel = mc.player.getDeltaMovement().y;

        if (onGround) {
            if (isFalling) {
                resetFall();
            }

            if (!stayOnMace.getValue() && savedSlot != -1) {
                PacketUtils.setSelectedSlot(savedSlot);
                savedSlot = -1;
                swapBackAt = 0L;
            }
            return;
        }

        if (fallStartY == -1 || currentY > fallStartY) {
            fallStartY = currentY;
        }

        if (yVel > 0.05) {
            if (maceHit) {
                maceHit = false;
                shieldBreakHandler.setSlamState(0);
                wasTargetingLastFrame = false;
            }
        } else if (yVel < -0.05) {
            if (!isFalling) {
                isFalling = true;
                maceHit = false;
                shieldBreakHandler.setSlamState(0);
            }
        }
    }

    private void resetFall() {
        isFalling = false;
        fallStartY = -1;
        maceHit = false;
        shieldBreakHandler.setSlamState(0);
    }

    public void executeAttack(Entity target) {
        autoAttacking = true;
        try {
            if (mc.gameMode != null && mc.player != null) {
                mc.gameMode.attack(mc.player, target);
                mc.player.swing(InteractionHand.MAIN_HAND);
            }
        } finally {
            autoAttacking = false;
        }
    }

    public static boolean isAutoAttacking() {
        return autoAttacking;
    }

    public boolean isFallSlamActive() {
        if (mc.player == null) return false;
        if (mc.player.onGround() || mc.player.isFallFlying() || mc.player.getDeltaMovement().y >= -0.1) return false;
        double fallDist = fallStartY == -1 ? 0 : Math.max(0, fallStartY - mc.player.getY());
        return fallDist >= minFallDistance.getValue().floatValue();
    }

    private void handleMaceAttack(Entity target, double fallDist) {
        if (mc.gameMode == null) return;

        if (shieldBreakHandler.handleShieldBreak(target, fallDist)) {
            return;
        }

        if (!shieldBreakHandler.hasMace() && !maceHit) {
            if (savedSlot == -1) savedSlot = PacketUtils.getSelectedSlot();
            if (autoSwitch.getValue()) {
                shieldBreakHandler.switchToAppropriateMace(fallDist);
            }
        }

        if (shieldBreakHandler.hasMace() && !maceHit) {
            executeAttack(target);
            registerMaceHit();
        }
    }

    public void registerMaceHit() {
        maceHit = true;
        long now = System.currentTimeMillis();
        lastMaceHitTime = now;
        if (!stayOnMace.getValue() && swapBackOnHit.getValue()) {
            swapBackAt = now + 50L;
        }
    }

    public ShieldMode getShieldMode() {
        return shieldMode.getValue();
    }

    public EnumSetting<ShieldMode> getShieldModeSetting() {
        return shieldMode;
    }
    public EnumSetting<Mode> getMode() { return mode; }
    public NumberSetting getRange() { return range; }
    public NumberSetting getAimRange() { return aimRange; }
    public NumberSetting getFov() { return fov; }
    public BooleanSetting getSameTarget() { return sameTarget; }
    public EnumSetting<AimMode> getAimMode() { return aimMode; }
    public EnumSetting<TargetPointMode> getTargetPointMode() { return targetPointMode; }
    public NumberSetting getAimSpeed() { return aimSpeed; }
    public BooleanSetting getFastStunSlam() { return fastStunSlam; }
    public NumberSetting getStunSlamDelay() { return stunSlamDelay; }
    public BooleanSetting getDirectPackets() { return directPackets; }
    public NumberSetting getMinFallDistance() { return minFallDistance; }
    public BooleanSetting getCheckFalling() { return checkFalling; }
    public NumberSetting getDensityThreshold() { return densityThreshold; }
    public RangeSetting getReactionDelay() { return reactionDelay; }
    public RangeSetting getDrainClicks() { return drainClicks; }
    public BooleanSetting getAutoRocket() { return autoRocket; }
    public BooleanSetting getRocketLoop() { return rocketLoop; }
    public NumberSetting getRocketTargetRange() { return rocketTargetRange; }
    public NumberSetting getRocketAttackRange() { return rocketAttackRange; }
    public NumberSetting getRocketSnapFov() { return rocketSnapFov; }
    public NumberSetting getRocketHeightAboveTarget() { return rocketHeightAboveTarget; }
    public NumberSetting getRocketFireworkDelay() { return rocketFireworkDelay; }
    public NumberSetting getRocketDropDelay() { return rocketDropDelay; }
    public NumberSetting getRocketAttackDelay() { return rocketAttackDelay; }
    public NumberSetting getRocketReequipDelay() { return rocketReequipDelay; }
    public NumberSetting getRocketGlideDelay() { return rocketGlideDelay; }
    public NumberSetting getRocketAimOffset() { return rocketAimOffset; }
    public BooleanSetting getRocketJuice() { return rocketJuice; }
    public BooleanSetting getRocketPathfind() { return rocketPathfind; }
    public BooleanSetting getRocketRecover() { return rocketRecover; }
    public BooleanSetting getTargetPlayers() { return targetPlayers; }
    public BooleanSetting getTargetMobs() { return targetMobs; }
    public BooleanSetting getWebCheck() { return webCheck; }
    public EnumSetting<kat.respect.b2.util.CombatTargetUtil.Obstruction> getObstruction() { return obstruction; }
    public BooleanSetting getAutoSwitch() { return autoSwitch; }
    public BooleanSetting getStayOnMace() { return stayOnMace; }
    public BooleanSetting getSwapBackOnHit() { return swapBackOnHit; }
    public BooleanSetting getRetrySlam() { return retrySlam; }
    public NumberSetting getRetryDelay() { return retryDelay; }
    public BooleanSetting getSpearDtap() { return spearDtap; }
    public EnumSetting<PriorityMode> getTargetPriority() { return targetPriority; }

    public RocketDiveHandler getRocketDiveHandler() { return rocketDiveHandler; }
    public ShieldBreakHandler getShieldBreakHandler() { return shieldBreakHandler; }
    public AutoMaceTargeting getTargeting() { return targeting; }

    public int getSavedSlot() { return savedSlot; }
    public void setSavedSlot(int slot) { this.savedSlot = slot; }
    public boolean isMaceHit() { return maceHit; }
}
