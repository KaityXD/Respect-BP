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
    private final NumberSetting stayOpenFor = new NumberSetting("Stay Open For", "Ticks to stay open after toteming", 0.0, 0.0, 20.0, 1.0);

    /** Set by instant macros (DiveBomb/PearlCatch) to pause auto-totem while they hold the offhand. */
    public static boolean blocked = false;

    private int clock = -1;
    private int closeClock = -1;

    public AutoInventoryTotem() {
        super("AutoInventoryTotem", "Automatically equips a totem in your offhand and main hand if empty", Category.MISC);
        addSettings(mode, delay, hotbar, totemSlot, autoSwitch, forceTotem, autoOpen, stayOpenFor);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        clock = -1;
        closeClock = -1;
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

        if (shouldOpenScreen() && autoOpen.getValue()) {
            mc.setScreen(new FakeInvScreen(mc.player));
        }

        if (!(mc.screen instanceof InventoryScreen || mc.screen instanceof FakeInvScreen)) {
            clock = -1;
            closeClock = -1;
            return;
        }

        InventoryScreen invScreen = (InventoryScreen) mc.screen;

        if (clock == -1) clock = delay.getValue().intValue();
        if (closeClock == -1) closeClock = stayOpenFor.getValue().intValue();

        if (clock > 0) clock--;

        Inventory inventory = mc.player.getInventory();

        if (autoSwitch.getValue()) {
            PacketUtils.setSelectedSlot(totemSlot.getValue().intValue() - 1);
        }

        if (clock <= 0) {
            if (!mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                int slot = mode.getValue() == Mode.BLATANT ? InventoryUtil.findTotemSlot() : InventoryUtil.findRandomTotemSlot();
                if (slot != -1) {
                    PacketUtils.handleSlotClick(invScreen.getMenu(), slot, 40, ContainerInput.SWAP);
                    return;
                }
            }

            if (hotbar.getValue()) {
                ItemStack mainHand = mc.player.getMainHandItem();
                if (mainHand.isEmpty() || (forceTotem.getValue() && !mainHand.is(Items.TOTEM_OF_UNDYING))) {
                    int slot = mode.getValue() == Mode.BLATANT ? InventoryUtil.findTotemSlot() : InventoryUtil.findRandomTotemSlot();
                    if (slot != -1) {
                        PacketUtils.handleSlotClick(invScreen.getMenu(), slot, PacketUtils.getSelectedSlot(), ContainerInput.SWAP);
                        return;
                    }
                }
            }

            if (shouldCloseScreen() && autoOpen.getValue()) {
                if (closeClock != 0) {
                    closeClock--;
                    return;
                }
                mc.screen.onClose();
                closeClock = stayOpenFor.getValue().intValue();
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
