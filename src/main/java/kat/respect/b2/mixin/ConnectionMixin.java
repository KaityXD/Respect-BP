package kat.respect.b2.mixin;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Relative;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public class ConnectionMixin {
    /**
     * The rotation the server currently believes we have — the rotation of the last
     * rotation-carrying packet that reached it. Kept exact LiquidBounce-style: every
     * rotation source updates it (rewritten move packets, use-item packets, and
     * server-side rotation corrections).
     */
    @Unique private static float respectB2$lastSentYaw = Float.NaN;
    @Unique private static float respectB2$lastSentPitch = Float.NaN;

    @Inject(method = "channelRead0", at = @At("HEAD"), cancellable = true)
    private void onPacketRecv(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
        // Server rotation corrections (teleports/setbacks) change what the server
        // believes we look at — re-sync the tracked rotation so subsequent packets
        // are validated against the corrected rotation instead of a stale one.
        if (packet instanceof ClientboundPlayerPositionPacket positionPacket) {
            boolean relativeYaw = positionPacket.relatives().contains(Relative.Y_ROT);
            boolean relativePitch = positionPacket.relatives().contains(Relative.X_ROT);
            float yaw = positionPacket.change().yRot()
                    + (relativeYaw ? respectB2$lastYawOrZero() : 0.0f);
            float pitch = Mth.clamp(positionPacket.change().xRot()
                    + (relativePitch ? respectB2$lastPitchOrZero() : 0.0f), -90.0f, 90.0f);
            respectB2$lastSentYaw = yaw;
            respectB2$lastSentPitch = pitch;
        } else if (packet instanceof ClientboundPlayerRotationPacket rotationPacket) {
            float yaw = rotationPacket.yRot()
                    + (rotationPacket.relativeY() ? respectB2$lastYawOrZero() : 0.0f);
            float pitch = Mth.clamp(rotationPacket.xRot()
                    + (rotationPacket.relativeX() ? respectB2$lastPitchOrZero() : 0.0f), -90.0f, 90.0f);
            respectB2$lastSentYaw = yaw;
            respectB2$lastSentPitch = pitch;
        }

        PacketEvent event = new PacketEvent(PacketEvent.Direction.RECEIVE, packet);
        EventBus.INSTANCE.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    @Unique
    private static float respectB2$lastYawOrZero() {
        return Float.isNaN(respectB2$lastSentYaw) ? 0.0f : respectB2$lastSentYaw;
    }

    @Unique
    private static float respectB2$lastPitchOrZero() {
        return Float.isNaN(respectB2$lastSentPitch) ? 0.0f : respectB2$lastSentPitch;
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
            // The server snaps the player's rotation from use packets (the vanilla
            // handleUseItem absSnapRotationTo), so they are a rotation source too: the
            // rotation they carry — rewritten at construction to the same-tick silent
            // aim by MixinServerboundUseItemPacket — becomes the server's rotation.
            respectB2$lastSentYaw = useItemPacket.getYRot();
            respectB2$lastSentPitch = useItemPacket.getXRot();
        }
        return packet;
    }
}
