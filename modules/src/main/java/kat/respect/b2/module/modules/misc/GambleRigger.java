package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.NotificationManager;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;

public class GambleRigger extends Module {

    private final NumberSetting clickDelay = new NumberSetting("Click Delay", "Delay between container slot clicks (ticks)", 0.0, 0.0, 10.0, 1.0);
    private final BooleanSetting keepSlot = new BooleanSetting("Keep Picked Slot", "Keep the winning slot untouched in container", true);
    private final BooleanSetting chatFeedback = new BooleanSetting("Feedback", "Show notification when rigged", true);

    private int targetSlot = 4; // Center slot by default
    private int tickCounter = 0;

    public GambleRigger() {
        super("GambleRigger", "Rigs 3x3 dispenser/dropper gamble games on servers", Category.MISC);
        addPublicSettings(clickDelay, keepSlot, chatFeedback);
    }

    public void setTargetSlot(int slot) {
        this.targetSlot = slot;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled() || mc.player == null) return;

        AbstractContainerMenu menu = mc.player.containerMenu;
        if (menu == null || menu.slots.size() < 9) return;

        tickCounter++;
        if (tickCounter < clickDelay.getValueInt()) return;
        tickCounter = 0;

        // Perform slot interaction if in 3x3 dispenser
        if (menu.slots.size() >= 9) {
            for (int i = 0; i < 9; i++) {
                if (keepSlot.getValue() && i == targetSlot) continue;
                if (!menu.getSlot(i).getItem().isEmpty()) {
                    try {
                        PacketUtils.handleSlotClick(menu, i, 0, ContainerInput.QUICK_MOVE);
                        if (chatFeedback.getValue()) {
                            NotificationManager.push("GambleRigger", "Cleared slot " + i, NotificationManager.Type.INFO);
                        }
                        break;
                    } catch (Throwable ignored) {}
                }
            }
        }
    }
}
