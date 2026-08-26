package kat.respect.b2.mixin;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;
import java.util.Queue;

@Mixin(Connection.class)
public class ConnectionMixin {
    /**
     * The rotation the server currently believes we have — the rotation of the last
     * rotation-carrying move packet, silent-rewritten or vanilla. Use-item packets
     * may only claim this rotation.
     */
    @Unique private static float respectB2$lastSentYaw = Float.NaN;
    @Unique private static float respectB2$lastSentPitch = Float.NaN;

    /** Guards the packets injected by {@link #respectB2$flushUseQueue}. */
    @Unique private static boolean respectB2$injectingRotation = false;

    /** Use-item packets waiting for the rotation they claim to reach the server first. */
    @Unique private static final Queue<ServerboundUseItemPacket> respectB2$useQueue = new ArrayDeque<>();

    @Inject(method = "channelRead0", at = @At("HEAD"), cancellable = true)
    private void onPacketRecv(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
        PacketEvent event = new PacketEvent(PacketEvent.Direction.RECEIVE, packet);
        EventBus.INSTANCE.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), cancellable = true)
    private void onPacketSend(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        PacketEvent event = new PacketEvent(PacketEvent.Direction.SEND, packet);
        EventBus.INSTANCE.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    /**
     * BadPacketsJ fix — a use-item packet may only claim a rotation the server has
     * already received. A silent aim changes at aiStep head, before the rotation
     * packet that carries it, so a use sent in that window would claim a rotation the
     * server (and the same tick's move packet) doesn't have yet. Such uses are queued
     * and flushed right after the next rotation-carrying move packet — the rotation
     * the aim changed to is always sent that same tick by the rotation-changed hook —
     * so the use always trails a move packet with the exact same rotation.
     */
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), cancellable = true)
    private void respectB2$queueUsePacket(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (respectB2$injectingRotation) return;
        if (!(packet instanceof ServerboundUseItemPacket useItemPacket)) return;
        if (!RotationHandler.isSilentActive() && !RotationHandler.isSilentHeld()) return;
        if (respectB2$serverHasRotation()) return;

        respectB2$useQueue.add(useItemPacket);
        ci.cancel();
    }

    @Unique
    private static boolean respectB2$serverHasRotation() {
        if (Float.isNaN(respectB2$lastSentYaw)) return false;
        float silentYaw = RotationHandler.getSilentYaw();
        float silentPitch = RotationHandler.getSilentPitch();
        return Math.abs(RotationHandler.getAngleDifference(silentYaw, respectB2$lastSentYaw)) < 0.0001f
                && Math.abs(silentPitch - respectB2$lastSentPitch) < 0.0001f;
    }

    /** Sends the queued uses, each claiming the rotation the server just received. */
    @Unique
    private void respectB2$flushUseQueue() {
        if (respectB2$useQueue.isEmpty()) return;
        respectB2$injectingRotation = true;
        try {
            ServerboundUseItemPacket use;
            while ((use = respectB2$useQueue.poll()) != null) {
                float yaw = Float.isNaN(respectB2$lastSentYaw) ? RotationHandler.getSilentYaw() : respectB2$lastSentYaw;
                float pitch = Float.isNaN(respectB2$lastSentPitch) ? RotationHandler.getSilentPitch() : respectB2$lastSentPitch;
                ((Connection) (Object) this).send(new ServerboundUseItemPacket(
                        use.getHand(), use.getSequence(), yaw, pitch
                ));
            }
        } finally {
            respectB2$injectingRotation = false;
        }
    }

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("RETURN"))
    private void respectB2$flushQueuedUses(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (respectB2$injectingRotation || respectB2$useQueue.isEmpty()) return;
        boolean rotationSent = packet instanceof ServerboundMovePlayerPacket movePacket && movePacket.hasRotation();
        // Flush after every rotation-carrying move packet. When the silent rotation
        // has ended, flush after any packet so the queue can never stall.
        if (!rotationSent && (RotationHandler.isSilentActive() || RotationHandler.isSilentHeld())) return;
        respectB2$flushUseQueue();
    }

    @ModifyVariable(
            method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
            at = @At("HEAD"),
            ordinal = 0,
            argsOnly = true
    )
    private Packet<?> respectB2$modifySilentRotationPacket(Packet<?> packet) {
        if (packet instanceof ServerboundMovePlayerPacket movePacket) {
            // Track the rotation of EVERY rotation-carrying move packet — rewritten
            // with the silent rotation while one is active, plain vanilla otherwise —
            // so lastSent always equals the rotation the server actually has. The
            // silentHeld linger tick intentionally passes through un-rewritten: that
            // Rot carries the real rotation and cleanly re-syncs the server after the
            // aim ends.
            if (movePacket.hasRotation()) {
                if (RotationHandler.isSilentActive()) {
                    float silentYaw = RotationHandler.getSilentYaw();
                    float silentPitch = RotationHandler.getSilentPitch();
                    respectB2$lastSentYaw = silentYaw;
                    respectB2$lastSentPitch = silentPitch;
                    if (movePacket instanceof ServerboundMovePlayerPacket.PosRot posRot) {
                        return new ServerboundMovePlayerPacket.PosRot(
                                posRot.getX(0), posRot.getY(0), posRot.getZ(0),
                                silentYaw, silentPitch, posRot.isOnGround(), false
                        );
                    } else if (movePacket instanceof ServerboundMovePlayerPacket.Rot rot) {
                        return new ServerboundMovePlayerPacket.Rot(
                                silentYaw, silentPitch, rot.isOnGround(), false
                        );
                    }
                } else {
                    respectB2$lastSentYaw = movePacket.getYRot(0);
                    respectB2$lastSentPitch = movePacket.getXRot(0);
                }
            }
        } else if (packet instanceof ServerboundUseItemPacket useItemPacket) {
            // 26.x use packets carry yaw/xRot and the server syncs the player's rotation
            // from them, so the projectile flies at the packet's rotation. Rewrite the
            // pass-through uses (those the queue let through) with the rotation the
            // server already received — which equals the current silent rotation by the
            // queue's serverHasRotation gate.
            if ((RotationHandler.isSilentActive() || RotationHandler.isSilentHeld())
                    && !Float.isNaN(respectB2$lastSentYaw)) {
                return new ServerboundUseItemPacket(
                        useItemPacket.getHand(), useItemPacket.getSequence(),
                        respectB2$lastSentYaw, respectB2$lastSentPitch
                );
            }
        }
        return packet;
    }
}
