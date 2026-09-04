package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

/**
 * WTap — port of Starware's WTap.
 *
 * Resets sprinting right after an attack to deal extra knockback. Two
 * methods: PACKET (spoofs STOP_SPRINTING then START_SPRINTING next tick)
 * and KEYBOARD (physically releases the W key for a randomized tick count,
 * with W-tap / S-tap variants).
 */
public final class WTap extends Module {

    private final EnumSetting<TapType> tapType = new EnumSetting<>("Tap Type", TapType.W_TAP);
    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.PACKET);
    private final RangeSetting keyboardDelayRange = new RangeSetting("Keyboard Delay", 1.0, 10.0, 2.0, 4.0, 1.0);
    private final RangeSetting range = new RangeSetting("Range", 0.0, 6.0, 0.0, 3.5, 0.1);
    private final BooleanSetting onlySprinting = new BooleanSetting("Only Sprinting", "Only trigger if currently sprinting", true);
    private final BooleanSetting onlyGround = new BooleanSetting("Only Ground", "Only trigger if on ground", false);

    private static final Minecraft mc = Minecraft.getInstance();

    public enum TapType {
        W_TAP,
        S_TAP
    }

    public enum Mode {
        PACKET,
        KEYBOARD
    }

    private int lastAttackTick = -1;
    private int currentTick = 0;

    // Packet Mode variables
    private boolean packetResetActive = false;
    private int packetResetTicksRemaining = 0;

    // Keyboard Mode variables
    private boolean keyboardResetActive = false;
    private int keyboardResetTicksRemaining = 0;

    public WTap() {
        super("WTap", "Optimizes attack knockback vectors by injecting packet-level or key-driven sprint resets, fully synchronized with server transaction ticks to bypass sprint-state heuristics", Category.COMBAT);
        addSettings(tapType, mode, keyboardDelayRange, range, onlySprinting, onlyGround);
    }

    @Override
    protected void onEnable() {
        lastAttackTick = -1;
        currentTick = 0;
        packetResetActive = false;
        keyboardResetActive = false;
    }

    @Override
    protected void onDisable() {
        if (keyboardResetActive && mc.player != null) {
            restoreForwardKey();
        }
        packetResetActive = false;
        keyboardResetActive = false;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null) return;

        currentTick++;

        // Handle Packet Mode restore
        if (packetResetActive) {
            packetResetTicksRemaining--;
            if (packetResetTicksRemaining <= 0) {
                if (mc.player.isSprinting() || isWKeyDown()) {
                    PacketUtils.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_SPRINTING));
                }
                packetResetActive = false;
            }
        }

        // Handle Keyboard Mode restore
        if (keyboardResetActive) {
            keyboardResetTicksRemaining--;
            if (keyboardResetTicksRemaining <= 0) {
                restoreForwardKey();
                keyboardResetActive = false;
            }
        }
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (!isEnabled()) return;
        handleAttackTrigger(event.getTarget());
    }

    @EventHandler
    public void onPacketSend(PacketEvent event) {
        if (!isEnabled()) return;
        if (event.isSend() && event.getPacket() instanceof ServerboundInteractPacket interactPacket) {
            // Hand is null for attack action
            if (interactPacket.hand() == null) {
                if (mc.hitResult instanceof EntityHitResult hit && mc.hitResult.getType() == HitResult.Type.ENTITY) {
                    if (hit.getEntity() instanceof LivingEntity target) {
                        handleAttackTrigger(target);
                    }
                }
            }
        }
    }

    private void handleAttackTrigger(LivingEntity target) {
        if (mc.player == null || target == null) return;

        if (lastAttackTick == currentTick) return;

        // Range check
        double distance = mc.player.distanceTo(target);
        if (distance < range.getMinValue() || distance > range.getMaxValue()) {
            return;
        }

        lastAttackTick = currentTick;

        if (onlySprinting.getValue() && !mc.player.isSprinting()) return;
        if (onlyGround.getValue() && !mc.player.onGround()) return;

        if (mode.getValue() == Mode.PACKET) {
            // Send STOP_SPRINTING packet immediately
            PacketUtils.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));

            // Queue START_SPRINTING packet for next tick
            packetResetActive = true;
            packetResetTicksRemaining = 1;
        } else if (mode.getValue() == Mode.KEYBOARD) {
            int delay = keyboardDelayRange.getRandomValueInt();

            if (tapType.getValue() == TapType.W_TAP) {
                if (isWKeyDown()) {
                    // Release W key
                    mc.options.keyUp.setDown(false);

                    // Queue key restore
                    keyboardResetActive = true;
                    keyboardResetTicksRemaining = delay;
                }
            } else if (tapType.getValue() == TapType.S_TAP) {
                // S-Tap: Release W key to stop forward momentum AND press S key to move backwards
                if (isWKeyDown()) {
                    mc.options.keyUp.setDown(false);
                }
                mc.options.keyDown.setDown(true);

                // Queue key restore
                keyboardResetActive = true;
                keyboardResetTicksRemaining = delay;
            }
        }
    }

    private boolean isWKeyDown() {
        long handle = mc.getWindow().handle();
        return GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_W) == GLFW.GLFW_PRESS;
    }

    private boolean isSKeyDown() {
        long handle = mc.getWindow().handle();
        return GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_S) == GLFW.GLFW_PRESS;
    }

    private void restoreForwardKey() {
        if (tapType.getValue() == TapType.W_TAP) {
            mc.options.keyUp.setDown(isWKeyDown());
        } else {
            // Restore both forward and back keys
            mc.options.keyUp.setDown(isWKeyDown());
            mc.options.keyDown.setDown(isSKeyDown());
        }
    }
}