package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

public final class WTap extends Module {

    private final EnumSetting<TapType> tapType = new EnumSetting<>("Tap Type", TapType.W_TAP);
    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.PACKET);
    private final RangeSetting keyboardDelayRange = new RangeSetting("Keyboard Delay", 1.0, 10.0, 2.0, 4.0, 1.0);
    private final RangeSetting range = new RangeSetting("Range", 0.0, 6.0, 0.0, 3.5, 0.1);
    private final NumberSetting sTapDistance = new NumberSetting("S-Tap Distance", "Distance threshold below which S-Tap is used in Dynamic mode", 2.2, 0.5, 4.0, 0.1);
    private final BooleanSetting onlySprinting = new BooleanSetting("Only Sprinting", "Only trigger if currently sprinting", true);
    private final BooleanSetting onlyGround = new BooleanSetting("Only Ground", "Only trigger if on ground", false);

    private static final Minecraft mc = Minecraft.getInstance();

    public enum TapType {
        W_TAP,
        S_TAP,
        DYNAMIC
    }

    public enum Mode {
        PACKET,
        KEYBOARD
    }

    private int lastAttackTick = -1;
    private int currentTick = 0;

    private boolean packetResetActive = false;
    private int packetResetTicksRemaining = 0;

    private boolean keyboardResetActive = false;
    private int keyboardResetTicksRemaining = 0;

    public WTap() {
        super("WTap", "Resets your sprint when hitting to deal more knockback", Category.COMBAT);
        tapType.setVisibility(() -> mode.getValue() == Mode.KEYBOARD);
        keyboardDelayRange.setVisibility(() -> mode.getValue() == Mode.KEYBOARD);
        sTapDistance.setVisibility(() -> mode.getValue() == Mode.KEYBOARD && tapType.getValue() == TapType.DYNAMIC);
        addSettings(tapType, mode, keyboardDelayRange, range, sTapDistance, onlySprinting, onlyGround);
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

        if (packetResetActive) {
            packetResetTicksRemaining--;
            if (packetResetTicksRemaining <= 0) {
                if (mc.player.isSprinting() || isWKeyDown()) {
                    PacketUtils.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_SPRINTING));
                }
                packetResetActive = false;
            }
        }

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

        double distance = mc.player.distanceTo(target);
        if (distance < range.getMinValue() || distance > range.getMaxValue()) {
            return;
        }

        lastAttackTick = currentTick;

        if (onlySprinting.getValue() && !mc.player.isSprinting()) return;
        if (onlyGround.getValue() && !mc.player.onGround()) return;

        if (mode.getValue() == Mode.PACKET) {

            PacketUtils.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));

            packetResetActive = true;
            packetResetTicksRemaining = 1;
        } else if (mode.getValue() == Mode.KEYBOARD) {
            int delay = keyboardDelayRange.getRandomValueInt();
            TapType active = tapType.getValue();
            if (active == TapType.DYNAMIC) {
                active = (distance <= sTapDistance.getValue()) ? TapType.S_TAP : TapType.W_TAP;
            }

            if (active == TapType.W_TAP) {
                if (isWKeyDown()) {
                    mc.options.keyUp.setDown(false);
                    keyboardResetActive = true;
                    keyboardResetTicksRemaining = delay;
                }
            } else if (active == TapType.S_TAP) {
                if (isWKeyDown()) {
                    mc.options.keyUp.setDown(false);
                }
                mc.options.keyDown.setDown(true);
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
        mc.options.keyUp.setDown(isWKeyDown());
        mc.options.keyDown.setDown(isSKeyDown());
    }
}
