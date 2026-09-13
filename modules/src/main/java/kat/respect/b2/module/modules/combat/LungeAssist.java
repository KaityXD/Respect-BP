package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.KeyEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.lwjgl.glfw.GLFW;

import java.util.Optional;

public final class LungeAssist extends Module {

    public enum HoldToUse {
        OFF,
        USE,
        LUNGE,
        BOTH
    }

    private static final long LUNGE_CHARGE_TIMEOUT_MS = 1000L;

    private final KeySetting triggerKey = new KeySetting("Trigger Key", GLFW.GLFW_KEY_UNKNOWN);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final EnumSetting<HoldToUse> holdToUse = new EnumSetting<>("Hold To Use",
            "OFF = press to lunge. USE = tap to lunge, hold to charge the spear. LUNGE = hold to re-lunge once the switched-back item cooldown finishes",
            HoldToUse.OFF);
    private final NumberSetting holdDelay = new NumberSetting("Hold Delay",
            "How long to hold the trigger before USE mode starts charging (a shorter press counts as a tap lunge)", 180.0, 50.0, 500.0, 10.0);

    private boolean eventKeyDown;
    private boolean tapQueued;

    private boolean holdingUse;
    private boolean useHoldActive;
    private long usePressStartMs;
    private int originalSlot = -1;
    private int switchBackTick;

    private boolean lungePending;
    private int pendingSpearSlot = -1;
    private long lungeDeadlineMs;

    public LungeAssist() {
        super("LungeAssist", "Lunges forward with a spear instantly", Category.COMBAT);
        holdDelay.setVisibility(() -> holdToUse.getValue() == HoldToUse.USE);
        addSettings(triggerKey, switchBack, holdToUse, holdDelay);
    }

    @Override
    protected void onDisable() {
        lungePending = false;
        pendingSpearSlot = -1;
        releaseHeldUse();
        if (originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        originalSlot = -1;
        switchBackTick = 0;
        eventKeyDown = false;
        tapQueued = false;
        useHoldActive = false;
        usePressStartMs = 0L;
    }

    @EventHandler
    public void onKey(KeyEvent event) {
        if (mc.screen != null) return;
        if (event.getKey() != triggerKey.getValue()) return;

        if (event.isPress()) {
            if (!eventKeyDown) {
                tapQueued = true;
            }
            eventKeyDown = true;
        } else if (event.isRelease()) {
            eventKeyDown = false;
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null) {
            releaseHeldUse();
            useHoldActive = false;
            usePressStartMs = 0L;
            return;
        }

        if (switchBackTick > 0) {
            switchBackTick--;
            if (switchBackTick == 0) {
                if (switchBack.getValue() && originalSlot != -1) {
                    PacketUtils.setSelectedSlot(originalSlot);
                }
                originalSlot = -1;
            }
        }

        boolean keyDown = eventKeyDown || KeyUtils.isKeyPressed(triggerKey.getValue());
        boolean tapped = tapQueued;
        tapQueued = false;

        updatePendingLunge();

        if (holdToUse.getValue() == HoldToUse.USE) {
            handleUseTapHold(keyDown, tapped);
            return;
        }

        boolean holdLunge = isHoldLunge();
        if (tapped) {
            queueLunge();
        } else if (keyDown && holdLunge && !lungePending && switchBackTick == 0 && isCooldownReady()) {
            queueLunge();
        }

        if (isHoldUse()) {
            updateUseHold(keyDown);
        } else if (holdingUse) {
            releaseHeldUse();
        }
    }

    private void updatePendingLunge() {
        if (!lungePending) return;
        if (mc.player == null || mc.gameMode == null || pendingSpearSlot < 0) {
            cancelPendingLunge();
            return;
        }

        if (System.currentTimeMillis() > lungeDeadlineMs) {
            cancelPendingLunge();
            if (switchBack.getValue() && originalSlot != -1 && switchBackTick == 0) {
                PacketUtils.setSelectedSlot(originalSlot);
                originalSlot = -1;
            }
            return;
        }

        ItemStack spear = mc.player.getInventory().getItem(pendingSpearSlot);
        boolean isSpear = !spear.isEmpty() && spear.is(ItemTags.SPEARS);
        if (!isSpear) {
            cancelPendingLunge();
            return;
        }

        if (mc.player.cannotAttackWithItem(spear, 0)) return;
        if (mc.player.isHandsBusy()) return;

        PiercingWeapon weapon = spear.get(DataComponents.PIERCING_WEAPON);
        if (weapon == null) {
            cancelPendingLunge();
            return;
        }

        ((IMinecraftAccessor) mc).setMissTime(0);
        mc.gameMode.piercingAttack(weapon);
        mc.player.swing(InteractionHand.MAIN_HAND);

        lungePending = false;
        pendingSpearSlot = -1;
        if (switchBack.getValue()) {
            switchBackTick = 1;
        } else {
            originalSlot = -1;
        }
    }

    private boolean queueLunge() {
        if (lungePending) return false;

        int spearSlot = findSpearSlotWithLunge();
        if (spearSlot == -1) return false;

        if (mc.player.isUsingItem()) {
            releaseHeldUse();
        }

        if (PacketUtils.getSelectedSlot() != spearSlot) {
            if (originalSlot == -1) {
                originalSlot = PacketUtils.getSelectedSlot();
            }
            PacketUtils.setSelectedSlot(spearSlot);
        }

        lungePending = true;
        pendingSpearSlot = spearSlot;
        lungeDeadlineMs = System.currentTimeMillis() + LUNGE_CHARGE_TIMEOUT_MS;
        return true;
    }

    private void cancelPendingLunge() {
        lungePending = false;
        pendingSpearSlot = -1;
    }

    private void handleUseTapHold(boolean keyDown, boolean tapped) {
        long now = System.currentTimeMillis();

        if (tapped) {
            usePressStartMs = now;
            useHoldActive = false;
        }

        if (keyDown) {
            if (lungePending) return;
            if (!useHoldActive && now - usePressStartMs >= holdDelay.getValue().longValue()) {
                useHoldActive = true;
                int spearSlot = findSpearSlotWithLunge();
                if (spearSlot != -1) {
                    if (PacketUtils.getSelectedSlot() != spearSlot) {
                        if (originalSlot == -1 && switchBack.getValue()) {
                            originalSlot = PacketUtils.getSelectedSlot();
                        }
                        PacketUtils.setSelectedSlot(spearSlot);
                    }
                    mc.options.keyUse.setDown(true);
                    if (!mc.player.isUsingItem()) {
                        ((IMinecraftAccessor) mc).invokeStartUseItem();
                    }
                    holdingUse = true;
                }
            } else if (useHoldActive) {
                int spearSlot = findSpearSlotWithLunge();
                if (spearSlot != -1 && PacketUtils.getSelectedSlot() != spearSlot) {
                    PacketUtils.setSelectedSlot(spearSlot);
                }
                mc.options.keyUse.setDown(true);
                if (!mc.player.isUsingItem()) {
                    ((IMinecraftAccessor) mc).invokeStartUseItem();
                }
                holdingUse = true;
            }
            return;
        }

        if (useHoldActive) {
            releaseHeldUse();
            if (switchBack.getValue() && originalSlot != -1 && switchBackTick == 0 && !lungePending) {
                PacketUtils.setSelectedSlot(originalSlot);
                originalSlot = -1;
            }
        } else if (usePressStartMs != 0L && !lungePending) {
            queueLunge();
        }
        useHoldActive = false;
        usePressStartMs = 0L;
    }

    private boolean isHoldUse() {
        HoldToUse mode = holdToUse.getValue();
        return mode == HoldToUse.USE || mode == HoldToUse.BOTH;
    }

    private void updateUseHold(boolean keyDown) {
        if (!keyDown || lungePending) {
            if (holdingUse) {
                releaseHeldUse();
                if (!keyDown && switchBack.getValue() && originalSlot != -1
                        && switchBackTick == 0 && !lungePending) {
                    PacketUtils.setSelectedSlot(originalSlot);
                    originalSlot = -1;
                }
            }
            return;
        }

        int spearSlot = findSpearSlotWithLunge();
        if (spearSlot == -1) {
            releaseHeldUse();
            return;
        }

        if (PacketUtils.getSelectedSlot() != spearSlot) {
            if (originalSlot == -1 && switchBack.getValue()) {
                originalSlot = PacketUtils.getSelectedSlot();
            }
            PacketUtils.setSelectedSlot(spearSlot);
        }
        mc.options.keyUse.setDown(true);
        if (!mc.player.isUsingItem()) {
            ((IMinecraftAccessor) mc).invokeStartUseItem();
        }
        holdingUse = true;
    }

    private boolean isHoldLunge() {
        HoldToUse mode = holdToUse.getValue();
        return mode == HoldToUse.LUNGE || mode == HoldToUse.BOTH;
    }

    private boolean isCooldownReady() {
        if (mc.player.getAttackStrengthScale(0.0F) < 1.0F) return false;
        try {
            if (mc.player.getCooldowns().isOnCooldown(mc.player.getMainHandItem())) return false;
        } catch (Throwable ignored) {
        }
        return true;
    }

    private void releaseHeldUse() {
        holdingUse = false;
        try {
            mc.options.keyUse.setDown(false);
        } catch (Throwable ignored) {
        }
        try {
            if (mc.player != null && mc.gameMode != null && mc.player.isUsingItem()) {
                mc.gameMode.releaseUsingItem(mc.player);
            }
        } catch (Throwable ignored) {
        }
    }

    private int findSpearSlotWithLunge() {
        Optional<Holder.Reference<Enchantment>> lunge = mc.level.registryAccess().get(Enchantments.LUNGE);
        if (lunge.isEmpty()) return -1;
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.is(ItemTags.SPEARS)) continue;
            if (EnchantmentHelper.getItemEnchantmentLevel(lunge.get(), stack) > 0) return i;
        }
        return -1;
    }
}
