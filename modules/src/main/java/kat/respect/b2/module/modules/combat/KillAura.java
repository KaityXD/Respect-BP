package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.killaura.AuraTargetFinder;
import kat.respect.b2.module.modules.combat.killaura.AutoBlockHandler;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.MLRotationEngine;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;

public class KillAura extends Module {

    public enum PriorityMode {
        DISTANCE, LOWEST_HP, HIGHEST_HP
    }

    public enum AimMode {
        NORMAL, ML_BASED
    }

    public enum TargetPointMode {
        CLOSEST, NEAREST_VECTOR, CENTER
    }

    public enum AutoBlockMode {
        NONE, VANILLA, PACKET, HYPIXEL_NCP, SWAP, SPOOF, DELAYED, POST_ATTACK
    }

    public enum AttackMode {
        CPS, COOLDOWN
    }

    private final EnumSetting<AttackMode> attackMode = new EnumSetting<>("Attack Mode", "Attack timing: 1.8.9 CPS or 1.9+ Cooldown.", AttackMode.CPS);
    private final NumberSetting minCps = new NumberSetting("Min CPS", "Minimum clicks per second in CPS mode.", 8.0, 1.0, 20.0, 0.5);
    private final NumberSetting maxCps = new NumberSetting("Max CPS", "Maximum clicks per second in CPS mode.", 12.0, 1.0, 20.0, 0.5);

    private final EnumSetting<PriorityMode> targetPriority = new EnumSetting<>("Priority", "Target selection priority sorting.", PriorityMode.DISTANCE);
    private final NumberSetting range = new NumberSetting("Range", "", 4.5, 1.0, 6.0, 0.1);
    private final NumberSetting lookRange = new NumberSetting("Look Range", "The range at which the client starts rotating to look at targets.", 5.5, 1.0, 8.0, 0.1);
    private final NumberSetting wallRange = new NumberSetting("Wall Range", "", 3.5, 1.0, 6.0, 0.1);
    private final BooleanSetting crits = new BooleanSetting("Crits", "", true);
    private final BooleanSetting keepSprint = new BooleanSetting("Keep Sprint", "Keep sprinting velocity when attacking targets.", true);
    private final BooleanSetting targetsMobs = new BooleanSetting("Mobs", "", false);
    private final BooleanSetting sameTarget = new BooleanSetting("Same Target", "Attack the shared target locked by other combat modules", false);
    private final BooleanSetting webCheck = new BooleanSetting("Web Check", "Skip targets standing inside cobwebs", true);
    private final EnumSetting<kat.respect.b2.util.CombatTargetUtil.Obstruction> obstruction = new EnumSetting<>("Obstruction",
            "Skip targets covered by another hitbox (end crystals, boats, ...)", kat.respect.b2.util.CombatTargetUtil.Obstruction.CRYSTALS);
    private final EnumSetting<AutoBlockMode> autoBlockMode = new EnumSetting<>("Autoblock Mode", "Autoblock mode for combat.", AutoBlockMode.NONE);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotations interpolation speed.", 1.0, 0.1, 10.0, 0.1);
    private final EnumSetting<AimMode> aimMode = new EnumSetting<>("Aim Mode", "Normal uses smooth-damp. ML Based uses a session-unique behavioral profile.", AimMode.NORMAL);
    private final EnumSetting<TargetPointMode> targetPointMode = new EnumSetting<>("Aim Point", "Method to select the target coordinate inside the hitbox.", TargetPointMode.NEAREST_VECTOR);
    private final BooleanSetting autoF5 = new BooleanSetting("Auto F5", "Switch camera to third person when attacking.", false);
    private final BooleanSetting noCombatDelay = new BooleanSetting("No Combat Delay", "Removes swing/hit click delay by resetting miss time.", true);

    private final MLRotationEngine mlEngine = new MLRotationEngine();
    private static final Minecraft mc = Minecraft.getInstance();
    public static volatile LivingEntity target = null;

    private boolean f5Active = false;
    private CameraType savedCamera = CameraType.FIRST_PERSON;

    private long lastAttackTime = 0L;
    private long nextAttackDelayMs = 0L;

    private final AutoBlockHandler autoBlockHandler = new AutoBlockHandler(this);
    private final AuraTargetFinder targetFinder = new AuraTargetFinder(this);

    public KillAura() {
        super("KillAura", "attack enemy that come close", Category.COMBAT);
        addSettings(
                attackMode, minCps, maxCps,
                targetPriority, range, lookRange, wallRange,
                crits, keepSprint, targetsMobs, sameTarget, webCheck, obstruction, autoBlockMode,
                aimSpeed, aimMode, targetPointMode, autoF5, noCombatDelay
        );
    }

    public float getAimSpeed() {
        return aimSpeed.getValue().floatValue();
    }

    public AutoBlockMode getAutoBlockMode() {
        return autoBlockMode.getValue();
    }

    @Override
    protected void onEnable() {
        mlEngine.reset();
        autoBlockHandler.reset();
        lastAttackTime = System.currentTimeMillis();
        nextAttackDelayMs = 0L;
    }

    @Override
    protected void onDisable() {
        RotationHandler.clearSilent();
        if (mc.player != null) {
            autoBlockHandler.stopBlock(mc.player);
        }
        restoreCamera();
        target = null;
        autoBlockHandler.reset();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (!isEnabled()) return;
        LocalPlayer player = mc.player;
        Level level = mc.level;

        boolean isMining = mc.gameMode != null && mc.gameMode.isDestroying();
        boolean isEatingOrDrinking = isConsumingHeroin(player);

        if (player == null || level == null || mc.screen != null || isMining || isEatingOrDrinking || player.isFallFlying()) {
            if (player != null && autoBlockHandler.isBlocking()) {
                autoBlockHandler.stopBlock(player);
            }
            target = null;
            return;
        }

        if (noCombatDelay.getValue()) {
            ((IMinecraftAccessor) mc).setMissTime(0);
        }

        if (event.getState() == MotionEvent.State.PRE) {
            CrystalAura crystalAura = ModuleManager.INSTANCE.getModule(CrystalAura.class);
            if (crystalAura != null && crystalAura.isEnabled() && crystalAura.isActivelyWorking()) {
                if (autoBlockHandler.isBlocking()) {
                    autoBlockHandler.stopBlock(player);
                }
                LivingEntity caTarget = crystalAura.getCurrentTarget();
                if (caTarget != null) {
                    target = caTarget;
                }
                updateF5(false);
                return;
            }

            target = targetFinder.findOptimalTarget(player, level);
            LivingEntity currentTarget = target;

            if (currentTarget != null && targetFinder.isValidTarget(player, currentTarget, lookRange.getValue())) {
                autoBlockHandler.handleAutoBlockPre(player);

                float[] rawRotations = targetFinder.calculateAdvancedRotations(player, currentTarget);
                float[] finalRotations;
                float silentSpeed;

                if (aimMode.getValue() == AimMode.ML_BASED) {
                    float[] mlResult = mlEngine.computeTick(
                            rawRotations[0], rawRotations[1],
                            player.getYRot(), player.getXRot()
                    );
                    finalRotations = targetFinder.applyGCDMouseFix(player.getYRot(), player.getXRot(), mlResult[0], mlResult[1]);
                    silentSpeed = mlResult[2] * getAimSpeed();
                } else {
                    finalRotations = targetFinder.applyGCDMouseFix(player.getYRot(), player.getXRot(), rawRotations[0], rawRotations[1]);
                    silentSpeed = getAimSpeed();
                }

                RotationHandler.setSilent(finalRotations[0], finalRotations[1], silentSpeed);

                boolean attacked = false;
                if (targetFinder.isAttackable(player, currentTarget, range.getValue()) && canAttack(player)) {
                    if (crits.getValue() && !player.onGround() && !isLegitCritState(player)) {
                        autoBlockHandler.handleAutoBlockPost(player, false);
                        updateF5(true);
                        return;
                    }

                    float silentYaw = RotationHandler.getSilentYaw();
                    float silentPitch = RotationHandler.getSilentPitch();
                    float yawDeviation = Math.abs(RotationHandler.getAngleDifference(silentYaw, rawRotations[0]));
                    float pitchDeviation = Math.abs(silentPitch - rawRotations[1]);

                    boolean aimed = (yawDeviation <= 55.0f && pitchDeviation <= 55.0f) || silentSpeed >= 9.9f;

                    if (aimed) {
                        if (autoBlockMode.getValue() == AutoBlockMode.HYPIXEL_NCP || autoBlockMode.getValue() == AutoBlockMode.VANILLA) {
                            autoBlockHandler.stopBlock(player);
                        }

                        boolean wasSprinting = player.isSprinting();
                        if (mc.gameMode != null) {
                            mc.gameMode.attack(player, currentTarget);
                            player.swing(InteractionHand.MAIN_HAND);
                        }
                        if (keepSprint.getValue() && wasSprinting) {
                            player.setSprinting(true);
                        }
                        recordAttackSuccess();
                        attacked = true;
                    }
                }

                autoBlockHandler.handleAutoBlockPost(player, attacked);
                updateF5(true);
            } else {
                autoBlockHandler.stopBlock(player);
                updateF5(false);
            }
        }
    }

    private boolean isConsumingHeroin(LocalPlayer player) {
        if (player.isUsingItem()) {
            ItemUseAnimation anim = player.getUseItem().getItem().getUseAnimation(player.getUseItem());
            if (anim == ItemUseAnimation.EAT || anim == ItemUseAnimation.DRINK) {
                return true;
            }
        }

        if (mc.options.keyUse.isDown()) {
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack stack = player.getItemInHand(hand);
                if (!stack.isEmpty()) {
                    ItemUseAnimation anim = stack.getItem().getUseAnimation(stack);
                    if (anim == ItemUseAnimation.EAT || anim == ItemUseAnimation.DRINK) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void updateF5(boolean attacking) {
        if (!autoF5.getValue()) {
            if (f5Active) restoreCamera();
            return;
        }

        if (attacking && !f5Active) {
            savedCamera = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            f5Active = true;
        } else if (!attacking && f5Active) {
            restoreCamera();
        }
    }

    private void restoreCamera() {
        if (f5Active) {
            mc.options.setCameraType(savedCamera);
            f5Active = false;
        }
    }

    private boolean canAttack(LocalPlayer player) {
        if (attackMode.getValue() == AttackMode.COOLDOWN) {
            return player.getAttackStrengthScale(0.0F) >= 1.0F;
        } else {
            long now = System.currentTimeMillis();
            return now - lastAttackTime >= nextAttackDelayMs;
        }
    }

    private void recordAttackSuccess() {
        long now = System.currentTimeMillis();
        lastAttackTime = now;
        if (attackMode.getValue() == AttackMode.CPS) {
            double min = minCps.getValue().doubleValue();
            double max = maxCps.getValue().doubleValue();
            if (min > max) {
                double temp = min;
                min = max;
                max = temp;
            }
            double targetCps = min + Math.random() * (max - min);
            nextAttackDelayMs = (long) (1000.0 / Math.max(0.1, targetCps));
        }
    }

    private boolean isLegitCritState(LocalPlayer player) {
        return !player.onGround() && player.getDeltaMovement().y < 0 && !player.onClimbable() && !player.isInWater() && !player.isInLava();
    }

    public EnumSetting<PriorityMode> getTargetPriority() { return targetPriority; }
    public NumberSetting getRange() { return range; }
    public NumberSetting getLookRange() { return lookRange; }
    public NumberSetting getWallRange() { return wallRange; }
    public BooleanSetting getTargetsMobs() { return targetsMobs; }
    public BooleanSetting getSameTarget() { return sameTarget; }
    public BooleanSetting getWebCheck() { return webCheck; }
    public EnumSetting<kat.respect.b2.util.CombatTargetUtil.Obstruction> getObstruction() { return obstruction; }
    public EnumSetting<TargetPointMode> getTargetPointMode() { return targetPointMode; }
}
