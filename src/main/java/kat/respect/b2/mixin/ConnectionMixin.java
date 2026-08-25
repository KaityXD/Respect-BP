package kat.respect.b2.mixin;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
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
     * server currently believes we have.
     */
    @Unique private static float respectB2$lastSentYaw = Float.NaN;
    @Unique private static float respectB2$lastSentPitch = Float.NaN;

    /** Guards the rotation packet injected by {@link #respectB2$announceRotation}. */
    @Unique private static boolean respectB2$injectingRotation = false;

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
     * Makes sure the server already knows the given rotation before the next packet
     * goes out. While airborne sendPosition is skipped, so the server's view of our
     * rotation can be stale — any packet that claims a different rotation (BadPackets
     * J on use, rotation-place on block interactions) gets flagged. Injecting a Rot
     * packet first brings the server's view up to date and keeps everything legal.
     */
    @Unique
    private void respectB2$announceRotation(float yaw, float pitch) {
        if (Float.isNaN(respectB2$lastSentYaw)) {
            respectB2$lastSentYaw = yaw;
            respectB2$lastSentPitch = pitch;
            return;
        }
        if (Math.abs(RotationHandler.getAngleDifference(yaw, respectB2$lastSentYaw)) < 0.0001f
                && Math.abs(pitch - respectB2$lastSentPitch) < 0.0001f) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean onGround = mc.player != null && mc.player.onGround();
        respectB2$injectingRotation = true;
        try {
            ((Connection) (Object) this).send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, onGround, false));
        } finally {
            respectB2$injectingRotation = false;
        }
        respectB2$lastSentYaw = yaw;
        respectB2$lastSentPitch = pitch;
    }

    @ModifyVariable(
            method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
            at = @At("HEAD"),
            ordinal = 0,
            argsOnly = true
    )
    private Packet<?> respectB2$modifySilentRotationPacket(Packet<?> packet) {
        if (respectB2$injectingRotation) return packet;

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
                float yaw = RotationHandler.getSilentYaw();
                float pitch = RotationHandler.getSilentPitch();
                // Announce first so the server already has this rotation (mid-air the
                // move packets stop flowing and the server's view goes stale — the
                // BadPackets J flag on DiveBomb-style mid-air throws).
                respectB2$announceRotation(yaw, pitch);
                return new ServerboundUseItemPacket(
                        useItemPacket.getHand(), useItemPacket.getSequence(),
                        yaw, pitch
                );
            }
        } else if (packet instanceof ServerboundUseItemOnPacket) {
            // Place/interact packets carry no rotation, but the server validates them
            // against its last-known rotation — which is the silent aim, not the block
            // the player is actually looking at (the "rotation place" flag). Announce
            // the real view first so the place lines up with the rotation the server has.
            if (RotationHandler.isSilentActive() || RotationHandler.isSilentHeld()) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    respectB2$announceRotation(mc.player.getYRot(), mc.player.getXRot());
                }
            }
        }
        return packet;
    }
}
