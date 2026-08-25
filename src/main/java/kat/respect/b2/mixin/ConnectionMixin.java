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

@Mixin(Connection.class)
public class ConnectionMixin {
    /**
     * The rotation the server currently believes we have (last rewritten move
     * packet). Use-item packets claim this rotation — never the live aim, which
     * may have moved since the server last heard from us.
     */
    @Unique private static float respectB2$lastSentYaw = Float.NaN;
    @Unique private static float respectB2$lastSentPitch = Float.NaN;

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
            // from them, so the projectile flies at the packet's rotation. Claim the
            // rotation the server already received (the last rotation packet, whether
            // silent-rewritten or vanilla), so the use never races a rotation the
            // server hasn't seen (BadPacketsJ) and no extra packets are injected
            // (Timer/TickTimer/duplicate aim). For a converging aim the last tick's
            // rotation is the aim — close enough for the projectile.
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
