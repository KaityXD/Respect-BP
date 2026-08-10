package kat.respect.b2.mixin;

import kat.respect.b2.module.modules.movement.MovementFix;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends ClientInput {

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
            method = "tick",
            at = @At(value = "NEW", target = "(ZZZZZZZ)Lnet/minecraft/world/entity/player/Input;")
    )
    private Input respectB2$modifyMovementInput(Input original) {
        return MovementFix.correctInput(original);
    }
}
