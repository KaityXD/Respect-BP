package kat.respect.b2.render.echo;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;

public class EchoCrossTexture {

    public int glId = -1;

    public EchoCrossTexture() {}

    public EchoCrossTexture(int glId) {
        this.glId = glId;
    }

    public static EchoCrossTexture from(RenderTarget renderTarget) {
        EchoCrossTexture crossTexture = new EchoCrossTexture();
        if (renderTarget != null && renderTarget.getColorTexture() instanceof GlTexture glTexture) {
            crossTexture.glId = glTexture.glId();
        }
        return crossTexture;
    }

    public static EchoCrossTexture fromMainRenderTarget() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return new EchoCrossTexture();
        return from(mc.getMainRenderTarget());
    }
}
