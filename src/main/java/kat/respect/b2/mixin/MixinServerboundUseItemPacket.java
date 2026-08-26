package kat.respect.b2.mixin;

import kat.respect.b2.rotation.RotationManager;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * LiquidBounce-style item-use rotation fix (see LB's MixinServerboundUseItemPacket):
 * a use packet is rewritten at construction to carry the currently managed rotation —
 * the exact rotation the same tick's move packet carries. The use then goes out
 * immediately, before that move packet, in vanilla order [Use][PosRot], so the server
 * validates the use rotation against the rotation of THIS tick's move packet.
 *
 * The old queue-and-flush approach held the use until after the move packet, which put
 * the use into the NEXT tick window: the anti-cheat then compared the use rotation
 * against the following move packet's rotation (which keeps changing while the aim
 * moves) → "rotation did not match the item use rotation tick" (BadPacketsJ), and the
 * delayed packet landing between movement packets → Post flags.
 */
@Mixin(ServerboundUseItemPacket.class)
public abstract class MixinServerboundUseItemPacket {

    @Mutable
    @Shadow
    @Final
    private float yRot;

    @Mutable
    @Shadow
    @Final
    private float xRot;

    @Inject(method = "<init>(Lnet/minecraft/world/InteractionHand;IFF)V", at = @At("RETURN"))
    private void respectB2$modifyRotation(InteractionHand hand, int sequence, float yRot, float xRot, CallbackInfo ci) {
        float[] rotation = RotationManager.getPacketRotation();
        if (rotation == null) {
            return;
        }
        this.yRot = rotation[0];
        this.xRot = rotation[1];
    }
}
