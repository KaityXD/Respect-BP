package kat.respect.b2.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import kat.respect.b2.bridge.NameTagsBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(EntityRenderer.class)
public class EntityRendererMixin {

    @Inject(
            method = "submitNameDisplay(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;I)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void respectB2$customNameTags(EntityRenderState state, PoseStack poseStack,
                                          SubmitNodeCollector collector, CameraRenderState camera,
                                          int offset, CallbackInfo ci) {
        NameTagsBridge.Hook hook = NameTagsBridge.get();
        if (hook == null || !hook.isEnabled()) return;
        if (!(state instanceof AvatarRenderState avatar)) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        Entity entity = mc.level.getEntity(avatar.id);
        if (!(entity instanceof Player player)) return;

        ci.cancel();

        boolean self = player == mc.player;
        if (!hook.shouldRender(player, self)) return;

        List<NameTagsBridge.Line> lines = hook.buildLines(player, state.nameTag, state.scoreText);
        if (lines == null || lines.isEmpty()) return;

        for (NameTagsBridge.Line line : lines) {
            if (line == null || line.text == null || line.text.getString().isEmpty()) continue;
            collector.submitNameTag(poseStack, state.nameTagAttachment, line.y, line.text,
                    !state.isDiscrete, state.lightCoords, state.distanceToCameraSq, camera);
        }
    }
}
