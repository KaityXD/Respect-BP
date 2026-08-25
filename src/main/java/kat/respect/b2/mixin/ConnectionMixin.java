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
     * The last rotation we actually sent in a move/rotation packet — the rotation the
     * server currently believes we have. Use-item packets must carry this value, not
     * the newest silent rotation: a use sent mid-tick (before that tick's move packet)
     * would otherwise announce a rotation the server has never seen, which is exactly
     * the BadPackets J ("rotation mismatch on use") flag.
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
            if (RotationHandler.isSilentActive() && movePacket.hasRotation()) {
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
            }
        } else if (packet instanceof ServerboundUseItemPacket useItemPacket) {
            // 26.x use packets carry yaw/xRot and the server syncs the player's rotation
            // from them, so the projectile flies at the packet's rotation. Rewrite it
            // with the silent rotation (like echo's MixinMultiPlayerGameMode) or the
            // pearl/charge would launch at the real, un-aimed rotation. isSilentHeld()
            // covers throws sent at tick start, before this tick's aim ran.
            if (RotationHandler.isSilentActive() || RotationHandler.isSilentHeld()) {
                // BadPackets J safety: use the rotation from the last packet we actually
                // sent, so the use never races ahead of the server's view of our rotation.
                float yaw = Float.isNaN(respectB2$lastSentYaw) ? RotationHandler.getSilentYaw() : respectB2$lastSentYaw;
                float pitch = Float.isNaN(respectB2$lastSentPitch) ? RotationHandler.getSilentPitch() : respectB2$lastSentPitch;
                return new ServerboundUseItemPacket(
                        useItemPacket.getHand(), useItemPacket.getSequence(),
                        yaw, pitch
                );
            }
        }
        return packet;
    }
}
