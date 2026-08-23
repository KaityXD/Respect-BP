package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/**
 * Updraft — Quick upward launch macro.
 * Silently aims up, throws an Ender Pearl, then immediately throws a Wind Charge to boost upward.
 */
public final class Updraft extends Module {

    private final NumberSetting pitch = new NumberSetting("Pitch", "Upward pitch for throwing (negative = up)", -90.0, -90.0, -60.0, 1.0);
    private final NumberSetting delay = new NumberSetting("Delay", "Delay in ticks between pearl and wind charge (0 = instant)", 0.0, 0.0, 5.0, 1.0);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Swap back to original held item after throw", true);
    private final KeySetting activateKey = new KeySetting("Activate Key", GLFW.GLFW_KEY_UNKNOWN);

    private static final Minecraft mc = Minecraft.getInstance();

    private enum State {
        IDLE,
        WAIT_WIND_CHARGE
    }

    private State state = State.IDLE;
    private int originalSlot = -1;
    private int pearlSlot = -1;
    private int windChargeSlot = -1;
    private int waitTicks = 0;
    private boolean prevKeyDown = false;

    public Updraft() {
        super("Updraft", "Silently aims up, throws a pearl, then throws a wind charge", Category.MOVEMENT);
        addSettings(pitch, delay, swapBack, activateKey);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null) {
            setEnabled(false);
            return;
        }
        // If enabled directly via GUI or module bind, execute once
        if (activateKey.getValue() == GLFW.GLFW_KEY_UNKNOWN) {
            trigger();
        }
    }

    @Override
    protected void onDisable() {
        resetState();
    }

    private void resetState() {
        if (originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        originalSlot = -1;
        pearlSlot = -1;
        windChargeSlot = -1;
        state = State.IDLE;
        waitTicks = 0;
        RotationHandler.clearSilent();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        boolean isKeyDown = KeyUtils.isKeyPressed(activateKey.getValue());
        if (isKeyDown && !prevKeyDown) {
            trigger();
        }
        prevKeyDown = isKeyDown;

        if (state == State.WAIT_WIND_CHARGE) {
            waitTicks++;
            if (waitTicks >= delay.getValue().intValue()) {
                throwWindCharge();
                if (swapBack.getValue() && originalSlot != -1) {
                    PacketUtils.setSelectedSlot(originalSlot);
                }
                resetState();
                if (activateKey.getValue() == GLFW.GLFW_KEY_UNKNOWN) {
                    setEnabled(false);
                }
            }
        }
    }

    private void trigger() {
        if (mc.player == null || mc.level == null) return;

        pearlSlot = findSlot(Items.ENDER_PEARL);
        windChargeSlot = findSlot(Items.WIND_CHARGE);

        if (pearlSlot == -1 || windChargeSlot == -1) {
            if (activateKey.getValue() == GLFW.GLFW_KEY_UNKNOWN) {
                setEnabled(false);
            }
            return;
        }

        if (mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL)) ||
            mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE))) {
            if (activateKey.getValue() == GLFW.GLFW_KEY_UNKNOWN) {
                setEnabled(false);
            }
            return;
        }

        originalSlot = PacketUtils.getSelectedSlot();
        float targetYaw = mc.player.getYRot();
        float targetPitch = pitch.getValue().floatValue();

        // 1. Silent rotation upwards
        RotationHandler.setSilent(targetYaw, targetPitch, 10.0f);
        mc.player.setYBodyRot(targetYaw);

        // 2. Throw pearl
        PacketUtils.setSelectedSlot(pearlSlot);
        PacketUtils.sendUseItem(InteractionHand.MAIN_HAND, targetYaw, targetPitch);
        mc.player.swing(InteractionHand.MAIN_HAND);

        // 3. Throw wind charge (instant if delay == 0, else schedule next tick)
        if (delay.getValue().intValue() == 0) {
            throwWindCharge();
            if (swapBack.getValue() && originalSlot != -1) {
                PacketUtils.setSelectedSlot(originalSlot);
            }
            resetState();
            if (activateKey.getValue() == GLFW.GLFW_KEY_UNKNOWN) {
                setEnabled(false);
            }
        } else {
            state = State.WAIT_WIND_CHARGE;
            waitTicks = 0;
        }
    }

    private void throwWindCharge() {
        if (mc.player == null || windChargeSlot == -1) return;
        float targetYaw = mc.player.getYRot();
        float targetPitch = pitch.getValue().floatValue();

        PacketUtils.setSelectedSlot(windChargeSlot);
        PacketUtils.sendUseItem(InteractionHand.MAIN_HAND, targetYaw, targetPitch);
        mc.player.swing(InteractionHand.MAIN_HAND);
    }

    private int findSlot(Item item) {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return -1;
    }
}
