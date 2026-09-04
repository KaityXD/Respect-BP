package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.mixin.IAbstractContainerScreenAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;

public final class HoverTotem extends Module {

    private final NumberSetting delay = new NumberSetting("Delay", "Delay before equipping hovered totem", 0.0, 0.0, 20.0, 1.0);
    private final BooleanSetting hotbar = new BooleanSetting("Hotbar", "Puts totem in hotbar if enabled", true);
    private final NumberSetting slot = new NumberSetting("Totem Slot", "Preferred hotbar slot for totem", 1.0, 1.0, 9.0, 1.0);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", "Switches to totem slot when opening inventory", false);

    private int clock;

    public HoverTotem() {
        super("HoverTotem", "Transfers hovered GUI totems into offhand and hotbar slots via calibrated window click transactions that prevent anti-cheat inventory spam violations", Category.MISC);
        addSettings(delay, hotbar, slot, autoSwitch);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        clock = 0;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        clock = 0;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null) return;

        if (mc.screen instanceof InventoryScreen inv) {
            Slot hoveredSlot = ((IAbstractContainerScreenAccessor) inv).getHoveredSlot();

            if (autoSwitch.getValue()) {
                PacketUtils.setSelectedSlot(slot.getValue().intValue() - 1);
            }

            if (hoveredSlot != null) {
                int slotIndex = hoveredSlot.index;
                if (slotIndex > 35) return;

                int totemTargetSlot = this.slot.getValue().intValue() - 1;

                if (hoveredSlot.getItem().is(Items.TOTEM_OF_UNDYING)) {
                    if (hotbar.getValue() && !mc.player.getInventory().getItem(totemTargetSlot).is(Items.TOTEM_OF_UNDYING)) {
                        if (clock > 0) {
                            clock--;
                            return;
                        }

                        PacketUtils.handleSlotClick(inv.getMenu(), slotIndex, totemTargetSlot, ContainerInput.SWAP);
                        clock = delay.getValue().intValue();
                    } else if (!mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                        if (clock > 0) {
                            clock--;
                            return;
                        }

                        PacketUtils.handleSlotClick(inv.getMenu(), slotIndex, 40, ContainerInput.SWAP);
                        clock = delay.getValue().intValue();
                    }
                }
            }
        } else {
            clock = delay.getValue().intValue();
        }
    }
}
