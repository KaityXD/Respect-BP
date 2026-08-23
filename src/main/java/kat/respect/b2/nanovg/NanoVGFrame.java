package kat.respect.b2.nanovg;

import com.mojang.blaze3d.platform.Window;
import kat.respect.b2.util.VulkanUtil;
import net.minecraft.client.Minecraft;
import org.lwjgl.nanovg.NanoVG;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/**
 * Renders NanoVG content in user units matching Minecraft's GUI scaled
 * coordinates (so screen mouse coords map 1:1), saving/restoring GL state.
 */
public final class NanoVGFrame {

    @FunctionalInterface
    public interface FrameContent {
        void render(long vg, float screenW, float screenH);
    }

    private NanoVGFrame() {}

    public static boolean render(FrameContent content) {
        if (VulkanUtil.isVulkan() || !NanoVGService.isAvailable()) {
            return false;
        }

        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        if (window == null) return false;

        int fbW = window.getWidth();
        int fbH = window.getHeight();
        if (fbW <= 0 || fbH <= 0) return false;

        long vg = NanoVGService.get();
        if (vg == -1L) return false;

        try {

        // --- Save GL state --------------------------------------------------
        int[] prevProgram = new int[1];
        GL11.glGetIntegerv(GL20.GL_CURRENT_PROGRAM, prevProgram);
        int[] prevVao = new int[1];
        GL30.glGetIntegerv(GL30.GL_VERTEX_ARRAY_BINDING, prevVao);
        int[] prevTex = new int[1];
        GL11.glGetIntegerv(GL11.GL_TEXTURE_BINDING_2D, prevTex);
        int[] prevArrayBuf = new int[1];
        GL15.glGetIntegerv(GL15.GL_ARRAY_BUFFER_BINDING, prevArrayBuf);
        int[] prevElemBuf = new int[1];
        GL15.glGetIntegerv(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING, prevElemBuf);

        boolean depthWas = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blendWas = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean cullWas = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean stencilWas = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        boolean scissorWas = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] prevScissor = new int[4];
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, prevScissor);

        int[] prevBlendSrcRGB = new int[1], prevBlendDstRGB = new int[1];
        int[] prevBlendSrcAlpha = new int[1], prevBlendDstAlpha = new int[1];
        int[] prevBlendEqRGB = new int[1], prevBlendEqAlpha = new int[1];
        GL11.glGetIntegerv(GL14.GL_BLEND_SRC_RGB, prevBlendSrcRGB);
        GL11.glGetIntegerv(GL14.GL_BLEND_DST_RGB, prevBlendDstRGB);
        GL11.glGetIntegerv(GL14.GL_BLEND_SRC_ALPHA, prevBlendSrcAlpha);
        GL11.glGetIntegerv(GL14.GL_BLEND_DST_ALPHA, prevBlendDstAlpha);
        GL11.glGetIntegerv(GL20.GL_BLEND_EQUATION_RGB, prevBlendEqRGB);
        GL11.glGetIntegerv(GL20.GL_BLEND_EQUATION_ALPHA, prevBlendEqAlpha);

        int[] prevActiveTex = new int[1];
        GL13.glGetIntegerv(GL13.GL_ACTIVE_TEXTURE, prevActiveTex);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int[] prevTex0 = new int[1];
        GL11.glGetIntegerv(GL11.GL_TEXTURE_BINDING_2D, prevTex0);

        // --- Prepare NanoVG GL state ---------------------------------------
        GL20.glUseProgram(0);
        GL30.glBindVertexArray(0);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
        GL33.glBindSampler(0, 0);

        // --- Frame -----------------------------------------------------------
        float guiScale = window.getGuiScale();
        float guiW = fbW / guiScale;
        float guiH = fbH / guiScale;

        NanoVG.nvgBeginFrame(vg, guiW, guiH, guiScale);
        try {
            content.render(vg, guiW, guiH);
        } finally {
            NanoVG.nvgEndFrame(vg);
        }

        // --- Cleanup + restore GL state --------------------------------------
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        GL33.glBindSampler(0, 0);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
        GL30.glBindVertexArray(0);
        GL20.glUseProgram(0);

        GL13.glActiveTexture(prevActiveTex[0]);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0[0]);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArrayBuf[0]);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, prevElemBuf[0]);
        GL20.glUseProgram(prevProgram[0]);
        GL30.glBindVertexArray(prevVao[0]);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex[0]);
        GL14.glBlendFuncSeparate(prevBlendSrcRGB[0], prevBlendDstRGB[0], prevBlendSrcAlpha[0], prevBlendDstAlpha[0]);
        GL20.glBlendEquationSeparate(prevBlendEqRGB[0], prevBlendEqAlpha[0]);
        if (depthWas) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
        if (blendWas) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
        if (cullWas) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
        if (stencilWas) GL11.glEnable(GL11.GL_STENCIL_TEST); else GL11.glDisable(GL11.GL_STENCIL_TEST);
        if (scissorWas) {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(prevScissor[0], prevScissor[1], prevScissor[2], prevScissor[3]);
        } else {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        }

        return true;
    } catch (Throwable t) {
        return false;
    }
    }
}
