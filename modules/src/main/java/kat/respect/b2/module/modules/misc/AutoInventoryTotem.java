package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.FakeInvScreen;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ContainerInput;

public final class AutoInventoryTotem extends Module {

    public enum Mode {
        BLATANT, RANDOM
    }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Pattern mode for toteming", Mode.BLATANT);
    private final NumberSetting delay = new NumberSetting("Delay", "Delay before equipping totem", 0.0, 0.0, 20.0, 1.0);
    private final BooleanSetting hotbar = new BooleanSetting("Hotbar", "Equip totem into hotbar as well", true);
    private final NumberSetting totemSlot = new NumberSetting("Totem Slot", "Preferred hotbar slot for totem", 1.0, 1.0, 9.0, 1.0);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", "Switch to totem slot inside inventory", false);
    private final BooleanSetting forceTotem = new BooleanSetting("Force Totem", "Replace non-totem item in preferred slot", false);
    private final BooleanSetting autoOpen = new BooleanSetting("Auto Open", "Automatically open and close inventory", false);
    private final BooleanSetting silent = new BooleanSetting("Silent", "Swap totem without opening the inventory screen", false);
    private final NumberSetting stayOpenFor = new NumberSetting("Stay Open For", "Ticks to stay open after toteming", 0.0, 0.0, 20.0, 1.0);

    /** Set by instant macros (DiveBomb/PearlCatch) to pause auto-totem while they hold the offhand. */
    public static boolean blocked = false;

    private int clock = -1;
    private int closeClock = -1;
    private boolean wasSilent = false;

    public AutoInventoryTotem() {
        super("AutoInventoryTotem", "Replenishes offhand and hotbar Totems of Undying from internal inventory slots using transaction-paced container packets and silent window state spoofing", Category.MISC);
        silent.setVisibility(() -> autoOpen.getValue());
        addSettings(mode, delay, hotbar, totemSlot, autoSwitch, forceTotem, autoOpen, silent, stayOpenFor);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        clock = -1;
        closeClock = -1;
        wasSilent = silent.getValue();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        clock = -1;
        closeClock = -1;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null) return;
        if (blocked) return;

        // Silent is a sub-option of Auto Open (hidden when Auto Open is off),
        // but a stale true value would keep doing background swaps with no
        // visible toggle — force it off whenever Auto Open is off.
        if (!autoOpen.getValue() && silent.getValue()) {
            silent.setValue(false);
        }

        // Silent was toggled: reset the state machine so nothing leaks between
        // the background mode and the screen-based mode.
        boolean silentOn = autoOpen.getValue() && silent.getValue();
        if (silentOn != wasSilent) {
            wasSilent = silentOn;
            clock = -1;
            closeClock = -1;
        }

        if (silentOn) {
            handleSilentTotem();
        } else {
            handleVisibleTotem();
        }
    }

    /** Background swaps straight on the player's inventory menu — no screen involved. */
    private void handleSilentTotem() {
        // Never fight an open screen: with one up there's no way for the
        // background clicks to stay visible to the player, so just idle.
        if (mc.screen != null) {
            clock = -1;
            closeClock = -1;
            return;
        }
        if (!shouldOpenScreen()) {
            clock = -1;
            closeClock = -1;
            return;
        }
        runTotemSwaps(mc.player.inventoryMenu);
    }

    /** Screen-based toteming: opens a FakeInvScreen when allowed, swaps, closes. */
    private void handleVisibleTotem() {
        if (autoOpen.getValue() && mc.screen == null && shouldOpenScreen()) {
            mc.setScreen(new FakeInvScreen(mc.player));
        }

        if (!(mc.screen instanceof InventoryScreen)) {
            clock = -1;
            closeClock = -1;
            return;
        }
        runTotemSwaps(((InventoryScreen) mc.screen).getMenu());

        if (autoOpen.getValue() && shouldCloseScreen()) {
            if (closeClock == -1) closeClock = stayOpenFor.getValue().intValue();
            if (closeClock > 0) {
                closeClock--;
                return;
            }
            mc.screen.onClose();
            closeClock = -1;
        }
    }

    private void runTotemSwaps(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        if (clock == -1) clock = delay.getValue().intValue();
        if (clock > 0) {
            clock--;
            return;
        }

        Inventory inventory = mc.player.getInventory();

        if (autoSwitch.getValue()) {
            PacketUtils.setSelectedSlot(totemSlot.getValue().intValue() - 1);
        }

        if (!mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            int slot = mode.getValue() == Mode.BLATANT ? InventoryUtil.findTotemSlot() : InventoryUtil.findRandomTotemSlot();
            if (slot != -1) {
                PacketUtils.handleSlotClick(menu, slot, 40, ContainerInput.SWAP);
                return;
            }
        }

        if (hotbar.getValue()) {
            int targetHotbar = totemSlot.getValue().intValue() - 1;
            ItemStack hotbarStack = inventory.getItem(targetHotbar);
            if (hotbarStack.isEmpty() || (forceTotem.getValue() && !hotbarStack.is(Items.TOTEM_OF_UNDYING))) {
                int slot = mode.getValue() == Mode.BLATANT ? InventoryUtil.findTotemSlot() : InventoryUtil.findRandomTotemSlot();
                if (slot != -1) {
                    PacketUtils.handleSlotClick(menu, slot, targetHotbar, ContainerInput.SWAP);
                    return;
                }
            }
        }
    }

    public boolean shouldCloseScreen() {
        if (mc.player == null) return false;
        if (hotbar.getValue()) {
            return (mc.player.getInventory().getItem(totemSlot.getValue().intValue() - 1).is(Items.TOTEM_OF_UNDYING) &&
                    mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) && mc.screen instanceof FakeInvScreen;
        } else {
            return mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && mc.screen instanceof FakeInvScreen;
        }
    }

    public boolean shouldOpenScreen() {
        if (mc.player == null) return false;
        if (hotbar.getValue()) {
            return (!mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) || !mc.player.getInventory().getItem(totemSlot.getValue().intValue() - 1).is(Items.TOTEM_OF_UNDYING))
                    && !(mc.screen instanceof FakeInvScreen) && InventoryUtil.countItemExceptHotbar(item -> item == Items.TOTEM_OF_UNDYING) != 0;
        } else {
            return !mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && !(mc.screen instanceof FakeInvScreen) && InventoryUtil.countItemExceptHotbar(item -> item == Items.TOTEM_OF_UNDYING) != 0;
        }
    }
}
