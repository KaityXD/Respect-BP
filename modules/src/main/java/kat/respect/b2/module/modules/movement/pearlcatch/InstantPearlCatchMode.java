package kat.respect.b2.module.modules.movement.pearlcatch;

import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.modules.movement.PearlCatch;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.ItemUseUtil;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class InstantPearlCatchMode {

    public enum InstantState {
        IDLE,
        SELECT_WIND_CHARGE,
        WAIT_WIND_CHARGE_SELECTED,
        SWAP_WIND_CHARGE_TO_OFFHAND,
        WAIT_WIND_CHARGE_OFFHAND,
        SELECT_PEARL,
        WAIT_PEARL_SELECTED,
        THROW_BOTH,
        THROWING,
        RESTORE_SELECT_WIND_CHARGE,
        RESTORE_WAIT_WIND_CHARGE_SELECTED,
        RESTORE_SWAP_OFFHAND,
        RESTORE_WAIT_OFFHAND,
        RESTORE_SELECTED_SLOT
    }

    private static final Minecraft mc = Minecraft.getInstance();

    private final PearlCatch parent;
    private InstantState instantState = InstantState.IDLE;
    private int originalSelectedSlot = -1;
    private int instantWindChargeSlot = -1;
    private int instantPearlSlot = -1;
    private boolean instantMovedWindChargeToOffhand = false;
    private int instantTicksInState = 0;
    private int pendingInstantThrows = 0;

    public InstantPearlCatchMode(PearlCatch parent) {
        this.parent = parent;
    }

    public boolean isIdle() {
        return instantState == InstantState.IDLE;
    }

    public void startInstantSequence() {
        if (!parent.getNormalMode().isIdle() || instantState != InstantState.IDLE) return;
        if (hasPearlCatchCooldown()) return;

        originalSelectedSlot = PacketUtils.getSelectedSlot();
        instantMovedWindChargeToOffhand = !mc.player.getOffhandItem().is(Items.WIND_CHARGE);
        instantWindChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        instantPearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);

        if (isInstantReady()) {
            AutoInventoryTotem.blocked = true;
            pendingInstantThrows = 1;
            setInstantState(InstantState.THROWING);
            return;
        }

        if (instantPearlSlot == -1) {
            resetInstantState();
            return;
        }
        if (instantMovedWindChargeToOffhand && instantWindChargeSlot == -1) {
            resetInstantState();
            return;
        }

        if (instantMovedWindChargeToOffhand) {
            AutoInventoryTotem.blocked = true;
            setInstantState(InstantState.SELECT_WIND_CHARGE);
            return;
        }

        AutoInventoryTotem.blocked = true;
        setInstantState(InstantState.SELECT_PEARL);
    }

    public void handleTick() {
        if (instantState != InstantState.IDLE) {
            handleInstantState();
        }
    }

    public boolean onMotionPre() {
        if (pendingInstantThrows > 0) {
            pendingInstantThrows--;
            ItemUseUtil.useItemInAir();
            return true;
        }
        return instantState != InstantState.IDLE;
    }

    private void handleInstantState() {
        if (instantTicksInState > 10) {
            resetInstantState();
            return;
        }

        instantTicksInState++;

        switch (instantState) {
            case SELECT_WIND_CHARGE -> {
                PacketUtils.setSelectedSlot(instantWindChargeSlot);
                setInstantState(InstantState.WAIT_WIND_CHARGE_SELECTED);
            }
            case WAIT_WIND_CHARGE_SELECTED -> {
                if (PacketUtils.getSelectedSlot() != instantWindChargeSlot) return;
                setInstantState(InstantState.SWAP_WIND_CHARGE_TO_OFFHAND);
            }
            case SWAP_WIND_CHARGE_TO_OFFHAND -> {
                KeyUtils.simulateClick(mc.options.keySwapOffhand);
                setInstantState(InstantState.WAIT_WIND_CHARGE_OFFHAND);
            }
            case WAIT_WIND_CHARGE_OFFHAND -> {
                if (!mc.player.getOffhandItem().is(Items.WIND_CHARGE)) return;
                setInstantState(InstantState.SELECT_PEARL);
            }
            case SELECT_PEARL -> {
                PacketUtils.setSelectedSlot(instantPearlSlot);
                setInstantState(InstantState.WAIT_PEARL_SELECTED);
            }
            case WAIT_PEARL_SELECTED -> {
                if (!mc.player.getMainHandItem().is(Items.ENDER_PEARL)) return;
                setInstantState(InstantState.THROW_BOTH);
            }
            case THROW_BOTH -> {
                if (hasPearlCatchCooldown()) {
                    resetInstantState();
                    return;
                }

                pendingInstantThrows = 2;
                setInstantState(InstantState.THROWING);
            }
            case THROWING -> {
                if (pendingInstantThrows > 0) return;
                if (!instantMovedWindChargeToOffhand) {
                    resetInstantState();
                    return;
                }
                setInstantState(InstantState.RESTORE_SELECT_WIND_CHARGE);
            }
            case RESTORE_SELECT_WIND_CHARGE -> {
                PacketUtils.setSelectedSlot(instantWindChargeSlot);
                setInstantState(InstantState.RESTORE_WAIT_WIND_CHARGE_SELECTED);
            }
            case RESTORE_WAIT_WIND_CHARGE_SELECTED -> {
                if (PacketUtils.getSelectedSlot() != instantWindChargeSlot) return;
                setInstantState(InstantState.RESTORE_SWAP_OFFHAND);
            }
            case RESTORE_SWAP_OFFHAND -> {
                KeyUtils.simulateClick(mc.options.keySwapOffhand);
                setInstantState(InstantState.RESTORE_WAIT_OFFHAND);
            }
            case RESTORE_WAIT_OFFHAND -> {
                if (mc.player.getOffhandItem().is(Items.WIND_CHARGE)) return;
                setInstantState(InstantState.RESTORE_SELECTED_SLOT);
            }
            case RESTORE_SELECTED_SLOT -> {
                if (originalSelectedSlot != -1) {
                    PacketUtils.setSelectedSlot(originalSelectedSlot);
                }
                resetInstantState();
            }
            default -> {}
        }
    }

    private void setInstantState(InstantState nextState) {
        instantState = nextState;
        instantTicksInState = 0;
    }

    private boolean isInstantReady() {
        return mc.player.getMainHandItem().is(Items.ENDER_PEARL)
                && mc.player.getOffhandItem().is(Items.WIND_CHARGE);
    }

    private boolean hasPearlCatchCooldown() {
        return mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))
                || mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE));
    }

    public void resetInstantState() {
        AutoInventoryTotem.blocked = false;
        instantState = InstantState.IDLE;
        instantTicksInState = 0;
        pendingInstantThrows = 0;
        originalSelectedSlot = -1;
        instantWindChargeSlot = -1;
        instantPearlSlot = -1;
        instantMovedWindChargeToOffhand = false;
    }
}
