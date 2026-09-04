package kat.respect.b2.module.modules.movement;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

public final class KeyPearlMacro extends Module {

    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", true);
    private final NumberSetting pearlDelay = new NumberSetting("Swap Delay", 1.0, 0.0, 10.0, 1.0);
    private final NumberSetting throwDelay = new NumberSetting("Throw Delay", 0.0, 0.0, 10.0, 1.0);
    private final KeySetting activateKey = new KeySetting("Activate Key", GLFW.GLFW_KEY_UNKNOWN);
    private final BooleanSetting clickSimulation = new BooleanSetting("Click Simulation", false);

    private int pearlSlot = -1;
    private int swapRootSlot = -1;
    private final TimerUtil timer = new TimerUtil();
    private boolean swapped = false;
    private boolean thrown = false;
    private boolean prevKeyDown = false;
    private HitResult savedHitResult = null;
    private boolean restoreHitResultNextTick = false;

    public KeyPearlMacro() {
        super("KeyPearlMacro", "Executes instant single-key ender pearl throws with hit-result preserving slot transitions and click-simulation packets to circumvent fast-use anti-cheat checks", Category.MOVEMENT);
        pearlDelay.setVisibility(() -> swapBack.getValue());
        addSettings(swapBack, pearlDelay, throwDelay, activateKey, clickSimulation);
    }

    @Override
    protected void onDisable() {
        if (swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
            swapRootSlot = -1;
        }
        swapped = false;
        thrown = false;
        prevKeyDown = false;
        if (restoreHitResultNextTick && savedHitResult != null) {
            mc.hitResult = savedHitResult;
        }
        savedHitResult = null;
        restoreHitResultNextTick = false;
    }

    /** Swaps to the pearl and remembers the slot to return to. */
    private boolean swapToPearl(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        if (PacketUtils.getSelectedSlot() == slot) return true;
        if (swapRootSlot == -1) swapRootSlot = PacketUtils.getSelectedSlot();
        PacketUtils.setSelectedSlot(slot);
        return true;
    }

    /**
     * If the activation key is a hotbar slot key, zero its queued click so vanilla doesn't
     * also select a slot this tick (that would cancel the macro's swap).
     */
    private void suppressHotbarKeys() {
        int activateKeyCode = activateKey.getValue();
        if (activateKeyCode < GLFW.GLFW_KEY_SPACE) return; // mouse button or unbound
        for (int i = 0; i < 9; i++) {
            KeyMapping hotbarKey = mc.options.keyHotbarSlots[i];
            InputConstants.Key key = KeyUtils.keyOf(hotbarKey);
            if (key != null && key.getValue() == activateKeyCode) {
                // This is what tells the game the key was never pressed,
                // which prevents manual swapping.
                KeyUtils.clearClickCount(hotbarKey);
                break;
            }
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        // The spoofed miss hit result covers the whole tick (handleKeybinds ran with it),
        // so restore it at the start of the next tick.
        if (restoreHitResultNextTick) {
            mc.hitResult = savedHitResult;
            savedHitResult = null;
            restoreHitResultNextTick = false;
        }

        boolean isKeyDown = KeyUtils.isKeyPressed(activateKey.getValue());
        if (isKeyDown && !prevKeyDown) {
            pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(s -> s.getItem() instanceof EnderpearlItem);
            swapped = false;
            thrown = false;
            timer.reset();
            if (pearlSlot != -1) {
                suppressHotbarKeys();
                if (!mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))) {
                    swapped = true;
                    if (swapBack.getValue()) {
                        if (!swapToPearl(pearlSlot)) {
                            swapped = false;
                            return;
                        }
                    } else {
                        PacketUtils.setSelectedSlot(pearlSlot);
                    }
                }
            }
        }

        if (swapped && !thrown && timer.delay(throwDelay.getValue().floatValue() * 50f)) {
            if (clickSimulation.getValue()) {
                // Go through the real input pipeline: queued click edge, handled by
                // handleKeybinds later this tick with the spoofed miss hit result.
                HitResult original = spoofEntityToMiss();
                savedHitResult = original;
                restoreHitResultNextTick = true;
                KeyUtils.simulateClick(mc.options.keyUse);
            } else {
                // Direct startUseItem with a synchronous miss spoof so looking at an
                // entity throws the pearl instead of attacking it.
                HitResult original = spoofEntityToMiss();
                try {
                    ((IMinecraftAccessor) mc).invokeStartUseItem();
                } finally {
                    restoreHitResult(original);
                }
            }
            thrown = true;
            timer.reset();
        }

        if (thrown && swapBack.getValue()) {
            if (swapRootSlot == -1 || timer.delay(pearlDelay.getValue().floatValue() * 50f)) {
                if (swapRootSlot != -1) {
                    PacketUtils.setSelectedSlot(swapRootSlot);
                    swapRootSlot = -1;
                }
                swapped = false;
                thrown = false;
            }
        }
        prevKeyDown = isKeyDown;
    }

    private HitResult createMissFromPlayer() {
        if (mc.player == null) return null;
        Vec3 eye = mc.player.getEyePosition();
        return BlockHitResult.miss(eye, mc.player.getDirection(), BlockPos.containing(eye));
    }

    /** Replaces an entity hit result with a miss so use() throws instead of attacking. */
    private HitResult spoofEntityToMiss() {
        if (mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.ENTITY) {
            return mc.hitResult;
        }
        HitResult original = mc.hitResult;
        HitResult miss = createMissFromPlayer();
        if (miss != null) {
            mc.hitResult = miss;
        }
        return original;
    }

    private void restoreHitResult(HitResult hitResult) {
        if (hitResult != null) {
            mc.hitResult = hitResult;
        }
    }
}
