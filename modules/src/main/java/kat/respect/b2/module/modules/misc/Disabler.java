package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;

import java.util.ArrayDeque;
import java.util.Deque;

public class Disabler extends Module {

    private final BooleanSetting holdBind = new BooleanSetting("Hold Bind", false);
    private final ModeSetting mode = new ModeSetting("Mode", "Grim",
            "Grim", "Vulcan", "Verus", "Watchdog", "Matrix", "CubeCraft", "Delay", "Duplicate");
    private final NumberSetting delay = new NumberSetting("Delay", 0.0, 10000.0, 5000.0, 50.0);
    private final BooleanSetting cancelKeepAlive = new BooleanSetting("Cancel KeepAlive", false);
    private final BooleanSetting sendDuplicate = new BooleanSetting("Send Duplicate", false);

    private final Deque<Packet<?>> delayedPackets = new ArrayDeque<>();
    private long lastFlushTime = 0L;
    private int vulcanTicks = 0;

    public Disabler() {
        super("Disabler", "Disables or bypasses server anticheat checks", Category.MISC);
        addPublicSettings(holdBind, mode, delay, cancelKeepAlive, sendDuplicate);
    }

    @Override
    protected void onEnable() {
        delayedPackets.clear();
        lastFlushTime = System.currentTimeMillis();
        vulcanTicks = 0;
    }

    @Override
    protected void onDisable() {
        flushPackets();
        vulcanTicks = 0;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled() || mc.player == null) return;

        long now = System.currentTimeMillis();
        long flushDelay = delay.getValueLong();

        if (flushDelay > 0 && now - lastFlushTime >= flushDelay) {
            flushPackets();
            lastFlushTime = now;
        }

        vulcanTicks++;
    }

    @EventHandler
    public void onPacketSend(PacketEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (event.getDirection() != PacketEvent.Direction.SEND) return;

        Packet<?> packet = event.getPacket();

        if (cancelKeepAlive.getValue() && packet instanceof ServerboundKeepAlivePacket) {
            event.cancel();
            return;
        }

        String curMode = mode.getValue();
        switch (curMode) {
            case "Grim" -> {
                if (packet instanceof ServerboundPongPacket) {
                    delayedPackets.add(packet);
                    event.cancel();
                } else if (packet instanceof ServerboundKeepAlivePacket && cancelKeepAlive.getValue()) {
                    event.cancel();
                }
            }
            case "Vulcan" -> {
                if (packet instanceof ServerboundPlayerCommandPacket cmd) {
                    if (cmd.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING
                            || cmd.getAction() == ServerboundPlayerCommandPacket.Action.STOP_SPRINTING) {
                        if (vulcanTicks % 2 == 0) {
                            event.cancel();
                        }
                    }
                }
            }
            case "Verus" -> {
                if (packet instanceof ServerboundKeepAlivePacket) {
                    delayedPackets.add(packet);
                    event.cancel();
                }
            }
            case "Watchdog" -> {
                if (packet instanceof ServerboundMovePlayerPacket && sendDuplicate.getValue()) {
                    if (Math.random() < 0.15) {
                        try {
                            mc.getConnection().send(packet);
                        } catch (Throwable ignored) {}
                    }
                }
            }
            case "Matrix" -> {
                if (packet instanceof ServerboundMovePlayerPacket && sendDuplicate.getValue()) {
                    if (Math.random() < 0.20) {
                        try {
                            mc.getConnection().send(packet);
                        } catch (Throwable ignored) {}
                    }
                }
            }
            case "CubeCraft" -> {
                if (packet instanceof ServerboundMovePlayerPacket) {
                    if (sendDuplicate.getValue() && Math.random() < 0.25) {
                        try {
                            mc.getConnection().send(packet);
                        } catch (Throwable ignored) {}
                    }
                }
            }
            case "Delay" -> {
                if (packet instanceof ServerboundMovePlayerPacket) {
                    delayedPackets.add(packet);
                    event.cancel();
                }
            }
            case "Duplicate" -> {
                if (packet instanceof ServerboundMovePlayerPacket) {
                    try {
                        mc.getConnection().send(packet);
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    private void flushPackets() {
        if (mc.getConnection() == null) {
            delayedPackets.clear();
            return;
        }
        while (!delayedPackets.isEmpty()) {
            Packet<?> p = delayedPackets.poll();
            try {
                mc.getConnection().send(p);
            } catch (Throwable ignored) {}
        }
    }
}
