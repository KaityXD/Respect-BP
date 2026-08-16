package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Backtrack — Delays incoming entity position and movement packets for attacked targets,
 * keeping their hitboxes accessible at previous ticks for easy combo continuation and reach advantage.
 * Ported from Vape V4 and Echo.
 */
public class Backtrack extends Module {

    private final RangeSetting delayMs = new RangeSetting("Delay", 0.0, 500.0, 150.0, 250.0, 10.0);
    private final NumberSetting range = new NumberSetting("Range", "Max distance to keep delaying packets", 6.0, 3.0, 12.0, 0.5);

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
    private LivingEntity target;
    private float activeDelayMs;

    public Backtrack() {
        super("Backtrack", "Delays enemy position updates allowing hits on previous tick positions", Category.COMBAT);
        addSettings(delayMs, range);
    }

    @Override
    protected void onEnable() {
        delayedPackets.clear();
        target = null;
        activeDelayMs = 0;
    }

    @Override
    protected void onDisable() {
        flushPackets(false);
        target = null;
        activeDelayMs = 0;
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (event.getTarget() instanceof LivingEntity living && isValidTarget(living)) {
            target = living;
            activeDelayMs = (float) delayMs.getRandomValue();
        }
    }

    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null) {
            flushPackets(false);
            target = null;
            return;
        }

        if (!hasValidTarget()) {
            flushPackets(false);
            target = null;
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

        // Disconnect or respawn/teleport resets require an instant flush
        if (packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundRespawnPacket) {
            flushPackets(false);
            target = null;
            return;
        }

        if (packet instanceof ClientboundSetHealthPacket healthPacket) {
            if (healthPacket.getHealth() <= 0.0f) {
                flushPackets(false);
                target = null;
                return;
            }
        }

        if (!hasValidTarget()) {
            flushPackets(false);
            target = null;
            return;
        }

        // Check if packet relates to our current target
        if (isTargetPacket(packet)) {
            if (activeDelayMs <= 0.0f) {
                activeDelayMs = (float) delayMs.getRandomValue();
            }

            flushPackets(true);

            delayedPackets.add(new QueuedPacket(packet, System.currentTimeMillis()));
            event.cancel();

            QueuedPacket oldest = delayedPackets.peek();
            if (oldest != null && System.currentTimeMillis() - oldest.timestamp > activeDelayMs) {
                flushPackets(false);
            }
        }
    }

    private boolean isTargetPacket(Packet<?> packet) {
        if (target == null || mc.level == null) return false;
        int targetId = target.getId();

        if (packet instanceof ClientboundMoveEntityPacket movePacket) {
            Entity entity = movePacket.getEntity(mc.level);
            return entity != null && entity.getId() == targetId;
        }
        if (packet instanceof ClientboundTeleportEntityPacket teleportPacket) {
            return teleportPacket.id() == targetId;
        }
        if (packet instanceof ClientboundEntityPositionSyncPacket syncPacket) {
            return syncPacket.id() == targetId;
        }
        if (packet instanceof ClientboundSetEntityMotionPacket motionPacket) {
            return motionPacket.id() == targetId;
        }
        return false;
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

    private boolean hasValidTarget() {
        if (target == null || target.isRemoved() || !target.isAlive() || mc.player == null) {
            return false;
        }
        double maxDist = range.getValue();
        return mc.player.distanceToSqr(target) <= maxDist * maxDist;
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (entity == null || entity == mc.player || !entity.isAlive()) return false;
        if (AntiBot.isBot(entity)) return false;
        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }
}
