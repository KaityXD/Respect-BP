package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.*;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * KnockbackDelay — Delays incoming velocity/knockback packets from the server,
 * giving the player extra ground time or air time to complete attack combos and hit resets.
 * Ported from Echo and Vape V4.
 */
public class KnockbackDelay extends Module {

    private final NumberSetting chance = new NumberSetting("Chance", "Chance to delay incoming knockback", 100.0, 0.0, 100.0, 1.0);
    private final RangeSetting airDelay = new RangeSetting("Air Delay", 0.0, 1000.0, 100.0, 250.0, 10.0);
    private final RangeSetting groundDelay = new RangeSetting("Ground Delay", 0.0, 1000.0, 50.0, 150.0, 10.0);

    private static final Minecraft mc = Minecraft.getInstance();

    private static final class QueuedPacket {
        final Packet<?> packet;
        final long timestamp;

        QueuedPacket(Packet<?> packet, long timestamp) {
            this.packet = packet;
            this.timestamp = timestamp;
        }
    }

    private final Queue<QueuedPacket> delayedPackets = new ConcurrentLinkedDeque<>();
    private float activeDelayMs = 0f;

    public KnockbackDelay() {
        super("KnockbackDelay", "Buffers incoming server velocity packets in the Netty inbound pipeline to desynchronize knockback application without tripping transaction timeout checks", Category.COMBAT);
        addSettings(chance, airDelay, groundDelay);
    }

    @Override
    protected void onEnable() {
        delayedPackets.clear();
        activeDelayMs = 0f;
    }

    @Override
    protected void onDisable() {
        flushPackets(false);
        activeDelayMs = 0f;
    }

    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null) {
            flushPackets(false);
            return;
        }
        flushPackets(true);
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null || event.isSend() || event.isCancelled()) {
            return;
        }

        Packet<?> packet = event.getPacket();
        if (packet == null) return;

        // Disconnect or position desync flushes instantly
        if (packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundRespawnPacket) {
            flushPackets(false);
            return;
        }

        if (packet instanceof ClientboundSetHealthPacket healthPacket) {
            if (healthPacket.getHealth() <= 0.0f) {
                flushPackets(false);
                return;
            }
        }

        boolean isMotionPacket = false;
        if (packet instanceof ClientboundSetEntityMotionPacket motion) {
            if (motion.id() == mc.player.getId()) {
                isMotionPacket = true;
            }
        } else if (packet instanceof ClientboundExplodePacket) {
            isMotionPacket = true;
        }

        if (isMotionPacket) {
            if (Math.random() * 100.0 > chance.getValue()) {
                return;
            }

            boolean inAir = !mc.player.onGround();
            activeDelayMs = inAir ? (float) airDelay.getRandomValue() : (float) groundDelay.getRandomValue();

            if (activeDelayMs <= 0.0f) {
                return;
            }

            flushPackets(true);

            delayedPackets.add(new QueuedPacket(packet, System.currentTimeMillis()));
            event.cancel();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void flushPackets(boolean onlyExpired) {
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) {
            delayedPackets.clear();
            return;
        }

        long now = System.currentTimeMillis();
        while (!delayedPackets.isEmpty()) {
            QueuedPacket queued = delayedPackets.peek();
            if (queued == null) break;

            if (onlyExpired) {
                long age = now - queued.timestamp;
                if (age < activeDelayMs) {
                    break;
                }
            }

            delayedPackets.poll();
            try {
                Packet packet = queued.packet;
                packet.handle((PacketListener) connection);
            } catch (Throwable ignored) {
            }
        }

        if (!onlyExpired) {
            delayedPackets.clear();
        }
    }
}
