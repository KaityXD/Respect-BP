package kat.respect.b2.render.mobile;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL14.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;
import static org.lwjgl.opengl.GL31.*;
import static org.lwjgl.opengl.GL33.*;

public class MobileGlState implements AutoCloseable {

    private final boolean blend;
    private final boolean depthTest;
    private final boolean cullFace;
    private final boolean scissorTest;
    private final boolean stencilTest;

    private final int blendSrcRGB;
    private final int blendDstRGB;
    private final int blendSrcAlpha;
    private final int blendDstAlpha;
    private final int blendEquationRGB;
    private final int blendEquationAlpha;

    private final int depthFunc;
    private final boolean depthMask;

    private final int ubo7;
    private final int[] viewport = new int[4];
    private final int framebuffer;
    private final int program;
    private final int vao;
    private final int arrayBuffer;
    private final int elementArrayBuffer;
    private final int uniformBuffer;
    private final int activeTexture;
    private final int[] boundTextures = new int[16];
    private final int[] boundSamplers = new int[16];

    public MobileGlState() {
        blend = glIsEnabled(GL_BLEND);
        depthTest = glIsEnabled(GL_DEPTH_TEST);
        cullFace = glIsEnabled(GL_CULL_FACE);
        scissorTest = glIsEnabled(GL_SCISSOR_TEST);
        stencilTest = glIsEnabled(GL_STENCIL_TEST);

        blendSrcRGB = glGetInteger(GL_BLEND_SRC_RGB);
        blendDstRGB = glGetInteger(GL_BLEND_DST_RGB);
        blendSrcAlpha = glGetInteger(GL_BLEND_SRC_ALPHA);
        blendDstAlpha = glGetInteger(GL_BLEND_DST_ALPHA);
        blendEquationRGB = glGetInteger(GL_BLEND_EQUATION_RGB);
        blendEquationAlpha = glGetInteger(GL_BLEND_EQUATION_ALPHA);

        depthFunc = glGetInteger(GL_DEPTH_FUNC);
        depthMask = glGetBoolean(GL_DEPTH_WRITEMASK);

        glGetIntegerv(GL_VIEWPORT, viewport);
        framebuffer = glGetInteger(GL_FRAMEBUFFER_BINDING);
        program = glGetInteger(GL_CURRENT_PROGRAM);
        vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        arrayBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        elementArrayBuffer = glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING);
        uniformBuffer = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
        ubo7 = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 7);

        for (int i = 0; i < 16; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            boundTextures[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
            boundSamplers[i] = glGetIntegeri(GL_SAMPLER_BINDING, i);
        }
        glActiveTexture(activeTexture);
    }

    public void restore() {
        setEnabled(GL_BLEND, blend);
        setEnabled(GL_DEPTH_TEST, depthTest);
        setEnabled(GL_CULL_FACE, cullFace);
        setEnabled(GL_SCISSOR_TEST, scissorTest);
        setEnabled(GL_STENCIL_TEST, stencilTest);

        glBlendFuncSeparate(blendSrcRGB, blendDstRGB, blendSrcAlpha, blendDstAlpha);
        glBlendEquationSeparate(blendEquationRGB, blendEquationAlpha);

        glDepthFunc(depthFunc);
        glDepthMask(depthMask);

        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glUseProgram(program);

        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, elementArrayBuffer);
        glBindBuffer(GL_UNIFORM_BUFFER, uniformBuffer);
        glBindBufferBase(GL_UNIFORM_BUFFER, 7, ubo7);
        glBindVertexArray(vao);

        for (int i = 0; i < 16; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, boundTextures[i]);
            glBindSampler(i, boundSamplers[i]);
        }
        glActiveTexture(activeTexture);
    }

    private static void setEnabled(int cap, boolean enabled) {
        if (enabled) {
            glEnable(cap);
        } else {
            glDisable(cap);
        }
    }

    @Override
    public void close() {
        restore();
    }
}
