package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.StringSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.LingeringPotionItem;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SplashPotionItem;
import org.lwjgl.glfw.GLFW;

/**
 * InvItems — finds an item anywhere in the inventory and silently moves it
 * into the chosen hotbar slot while the key is held. Swaps it back on
 * release. No inventory screen, no state machine, no garbage.
 */
public final class InvItems extends Module {

    public enum ItemChoice {
        SHIELD("Shield"),
        AXE("Axe"),
        SWORD("Sword"),
        MACE("Mace"),
        BOW("Bow"),
        CROSSBOW("Crossbow"),
        TRIDENT("Trident"),
        GAPPLE("Gapple"),
        PEARL("Ender Pearl"),
        WIND_CHARGE("Wind Charge"),
        TOTEM("Totem"),
        POTION("Potion"),
        COBWEB("Cobweb"),
        OBSIDIAN("Obsidian"),
        ANCHOR("Respawn Anchor"),
        GLOWSTONE("Glowstone"),
        CRYSTAL("End Crystal"),
        CUSTOM("Custom");

        private final String displayName;

        ItemChoice(String displayName) {
            this.displayName = displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    private final EnumSetting<ItemChoice> item = new EnumSetting<>("Item", "Item to move into the slot", ItemChoice.SHIELD);
    private final StringSetting customItem = new StringSetting("Custom Item", "Item registry name when Custom is selected", "minecraft:shield");
    private final NumberSetting slot = new NumberSetting("Slot", "Hotbar slot to move the item into (1-9)", 1.0, 1.0, 9.0, 1.0);
    private final BooleanSetting useItem = new BooleanSetting("Use Item", "Right-click the item once after the swap (potions, pearls…)", false);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", "Select the target slot after swapping", true);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Put the item back when the key is released", true);

    private boolean held = false;
    private int swappedSource = -1; // container slot of the item we moved
    private boolean usedThisSwap = false;

    public InvItems() {
        super("InvItems", "Transfers designated items from internal storage directly to hotbar slots on demand via server-synchronized container click packets with automatic swap-back", Category.MISC);

        customItem.setVisibility(() -> item.getValue() == ItemChoice.CUSTOM);

        addSettings(item, customItem, slot, useItem, autoSwitch, swapBack);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        held = false;
        usedThisSwap = false;
        doSwapBack();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) {
            held = false;
            swappedSource = -1;
            return;
        }
        if (mc.screen != null) return; // don't fight any open screen

        boolean pressed = isPressed();
        if (pressed && !held) {
            held = true;
            usedThisSwap = false;
            doSwapIn();
        } else if (!pressed && held) {
            held = false;
            doSwapBack();
        }

        AutoInventoryTotem.blocked = held;
    }

    private boolean isPressed() {
        int key = getKey();
        if (key != GLFW.GLFW_KEY_UNKNOWN && key != -1) {
            return KeyUtils.isKeyPressed(key);
        }
        return isEnabled();
    }

    private void doSwapIn() {
        if (mc.player == null) return;
        int target = slot.getValueInt() - 1;
        if (target < 0 || target > 8) return;

        // already there — still select + use it if asked
        if (!matchesItem(mc.player.getInventory().getItem(target))) {
            int source = findMatchingSlot(target);
            if (source == -1) return;

            // sync the exact position first, then freeze like an open inventory:
            // Grim flags container clicks while moving
            PacketUtils.sendCurrentPositionAndRotation();
            kat.respect.b2.bridge.MovementBridge.freezeInput(2);
            PacketUtils.handleSlotClick(mc.player.inventoryMenu, source, target, ContainerInput.SWAP);
            swappedSource = source;
        }

        if (autoSwitch.getValue()) {
            PacketUtils.setSelectedSlot(target);
        }
        if (useItem.getValue() && !usedThisSwap) {
            usedThisSwap = true;
            KeyUtils.simulateClick(mc.options.keyUse);
        }
    }

    private void doSwapBack() {
        AutoInventoryTotem.blocked = false;
        if (mc.player == null || swappedSource == -1) {
            swappedSource = -1;
            return;
        }
        int target = slot.getValueInt() - 1;
        if (target < 0 || target > 8) return;
        if (swapBack.getValue()) {
            PacketUtils.sendCurrentPositionAndRotation();
            kat.respect.b2.bridge.MovementBridge.freezeInput(2);
            PacketUtils.handleSlotClick(mc.player.inventoryMenu, swappedSource, target, ContainerInput.SWAP);
        }
        swappedSource = -1;
    }

    /** Container slot of a matching item: other hotbar first (36+i), then inventory (i). */
    private int findMatchingSlot(int targetHotbar) {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (i != targetHotbar && matchesItem(inv.getItem(i))) {
                return 36 + i;
            }
        }
        for (int i = 9; i < 36; i++) {
            if (matchesItem(inv.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    public boolean matchesItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Item stackItem = stack.getItem();

        return switch (this.item.getValue()) {
            case SHIELD -> stackItem instanceof ShieldItem || stack.is(Items.SHIELD);
            case AXE -> stackItem instanceof AxeItem || stack.is(ItemTags.AXES);
            case SWORD -> stack.is(ItemTags.SWORDS);
            case MACE -> stack.is(Items.MACE);
            case BOW -> stack.is(Items.BOW);
            case CROSSBOW -> stack.is(Items.CROSSBOW);
            case TRIDENT -> stack.is(Items.TRIDENT);
            case GAPPLE -> stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE);
            case PEARL -> stackItem instanceof EnderpearlItem || stack.is(Items.ENDER_PEARL);
            case WIND_CHARGE -> stack.is(Items.WIND_CHARGE);
            case TOTEM -> stack.is(Items.TOTEM_OF_UNDYING);
            case POTION -> stackItem instanceof SplashPotionItem || stackItem instanceof PotionItem || stackItem instanceof LingeringPotionItem;
            case COBWEB -> stack.is(Items.COBWEB);
            case OBSIDIAN -> stack.is(Items.OBSIDIAN);
            case ANCHOR -> stack.is(Items.RESPAWN_ANCHOR);
            case GLOWSTONE -> stack.is(Items.GLOWSTONE);
            case CRYSTAL -> stack.is(Items.END_CRYSTAL);
            case CUSTOM -> {
                String query = customItem.getValue().trim().toLowerCase();
                if (query.isEmpty()) yield false;
                var key = BuiltInRegistries.ITEM.getKey(stackItem);
                yield key.toString().equalsIgnoreCase(query) || key.getPath().equalsIgnoreCase(query);
            }
        };
    }
}