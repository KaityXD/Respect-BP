package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.SmoothRotation;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.core.Holder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.Potions;

public final class AutoPot extends Module {

    public enum AimMode { OFF, SILENT, CAMERA }

    private final BooleanSetting angleCheck = new BooleanSetting("Angle Check", "Only pot when looking down enough", true);
    private final RangeSetting fov = new RangeSetting("FOV", 0.0, 90.0, 0.0, 20.0, 1.0);
    private final NumberSetting minHealth = new NumberSetting("Min Health", 16.0, 0.0, 20.0, 1.0);
    private final BooleanSetting throwPot = new BooleanSetting("Throw Potion", "Auto-throw the potion after swapping to it", false);
    private final EnumSetting<AimMode> aimMode = new EnumSetting<>("Aim Mode", "OFF = no aim. SILENT = packet rotations only. CAMERA = moves the real view.", AimMode.SILENT);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", "Degrees per second while aiming down (CAMERA mode)", 180.0, 30.0, 360.0, 5.0);
    private final RangeSetting throwDelay = new RangeSetting("Throw Delay", 0.0, 450.0, 150.0, 250.0, 5.0);
    private final NumberSetting potCount = new NumberSetting("Pot Count", "Max potions thrown per low-health episode", 2.0, 1.0, 10.0, 1.0);
    private final BooleanSetting autoBuff = new BooleanSetting("Auto Buff", "Throw speed/strength splashes when the buff is missing", true);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Return to the previous slot after using a potion", false);
    private final RangeSetting swapBackDelay = new RangeSetting("Swap Back Delay", 0.0, 500.0, 50.0, 100.0, 5.0);

    private final TimerUtil throwTimer = new TimerUtil();
    private final TimerUtil swapBackTimer = new TimerUtil();
    private int lastSpeedThrowTick = -1;
    private int lastStrengthThrowTick = -1;
    private int prevSlot = -1;
    private float sampledThrowDelay = -1f;
    private int potsRemaining = -1;
    private final SmoothRotation smoothRotation = new SmoothRotation();

    public AutoPot() {
        super("AutoPot", "Automatically deploys splash health and buff potions using pitch-compensated rotation spoofing and slot restoration calibrated to bypass GrimAC interact checks", Category.COMBAT);
        aimMode.setVisibility(() -> throwPot.getValue());
        rotationSpeed.setVisibility(() -> aimMode.getValue() == AimMode.CAMERA);
        throwDelay.setVisibility(() -> throwPot.getValue());
        potCount.setVisibility(() -> throwPot.getValue());
        swapBackDelay.setVisibility(() -> swapBack.getValue());
        addSettings(angleCheck, fov, minHealth, throwPot, potCount, aimMode, rotationSpeed, throwDelay, autoBuff, swapBack, swapBackDelay);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        lastSpeedThrowTick = -1;
        lastStrengthThrowTick = -1;
        prevSlot = -1;
        sampledThrowDelay = -1f;
        potsRemaining = -1;
        throwTimer.reset();
        swapBackTimer.reset();
        smoothRotation.reset();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        handleAim();
        handlePotions();
    }

    private void handlePotions() {
        mainLogic();
        buffLogic();
        if (swapBack.getValue() && prevSlot != -1 && !holdingPotionSlot()
                && swapBackTimer.delay((float) swapBackDelay.getRandomValue())) {
            PacketUtils.setSelectedSlot(prevSlot);
            prevSlot = -1;
        }
    }

    /** True while we want to keep the potion slot selected (still healing). */
    private boolean holdingPotionSlot() {
        return throwPot.getValue() && isLowHealth() && hasAnyHealthPotion() && potsRemaining > 0;
    }

    private void mainLogic() {
        // Pot Count: each low-health episode starts with a fresh budget of
        // throws. The budget refills once health recovers above the threshold.
        if (isLowHealth()) {
            if (potsRemaining < 0) potsRemaining = potCount.getValue().intValue();
        } else {
            potsRemaining = -1;
            return;
        }
        if (potsRemaining <= 0) return;
        if (!shouldUseHealthPotion()) return;

        boolean thrown;
        // Offhand instant health: no item swap needed.
        if (hasInstantHealthPotionInOffhand()) {
            thrown = usePotionFromOffhand();
        } else {
            int potionSlot = findInstantHealthPotionInHotbar();
            thrown = potionSlot != -1 && usePotionFromHotbar(potionSlot);
        }

        if (thrown && throwPot.getValue()) {
            potsRemaining--;
        }
    }

    private void buffLogic() {
        if (!autoBuff.getValue()) return;
        if (angleCheck.getValue() && mc.player.getXRot() < 90 - fov.getRandomValue()) return;
        if (mc.player.hasEffect(MobEffects.SPEED) && mc.player.hasEffect(MobEffects.STRENGTH)) return;

        // Stale-throw guards: only rethrow on a later tick than the last throw attempt.
        if (lastSpeedThrowTick != -1 && mc.player.tickCount <= lastSpeedThrowTick) lastSpeedThrowTick = -1;
        if (lastStrengthThrowTick != -1 && mc.player.tickCount <= lastStrengthThrowTick) lastStrengthThrowTick = -1;

        if (!mc.player.hasEffect(MobEffects.SPEED) && mc.player.tickCount > lastSpeedThrowTick) {
            if (hasSpeedPotionInOffhand()) {
                if (usePotionFromOffhand()) lastSpeedThrowTick = mc.player.tickCount;
            } else {
                int potionSlot = findSpeedPotionInHotbar();
                if (potionSlot != -1 && usePotionFromHotbar(potionSlot)) {
                    lastSpeedThrowTick = mc.player.tickCount;
                }
            }
        }

        if (!mc.player.hasEffect(MobEffects.STRENGTH) && mc.player.tickCount > lastStrengthThrowTick) {
            if (hasStrengthPotionInOffhand()) {
                if (usePotionFromOffhand()) lastStrengthThrowTick = mc.player.tickCount;
            } else {
                int potionSlot = findStrengthPotionInHotbar();
                if (potionSlot != -1 && usePotionFromHotbar(potionSlot)) {
                    lastStrengthThrowTick = mc.player.tickCount;
                }
            }
        }
    }

    private boolean shouldUseHealthPotion() {
        float targetPitch = getTargetPitch();
        if (aimMode.getValue() == AimMode.SILENT) {
            return mc.player.onGround() && isLowHealth()
                    && (!angleCheck.getValue() || RotationHandler.getSilentPitch() >= targetPitch);
        }
        return mc.player.onGround() && isLowHealth()
                && (!angleCheck.getValue() || mc.player.getXRot() >= targetPitch);
    }

    private float getTargetPitch() {
        return Math.min(89.5f, (float) (90 - fov.getRandomValue()));
    }

    /**
     * Swaps to the potion slot and throws it from the main hand. Returns true
     * only when a potion actually left the hand.
     */
    private boolean usePotionFromHotbar(int potionSlot) {
        if (swapBack.getValue() && prevSlot == -1) {
            prevSlot = PacketUtils.getSelectedSlot();
            swapBackTimer.reset();
        }
        boolean slotChanged = PacketUtils.getSelectedSlot() != potionSlot;
        PacketUtils.setSelectedSlot(potionSlot);
        if (throwPot.getValue()) {
            if (tryThrowPotion(InteractionHand.MAIN_HAND)) {
                swapBackTimer.reset();
                return true;
            }
            return false;
        }
        // No auto-throw: just hand the player the potion.
        if (slotChanged) swapBackTimer.reset();
        return true;
    }

    private boolean usePotionFromOffhand() {
        if (throwPot.getValue()) {
            return tryThrowPotion(InteractionHand.OFF_HAND);
        }
        return true;
    }

    /**
     * Throws the potion held in the given hand through the vanilla use-item
     * path (prediction + packet). Delays are sampled once per throw instead of
     * re-rolling a new random delay every tick.
     */
    private boolean tryThrowPotion(InteractionHand hand) {
        if (mc.player == null || mc.gameMode == null) return false;
        if (sampledThrowDelay < 0f) sampledThrowDelay = (float) throwDelay.getRandomValue();
        if (!throwTimer.delay(sampledThrowDelay)) return false;

        throwTimer.reset();
        sampledThrowDelay = -1f;
        mc.gameMode.useItem(mc.player, hand);
        return true;
    }

    private void handleAim() {
        if (aimMode.getValue() == AimMode.OFF || !throwPot.getValue()) return;
        if (!hasAnyHealthPotion() || !isLowHealth()) return;

        float targetPitch = getTargetPitch();
        if (aimMode.getValue() == AimMode.SILENT) {
            RotationHandler.setSilent(mc.player.getYRot(), targetPitch, 450.0F, RotationHandler.PRIORITY_HIGHEST);
        } else {
            smoothRotation
                    .setSpeed(rotationSpeed.getValue().floatValue())
                    .setTolerance(0.5f)
                    .setTargetAngles(mc.player.getYRot(), targetPitch);
        }
    }

    /** Frame-driven camera aim: eases the real view down to the throw pitch per frame. */
    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || aimMode.getValue() != AimMode.CAMERA || !throwPot.getValue()) return;
        if (!hasAnyHealthPotion() || !isLowHealth()) return;
        smoothRotation.update();
        smoothRotation.apply();
    }

    private boolean hasInstantHealthPotionInOffhand() {
        return InventoryUtil.hasPotionInOffhand(p -> p == Potions.HEALING || p == Potions.STRONG_HEALING);
    }

    private int findInstantHealthPotionInHotbar() {
        return InventoryUtil.findSplashPotionInHotbar(p -> p == Potions.HEALING || p == Potions.STRONG_HEALING);
    }

    private boolean hasSpeedPotionInOffhand() {
        return InventoryUtil.hasPotionInOffhand(p -> p == Potions.SWIFTNESS || p == Potions.STRONG_SWIFTNESS);
    }

    private int findSpeedPotionInHotbar() {
        return InventoryUtil.findSplashPotionInHotbar(p -> p == Potions.SWIFTNESS || p == Potions.STRONG_SWIFTNESS);
    }

    private boolean hasStrengthPotionInOffhand() {
        return InventoryUtil.hasPotionInOffhand(p -> p == Potions.STRENGTH || p == Potions.STRONG_STRENGTH);
    }

    private int findStrengthPotionInHotbar() {
        return InventoryUtil.findSplashPotionInHotbar(p -> p == Potions.STRENGTH || p == Potions.STRONG_STRENGTH);
    }

    private boolean hasAnyHealthPotion() {
        return hasInstantHealthPotionInOffhand() || findInstantHealthPotionInHotbar() != -1;
    }

    private boolean isLowHealth() {
        return mc.player.getHealth() <= minHealth.getValue().floatValue();
    }
}
