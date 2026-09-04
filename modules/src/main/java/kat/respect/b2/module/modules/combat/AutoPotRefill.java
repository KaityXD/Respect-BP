package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IAbstractContainerScreenAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import org.lwjgl.glfw.GLFW;

public final class AutoPotRefill extends Module {

    public enum Mode {
        HOVER, SHIFT_LMB, AUTO
    }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Refill mode", Mode.HOVER);
    private final BooleanSetting refillBuffPotions = new BooleanSetting("Refill Buff Potions", "Also refill buff splashes you're missing or can't get", true);
    private final RangeSetting delay = new RangeSetting("Delay", 0.0, 400.0, 10.0, 50.0, 5.0);

    private final TimerUtil refillTimer = new TimerUtil();

    public AutoPotRefill() {
        super("AutoPotRefill", "Restocks combat potions from the inventory into the hotbar using delay-randomized window click transactions that bypass inventory-desync and click-rate checks", Category.COMBAT);
        addSettings(mode, refillBuffPotions, delay);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        refillTimer.reset();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null) return;

        if (mc.screen instanceof InventoryScreen inventoryScreen) {
            switch (mode.getValue()) {
                case HOVER -> handleHoverRefill(inventoryScreen);
                case SHIFT_LMB -> handleShiftClickRefill(inventoryScreen);
                case AUTO -> handleAutoRefill(inventoryScreen);
            }
        }
    }

    private void handleHoverRefill(InventoryScreen inventoryScreen) {
        Slot focusedSlot = ((IAbstractContainerScreenAccessor) inventoryScreen).getHoveredSlot();
        if (focusedSlot == null) return;

        ItemStack stack = focusedSlot.getItem();
        if (!shouldRefillPotion(stack) || isInHotbar(focusedSlot.getContainerSlot())) return;

        int emptySlot = findEmptyHotbarSlot();
        if (emptySlot != -1 && refillTimer.delay((float) delay.getRandomValue())) {
            refillTimer.reset();
            PacketUtils.handleSlotClick(inventoryScreen.getMenu(), focusedSlot.getContainerSlot(), emptySlot, ContainerInput.SWAP);
        }
    }

    private void handleShiftClickRefill(InventoryScreen inventoryScreen) {
        Slot focusedSlot = ((IAbstractContainerScreenAccessor) inventoryScreen).getHoveredSlot();
        if (focusedSlot == null) return;

        long window = mc.getWindow().handle();
        boolean shiftHeld = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS;
        boolean lmbHeld = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        if (!shiftHeld || !lmbHeld) return;

        ItemStack stack = focusedSlot.getItem();
        if (!shouldRefillPotion(stack) || isInHotbar(focusedSlot.getContainerSlot())) return;

        int emptySlot = findEmptyHotbarSlot();
        if (emptySlot != -1 && refillTimer.delay((float) delay.getRandomValue())) {
            refillTimer.reset();
            PacketUtils.handleSlotClick(inventoryScreen.getMenu(), focusedSlot.getContainerSlot(), emptySlot, ContainerInput.SWAP);
        }
    }

    private void handleAutoRefill(InventoryScreen inventoryScreen) {
        if (!refillTimer.delay((float) delay.getRandomValue())) return;
        refillTimer.reset();

        // Inventory container slots 9-44 (main inventory + hotbar); one move per delay.
        for (int invSlot = 9; invSlot < 45; invSlot++) {
            ItemStack stack = inventoryScreen.getMenu().getSlot(invSlot).getItem();
            if (shouldRefillPotion(stack)) {
                int emptySlot = findEmptyHotbarSlot();
                if (emptySlot != -1) {
                    PacketUtils.handleSlotClick(inventoryScreen.getMenu(), invSlot, emptySlot, ContainerInput.SWAP);
                    break;
                }
            }
        }
    }

    private boolean shouldRefillPotion(ItemStack stack) {
        if (stack.getItem() != Items.SPLASH_POTION || mc.player == null) return false;
        PotionContents potionContents = stack.get(DataComponents.POTION_CONTENTS);
        if (potionContents == null) return false;

        for (MobEffectInstance effect : potionContents.getAllEffects()) {
            Holder<MobEffect> effectHolder = effect.getEffect();
            MobEffect mobEffect = effectHolder.value();

            // Instant health (and other instants) are always worth having.
            if (mobEffect.isInstantenous() && mobEffect.isBeneficial()) {
                return true;
            }

            if (!refillBuffPotions.getValue()) continue;

            // Buff splashes: refill if the buff is missing and no potion for it is in
            // the hotbar already.
            if (mobEffect.isBeneficial()
                    && !mobEffect.isInstantenous()
                    && !mc.player.hasEffect(effectHolder)
                    && !hasBuffPotionInHotbar(effectHolder)) {
                return true;
            }
        }

        return false;
    }

    private boolean hasBuffPotionInHotbar(Holder<MobEffect> targetEffect) {
        for (int i = 0; i < 9; i++) {
            if (hasMatchingBuffEffect(mc.player.getInventory().getItem(i), targetEffect)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasMatchingBuffEffect(ItemStack stack, Holder<MobEffect> targetEffect) {
        if (stack.getItem() != Items.SPLASH_POTION) return false;
        PotionContents potionContents = stack.get(DataComponents.POTION_CONTENTS);
        if (potionContents == null) return false;

        for (MobEffectInstance effect : potionContents.getAllEffects()) {
            Holder<MobEffect> effectHolder = effect.getEffect();
            MobEffect mobEffect = effectHolder.value();
            if (mobEffect.isBeneficial() && !mobEffect.isInstantenous() && effectHolder.equals(targetEffect)) {
                return true;
            }
        }
        return false;
    }

    private boolean isInHotbar(int slotIndex) {
        // Hotbar occupies container slots 36-44 in the player inventory menu.
        return slotIndex >= 36 && slotIndex <= 44;
    }

    private int findEmptyHotbarSlot() {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }
}
