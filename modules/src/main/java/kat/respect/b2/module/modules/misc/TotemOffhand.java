package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.item.Items;

public final class TotemOffhand extends Module {

    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", "Delay before switching slot", 0.0, 0.0, 5.0, 1.0);
    private final NumberSetting equipDelay = new NumberSetting("Equip Delay", "Delay before equipping offhand totem", 1.0, 1.0, 5.0, 1.0);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", "Switch back to previous slot after offhanding", false);

    private int switchClock;
    private int equipClock;
    private int switchBackClock;
    private int previousSlot = -1;
    private boolean sent;
    private boolean active;

    public TotemOffhand() {
        super("TotemOffhand", "Automates hotbar totem swaps to the offhand using tick-regulated player action packets and slot restores that satisfy GrimAC swap-frequency limitations", Category.MISC);
        addSettings(switchDelay, equipDelay, switchBack);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        reset();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        reset();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.screen != null || mc.player == null || mc.getConnection() == null) return;

        if (!mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            active = true;
        }

        if (active) {
            if (switchClock < switchDelay.getValue().intValue()) {
                switchClock++;
                return;
            }

            if (previousSlot == -1) {
                previousSlot = PacketUtils.getSelectedSlot();
            }

            if (InventoryUtil.swap(Items.TOTEM_OF_UNDYING)) {
                if (equipClock < equipDelay.getValue().intValue()) {
                    equipClock++;
                    return;
                }

                if (!sent) {
                    mc.getConnection().send(new ServerboundPlayerActionPacket(
                            ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                            BlockPos.ZERO,
                            Direction.DOWN
                    ));
                    sent = true;
                    return;
                }
            }

            if (switchBackClock < switchDelay.getValue().intValue()) {
                switchBackClock++;
            } else {
                if (switchBack.getValue() && previousSlot != -1) {
                    PacketUtils.setSelectedSlot(previousSlot);
                }
                reset();
            }
        }
    }

    public void reset() {
        switchClock = 0;
        equipClock = 0;
        switchBackClock = 0;
        previousSlot = -1;
        sent = false;
        active = false;
    }
}
