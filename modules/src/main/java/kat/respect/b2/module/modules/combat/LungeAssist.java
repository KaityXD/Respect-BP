package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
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

    private final KeySetting triggerKey = new KeySetting("Trigger Key", GLFW.GLFW_KEY_UNKNOWN);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final EnumSetting<HoldToUse> holdToUse = new EnumSetting<>("Hold To Use",
            "OFF = press to lunge. USE = tap to lunge, hold to charge the spear. LUNGE = hold to re-lunge once the switched-back item cooldown finishes",
            HoldToUse.OFF);
    private final NumberSetting holdDelay = new NumberSetting("Hold Delay",
            "How long to hold the trigger before USE mode starts charging (a shorter press counts as a tap lunge)", 180.0, 50.0, 500.0, 10.0);

    private boolean keyWasDown = false;
    private boolean holdingUse = false;
    private long usePressStartMs = 0L;
    private boolean useHoldActive = false;
    private int originalSlot = -1;
    private int switchBackTick = 0;

    public LungeAssist() {
        super("LungeAssist", "Executes instant spear lunge strikes with tick-bounded slot swapping and automated hotbar restoration engineered to bypass server-side interaction timing checks", Category.COMBAT);
        holdDelay.setVisibility(() -> holdToUse.getValue() == HoldToUse.USE);
        addSettings(triggerKey, switchBack, holdToUse, holdDelay);
    }

    @Override
    protected void onDisable() {
        releaseHeldUse();
        if (originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        originalSlot = -1;
        switchBackTick = 0;
        keyWasDown = false;
        useHoldActive = false;
        usePressStartMs = 0L;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null) {
            if (holdingUse) releaseHeldUse();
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

        boolean keyDown = KeyUtils.isKeyPressed(triggerKey.getValue());

        if (holdToUse.getValue() == HoldToUse.USE) {
            handleUseTapHold(keyDown);
            keyWasDown = keyDown;
            return;
        }

        boolean holdUse = isHoldUse();
        boolean holdLunge = isHoldLunge();

        boolean lungedThisTick = false;
        if (keyDown && !keyWasDown) {
            lungedThisTick = tryLunge();
        }

        if (keyDown && holdLunge && !lungedThisTick && switchBackTick == 0 && isCooldownReady()) {
            tryLunge();
        }

        if (keyDown && holdUse) {
            int spearSlot = findSpearSlotWithLunge();
            int current = PacketUtils.getSelectedSlot();
            if (spearSlot != -1 && current == spearSlot) {
                mc.options.keyUse.setDown(true);
                if (!mc.player.isUsingItem()) {
                    ((IMinecraftAccessor) mc).invokeStartUseItem();
                }
                holdingUse = true;
            } else if (spearSlot != -1 && !holdLunge) {

                if (current != spearSlot) {
                    if (originalSlot == -1 && switchBack.getValue()) {
                        originalSlot = current;
                    }
                    PacketUtils.setSelectedSlot(spearSlot);
                }
                mc.options.keyUse.setDown(true);
                if (!mc.player.isUsingItem()) {
                    ((IMinecraftAccessor) mc).invokeStartUseItem();
                }
                holdingUse = true;
            } else if (holdingUse) {

                releaseHeldUse();
            }
        } else if (holdingUse) {
            releaseHeldUse();

            if (!keyDown && !holdLunge && switchBack.getValue() && originalSlot != -1
                    && switchBackTick == 0) {
                PacketUtils.setSelectedSlot(originalSlot);
                originalSlot = -1;
            }
        } else if (!keyDown && !holdLunge && switchBack.getValue() && originalSlot != -1
                && switchBackTick == 0 && holdUse) {

            PacketUtils.setSelectedSlot(originalSlot);
            originalSlot = -1;
        }
        keyWasDown = keyDown;
    }

    private void handleUseTapHold(boolean keyDown) {
        long now = System.currentTimeMillis();
        if (keyDown && !keyWasDown) {
            usePressStartMs = now;
            useHoldActive = false;
            return;
        }
        if (keyDown) {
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

        if (keyWasDown) {
            if (useHoldActive) {
                releaseHeldUse();
                if (switchBack.getValue() && originalSlot != -1 && switchBackTick == 0) {
                    PacketUtils.setSelectedSlot(originalSlot);
                    originalSlot = -1;
                }
            } else if (usePressStartMs != 0L) {

                tryTapLunge();
            }
        }
        useHoldActive = false;
        usePressStartMs = 0L;
    }

    private boolean tryTapLunge() {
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
            if (switchBack.getValue()) {
                switchBackTick = 1;
            }
        }
        ((IMinecraftAccessor) mc).invokeStartAttack();
        return true;
    }

    private boolean isHoldUse() {
        HoldToUse mode = holdToUse.getValue();
        return mode == HoldToUse.USE || mode == HoldToUse.BOTH;
    }

    private boolean isHoldLunge() {
        HoldToUse mode = holdToUse.getValue();
        return mode == HoldToUse.LUNGE || mode == HoldToUse.BOTH;
    }

    private boolean tryLunge() {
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

            if (switchBack.getValue() && isHoldLunge()) {
                switchBackTick = 1;
            } else if (switchBack.getValue() && !isHoldUse()) {
                switchBackTick = 1;
            }
        }

        ((IMinecraftAccessor) mc).invokeStartAttack();
        return true;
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
