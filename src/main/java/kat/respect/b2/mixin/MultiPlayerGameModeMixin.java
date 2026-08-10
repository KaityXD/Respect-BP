package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.AttackEvent;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeMixin {
    @Inject(method = {"attack", "method_2918"}, at = @At("HEAD"), cancellable = true)
    private void respectB2$onAttackEntity(Player player, Entity target, CallbackInfo ci) {
        if (target instanceof LivingEntity living) {
            AttackEvent event = new AttackEvent(living);
            EventBus.INSTANCE.post(event);
            if (event.isCancelled()) {
                ci.cancel();
            }
        }
    }
}
