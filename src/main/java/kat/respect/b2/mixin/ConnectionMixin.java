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
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public class ConnectionMixin {
    /** The rotation the server currently believes we have (last rewritten move packet). */
    @Unique private static float respectB2$lastSentYaw = Float.NaN;
    @Unique private static float respectB2$lastSentPitch = Float.NaN;

    /** Guards the rotation packet injected by {@link #respectB2$ensureRotationBeforeUse}. */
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
     * BadPackets J fix — a use-item packet may only claim a rotation the server has
     * already received. A stationary player with silent aim never sends a
     * rotation-carrying move packet (vanilla only emits PosRot when the REAL
     * rotation changed), so the rotation this use will claim is pushed to the server
     * first via an inline Rot packet. The use then always trails a move packet
     * carrying the exact same rotation, whether the player is moving or not.
     */
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"))
    private void respectB2$ensureRotationBeforeUse(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (respectB2$injectingRotation) return;
        if (!(packet instanceof ServerboundUseItemPacket)) return;
        if (!RotationHandler.isSilentActive() && !RotationHandler.isSilentHeld()) return;
        if (respectB2$serverHasRotation()) return;

        Minecraft mc = Minecraft.getInstance();
        float yaw = RotationHandler.getSilentYaw();
        float pitch = RotationHandler.getSilentPitch();
        boolean onGround = mc.player != null && mc.player.onGround();

        respectB2$injectingRotation = true;
        try {
            ((Connection) (Object) this).send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, onGround, false));
        } finally {
            respectB2$injectingRotation = false;
        }
        // The rewrite below only records lastSent while silentActive — the
        // keybind-time use (silentHeld, silentActive false) would otherwise
        // re-inject a Rot before every single use.
        respectB2$lastSentYaw = yaw;
        respectB2$lastSentPitch = pitch;
    }

    @Unique
    private static boolean respectB2$serverHasRotation() {
        if (Float.isNaN(respectB2$lastSentYaw)) return false;
        float silentYaw = RotationHandler.getSilentYaw();
        float silentPitch = RotationHandler.getSilentPitch();
        return Math.abs(RotationHandler.getAngleDifference(silentYaw, respectB2$lastSentYaw)) < 0.0001f
                && Math.abs(silentPitch - respectB2$lastSentPitch) < 0.0001f;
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
                return new ServerboundUseItemPacket(
                        useItemPacket.getHand(), useItemPacket.getSequence(),
                        RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch()
                );
            }
        }
        return packet;
    }
}
