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
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

public class Disabler extends Module {

    private final BooleanSetting holdBind = new BooleanSetting("Hold Bind", false);
    private final ModeSetting mode = new ModeSetting("Mode", "CubeCraft", "CubeCraft", "Grim", "Vulcan", "Verus", "Delay", "Duplicate");
    private final NumberSetting delay = new NumberSetting("Delay", 0.0, 10000.0, 5500.0, 50.0);
    private final BooleanSetting cancelKeepAlive = new BooleanSetting("Cancel KeepAlive", false);
    private final BooleanSetting sendDuplicate = new BooleanSetting("Send Duplicate", false);

    private final Deque<Packet<?>> delayedPackets = new ArrayDeque<>();
    private long lastFlushTime = 0L;

    public Disabler() {
        super("Disabler", "Disables or bypasses server anticheat checks", Category.MISC);
        addPublicSettings(holdBind, mode, delay, cancelKeepAlive, sendDuplicate);
    }

    @Override
    protected void onEnable() {
        delayedPackets.clear();
        lastFlushTime = System.currentTimeMillis();
    }

    @Override
    protected void onDisable() {
        flushPackets();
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
            case "Grim", "Vulcan", "Verus" -> {
                // Post-check smoothing
                if (cancelKeepAlive.getValue() && packet instanceof ServerboundKeepAlivePacket) {
                    event.cancel();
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
