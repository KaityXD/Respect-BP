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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public class ConnectionMixin {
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
            if (RotationHandler.isSilentActive() && movePacket.hasRotation()) {
                float silentYaw = RotationHandler.getSilentYaw();
                float silentPitch = RotationHandler.getSilentPitch();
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
            }
        } else if (packet instanceof ServerboundUseItemPacket useItemPacket) {
            // 26.x use packets carry yaw/xRot and the server syncs the player's rotation
            // from them, so the projectile flies at the packet's rotation. Rewrite it
            // with the silent rotation (like echo's MixinMultiPlayerGameMode) or the
            // pearl/charge would launch at the real, un-aimed rotation. isSilentHeld()
            // covers throws sent at tick start, before this tick's aim ran.
            if (RotationHandler.isSilentActive() || RotationHandler.isSilentHeld()) {
                return new ServerboundUseItemPacket(
                        useItemPacket.getHand(), useItemPacket.getSequence(),
                        RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch()
                );
            }
        }
        return packet;
    }
}
