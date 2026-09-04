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
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;

/**
 * Backtrack — port of LiquidBounce's ModuleBacktrack + BlinkManager.
 *
 * While a valid target is being tracked, ALL incoming packets are queued and delayed
 * for `delay` ms: the whole world freezes on the client, so enemies stay hittable at
 * their previous positions. Smart flush: if the target's real (delayed) position is
 * actually CLOSER to us than its stuck one, the backlog is flushed immediately — we
 * want to hit the enemy, not the opposite. Backtracking is gated by chance, a
 * cooldown after release (Next Backtrack Delay), a tracking buffer, a hurt-time pause
 * and an attack window (Last Attack Time To Work), keeping it anti-cheat-safe.
 */
public final class Backtrack extends Module {

    private final RangeSetting delayMs = new RangeSetting("Delay", 0.0, 1000.0, 100.0, 150.0, 10.0);
    private final NumberSetting range = new NumberSetting("Range", 3.0, 0.0, 10.0, 0.5);
    private final NumberSetting nextBacktrackDelay = new NumberSetting("Next Backtrack Delay", 5.0, 0.0, 2000.0, 1.0);
    private final NumberSetting trackingBuffer = new NumberSetting("Tracking Buffer", 500.0, 0.0, 2000.0, 10.0);
    private final NumberSetting chance = new NumberSetting("Chance", 50.0, 0.0, 100.0, 1.0);
    private final BooleanSetting pauseOnHurtTime = new BooleanSetting("Pause On Hurt Time", false);
    private final NumberSetting hurtTime = new NumberSetting("Hurt Time", 3.0, 0.0, 10.0, 1.0);
    private final EnumSetting<TargetMode> targetMode = new EnumSetting<>("Target Mode", TargetMode.ATTACK);
    private final NumberSetting lastAttackTimeToWork = new NumberSetting("Last Attack Time To Work", 1000.0, 0.0, 5000.0, 50.0);

    public enum TargetMode {
        ATTACK, RANGE
    }

    private static final class PacketSnapshot {
        final Packet<?> packet;
        final long timestamp;

        PacketSnapshot(Packet<?> packet, long timestamp) {
            this.packet = packet;
            this.timestamp = timestamp;
        }
    }

    /**
     * Tracks the delayed position of the target from vanilla movement packets
     * (ported from LB's TrackedEntityPosition, incl. the VecDeltaCodec delta decode).
     */
    private static final class TrackedEntityPosition {
        private final VecDeltaCodec codec = new VecDeltaCodec();

        void setBase(Vec3 base) {
            codec.setBase(base);
        }

        void setBaseFrom(Entity entity) {
            codec.setBase(entity.getPositionCodec().getBase());
        }

        /** Decodes the position the packet would move {@code target} to, or null. */
        Vec3 handlePacket(Packet<?> packet, ClientLevel level, Entity target) {
            Vec3 tracked;
            if (packet instanceof ClientboundMoveEntityPacket movePacket
                    && movePacket.getEntity(level) == target) {
                tracked = codec.decode(movePacket.getXa(), movePacket.getYa(), movePacket.getZa());
            } else if (packet instanceof ClientboundTeleportEntityPacket teleportPacket
                    && teleportPacket.id() == target.getId()) {
                tracked = teleportPacket.change().position();
            } else if (packet instanceof ClientboundEntityPositionSyncPacket syncPacket
                    && syncPacket.id() == target.getId()) {
                tracked = syncPacket.values().position();
            } else {
                return null;
            }
            codec.setBase(tracked);
            return tracked;
        }
    }

    private static final Minecraft mc = Minecraft.getInstance();

    private final Queue<PacketSnapshot> packetQueue = new ConcurrentLinkedQueue<>();
    private final TrackedEntityPosition position = new TrackedEntityPosition();

    private Entity target;
    private boolean shouldPause;
    private boolean chancePassed = true;
    private long nextAllowedBacktrackTime = 0;
    private long trackingBufferStart = 0;
    private long lastAttackTime = 0;
    private int currentDelayMs = 100;

    public Backtrack() {
        super("Backtrack", "Exploits server-side lag compensation engines (GrimAC, Intave, Vulcan) by delaying incoming entity movement packets to keep targets hittable at historical tick positions", Category.COMBAT);
        addSettings(delayMs, range, nextBacktrackDelay, trackingBuffer, chance, pauseOnHurtTime, hurtTime,
                targetMode, lastAttackTimeToWork);
    }

    @Override
    protected void onEnable() {
        clear(false, false);
    }

    @Override
    protected void onDisable() {
        clear(true, false);
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        lastAttackTime = System.currentTimeMillis();
        chancePassed = Math.random() * 100.0 < chance.getValue();
        if (targetMode.is(TargetMode.ATTACK)) {
            processTarget(event.getTarget());
        }
    }

    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null || mc.getConnection() == null) {
            clear(true, false);
            return;
        }

        if (targetMode.is(TargetMode.RANGE)) {
            Entity enemy = findNearestEnemy();
            if (enemy == null) {
                clear(true, true);
            } else {
                processTarget(enemy);
            }
        }

        boolean hadQueued = hasQueuedIncoming();
        if (shouldCancelPackets()) {
            long cutoff = System.currentTimeMillis() - currentDelayMs;
            flushWhere(snapshot -> snapshot.timestamp <= cutoff);
        } else if (hadQueued) {
            flushAll();
            clear(false, true);
        }

        if (!hasQueuedIncoming()) {
            currentDelayMs = (int) delayMs.getRandomValue();
        }
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null || event.isSend() || event.isCancelled()) {
            return;
        }

        Packet<?> packet = event.getPacket();
        if (packet == null) return;

        boolean shouldCancel = shouldCancelPackets();
        boolean hasQueued = hasQueuedIncoming();

        // Not lagging: let everything pass through
        if (!hasQueued && !shouldCancel) return;

        // Pass message-related packets and own hurt sounds
        if (packet instanceof ClientboundSystemChatPacket
                || packet instanceof ClientboundDisguisedChatPacket
                || packet instanceof ClientboundSoundPacket soundPacket
                && soundPacket.getSound().value() == SoundEvents.PLAYER_HURT) {
            return;
        }

        // Flush everything on teleport, disconnect, respawn or login
        if (packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundLoginPacket) {
            flushAll();
            clear(true, false);
            return;
        }

        // Flush everything on our own death
        if (packet instanceof ClientboundSetHealthPacket healthPacket && healthPacket.getHealth() <= 0.0f) {
            flushAll();
            clear(true, false);
            return;
        }

        // Smart flush: if the target's real position (from the delayed packet) is closer
        // to us than its stuck client position, process the backlog immediately — we
        // want to be able to hit the enemy, not the opposite.
        if (target != null) {
            Vec3 trackedPos = position.handlePacket(packet, mc.level, target);
            if (trackedPos != null
                    && trackedPos.distanceToSqr(mc.player.position())
                    < target.position().distanceToSqr(mc.player.position())) {
                flushAll();
                return;
            }
        }

        packetQueue.add(new PacketSnapshot(packet, System.currentTimeMillis()));
        event.cancel();
    }

    private void processTarget(Entity enemy) {
        shouldPause = enemy instanceof LivingEntity living && living.hurtTime >= hurtTime.getValueInt();

        if (!shouldBacktrack(enemy)) {
            return;
        }

        // Reset on enemy change and instantly track its position so the box is not stale
        if (enemy != target) {
            clear(true, false);
            position.setBaseFrom(enemy);
        }

        target = enemy;
    }

    private boolean shouldBacktrack(Entity target) {
        boolean inRange = mc.player.distanceToSqr(target) <= range.getValue() * range.getValue();
        if (inRange) {
            trackingBufferStart = System.currentTimeMillis();
        }
        boolean withinTrackingBuffer = System.currentTimeMillis() - trackingBufferStart
                <= trackingBuffer.getValueLong();

        return (inRange || withinTrackingBuffer)
                && isValidTarget(target)
                && mc.player.tickCount > 10
                && chancePassed
                && System.currentTimeMillis() >= nextAllowedBacktrackTime
                && !(pauseOnHurtTime.getValue() && shouldPause)
                && System.currentTimeMillis() - lastAttackTime <= lastAttackTimeToWork.getValueLong();
    }

    private boolean shouldCancelPackets() {
        return target != null && target.isAlive() && shouldBacktrack(target);
    }

    private boolean hasQueuedIncoming() {
        return !packetQueue.isEmpty();
    }

    private Entity findNearestEnemy() {
        if (mc.player == null || mc.level == null) return null;
        Entity nearest = null;
        double bestSq = range.getValue() * range.getValue();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(living)) continue;
            double distSq = mc.player.distanceToSqr(entity);
            if (distSq <= bestSq) {
                bestSq = distSq;
                nearest = entity;
            }
        }
        return nearest;
    }

    private void flushWhere(Predicate<PacketSnapshot> predicate) {
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) {
            packetQueue.clear();
            return;
        }
        Iterator<PacketSnapshot> iterator = packetQueue.iterator();
        while (iterator.hasNext()) {
            PacketSnapshot snapshot = iterator.next();
            if (!predicate.test(snapshot)) continue;
            iterator.remove();
            try {
                @SuppressWarnings({"rawtypes", "unchecked"})
                Packet rawPacket = snapshot.packet;
                rawPacket.handle((PacketListener) connection);
            } catch (Throwable ignored) {
            }
        }
    }

    private void flushAll() {
        flushWhere(snapshot -> true);
    }

    private void clear(boolean flush, boolean resetCooldown) {
        if (flush) {
            flushAll();
        }
        if (target != null && resetCooldown) {
            nextAllowedBacktrackTime = System.currentTimeMillis() + nextBacktrackDelay.getValueLong();
        }
        target = null;
        position.setBase(Vec3.ZERO);
    }

    private boolean isValidTarget(Entity entity) {
        if (entity == null || entity == mc.player || !entity.isAlive()) return false;
        if (!(entity instanceof LivingEntity living)) return false;
        if (AntiBot.isBot(living)) return false;
        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }
}
