package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.core.Holder;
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
    private final BooleanSetting autoBuff = new BooleanSetting("Auto Buff", "Throw speed/strength splashes when the buff is missing", true);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Return to the previous slot after using a potion", false);
    private final RangeSetting swapBackDelay = new RangeSetting("Swap Back Delay", 0.0, 500.0, 50.0, 100.0, 5.0);

    private final TimerUtil throwTimer = new TimerUtil();
    private final TimerUtil swapBackTimer = new TimerUtil();
    private int lastSpeedThrowTick = -1;
    private int lastStrengthThrowTick = -1;
    private int prevSlot = -1;

    public AutoPot() {
        super("AutoPot", "Intelligent potion usage: heals with instant health splashes and auto-buffs speed/strength", Category.COMBAT);
        aimMode.setVisibility(() -> throwPot.getValue());
        rotationSpeed.setVisibility(() -> aimMode.getValue() == AimMode.CAMERA);
        throwDelay.setVisibility(() -> throwPot.getValue());
        swapBackDelay.setVisibility(() -> swapBack.getValue());
        addSettings(angleCheck, fov, minHealth, throwPot, aimMode, rotationSpeed, throwDelay, autoBuff, swapBack, swapBackDelay);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        lastSpeedThrowTick = -1;
        lastStrengthThrowTick = -1;
        prevSlot = -1;
        throwTimer.reset();
        swapBackTimer.reset();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        handlePotions();
        handleAim();
    }

    private void handlePotions() {
        mainLogic();
        buffLogic();
        if (swapBack.getValue() && prevSlot != -1 && swapBackTimer.delay((float) swapBackDelay.getRandomValue())) {
            PacketUtils.setSelectedSlot(prevSlot);
            prevSlot = -1;
        }
    }

    private void mainLogic() {
        if (!shouldUseHealthPotion()) return;

        // Offhand instant health: no item swap needed.
        if (hasInstantHealthPotionInOffhand()) {
            usePotionFromOffhand();
        } else {
            int potionSlot = findInstantHealthPotionInHotbar();
            if (potionSlot != -1) {
                usePotionFromHotbar(potionSlot);
            }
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
                usePotionFromOffhand();
                lastSpeedThrowTick = mc.player.tickCount;
            } else {
                int potionSlot = findSpeedPotionInHotbar();
                if (potionSlot != -1 && usePotionFromHotbar(potionSlot)) {
                    lastSpeedThrowTick = mc.player.tickCount;
                }
            }
        }

        if (!mc.player.hasEffect(MobEffects.STRENGTH) && mc.player.tickCount > lastStrengthThrowTick) {
            if (hasStrengthPotionInOffhand()) {
                usePotionFromOffhand();
                lastStrengthThrowTick = mc.player.tickCount;
            } else {
                int potionSlot = findStrengthPotionInHotbar();
                if (potionSlot != -1 && usePotionFromHotbar(potionSlot)) {
                    lastStrengthThrowTick = mc.player.tickCount;
                }
            }
        }
    }

    private boolean shouldUseHealthPotion() {
        float targetPitch = (float) (90 - fov.getRandomValue());

        float effectivePitch;
        if (aimMode.getValue() == AimMode.SILENT) {
            effectivePitch = RotationHandler.getSilentPitch();
        } else {
            effectivePitch = mc.player.getXRot();
        }

        boolean pitchOk = !angleCheck.getValue() || effectivePitch >= targetPitch;

        return mc.player.onGround() && isLowHealth() && pitchOk;
    }

    private boolean usePotionFromHotbar(int potionSlot) {
        if (swapBack.getValue()) {
            if (prevSlot == -1) prevSlot = PacketUtils.getSelectedSlot();
        }
        PacketUtils.setSelectedSlot(potionSlot);
        swapBackTimer.reset();
        if (throwPot.getValue()) {
            throwPotion();
            return true;
        }
        return false;
    }

    private void throwPotion() {
        if (throwTimer.delay((float) throwDelay.getRandomValue())) {
            throwTimer.reset();
            ((IMinecraftAccessor) mc).invokeStartUseItem();
        }
    }

    private void usePotionFromOffhand() {
        if (throwPot.getValue()) throwPotion();
    }

    private void handleAim() {
        if (aimMode.getValue() == AimMode.OFF || !throwPot.getValue()) return;
        if (!hasAnyHealthPotion() || !isLowHealth()) return;

        float targetPitch = Math.max((float) (90 - fov.getRandomValue()), 89.9f);
        if (aimMode.getValue() == AimMode.SILENT) {
            RotationHandler.setSilent(mc.player.getYRot(), targetPitch, 450.0F, RotationHandler.PRIORITY_HIGHEST);
        } else {
            float step = Math.max(1.0f, rotationSpeed.getValue().floatValue() / 20.0f);
            float current = mc.player.getXRot();
            mc.player.setXRot(current < targetPitch
                    ? Math.min(targetPitch, current + step)
                    : Math.max(targetPitch, current - step));
        }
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
