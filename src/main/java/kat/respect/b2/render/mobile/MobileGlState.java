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

    private static final int[] PIPELINE_UNITS = {0, 8, 9};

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

    private final int cullFaceMode;
    private final int frontFace;
    private final int stencilFunc;
    private final int stencilRef;
    private final int stencilValueMask;
    private final int stencilWriteMask;
    private final int stencilFail;
    private final int stencilPassDepthFail;
    private final int stencilPassDepthPass;
    private final boolean[] colorMask = new boolean[4];
    private final int[] scissorBox = new int[4];
    private final int unpackAlignment;
    private final int unpackRowLength;
    private final int unpackSkipPixels;
    private final int unpackSkipRows;
    private final int pixelUnpackBuffer;

    private final int ubo7;
    private final int[] viewport = new int[4];
    private final int framebuffer;
    private final int program;
    private final int vao;
    private final int arrayBuffer;
    private final int elementArrayBuffer;
    private final int uniformBuffer;
    private final int activeTexture;
    private final int[] trackedUnits;
    private final int[] boundTextures;
    private final int[] boundSamplers;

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

        cullFaceMode = glGetInteger(GL_CULL_FACE_MODE);
        frontFace = glGetInteger(GL_FRONT_FACE);
        stencilFunc = glGetInteger(GL_STENCIL_FUNC);
        stencilRef = glGetInteger(GL_STENCIL_REF);
        stencilValueMask = glGetInteger(GL_STENCIL_VALUE_MASK);
        stencilWriteMask = glGetInteger(GL_STENCIL_WRITEMASK);
        stencilFail = glGetInteger(GL_STENCIL_FAIL);
        stencilPassDepthFail = glGetInteger(GL_STENCIL_PASS_DEPTH_FAIL);
        stencilPassDepthPass = glGetInteger(GL_STENCIL_PASS_DEPTH_PASS);

        int[] mask = new int[4];
        glGetIntegerv(GL_COLOR_WRITEMASK, mask);
        for (int i = 0; i < 4; i++) {
            colorMask[i] = mask[i] != 0;
        }
        glGetIntegerv(GL_SCISSOR_BOX, scissorBox);

        unpackAlignment = glGetInteger(GL_UNPACK_ALIGNMENT);
        unpackRowLength = glGetInteger(GL_UNPACK_ROW_LENGTH);
        unpackSkipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        unpackSkipRows = glGetInteger(GL_UNPACK_SKIP_ROWS);
        pixelUnpackBuffer = glGetInteger(org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);

        glGetIntegerv(GL_VIEWPORT, viewport);
        framebuffer = glGetInteger(GL_FRAMEBUFFER_BINDING);
        program = glGetInteger(GL_CURRENT_PROGRAM);
        vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        arrayBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        elementArrayBuffer = glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING);
        uniformBuffer = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);

        int activeUnit = activeTexture - GL_TEXTURE0;
        int[] units = new int[1 + PIPELINE_UNITS.length];
        units[0] = activeUnit;
        int n = 1;
        for (int unit : PIPELINE_UNITS) {
            if (unit != activeUnit) units[n++] = unit;
        }
        trackedUnits = java.util.Arrays.copyOf(units, n);
        boundTextures = new int[n];
        boundSamplers = new int[n];

        ubo7 = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 7);

        for (int i = 0; i < n; i++) {
            glActiveTexture(GL_TEXTURE0 + trackedUnits[i]);
            boundTextures[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
            boundSamplers[i] = glGetIntegeri(GL_SAMPLER_BINDING, trackedUnits[i]);
        }
        glActiveTexture(activeTexture);
    }

    public void restore() {
        setEnabled(GL_BLEND, blend);
        setEnabled(GL_DEPTH_TEST, depthTest);
        setEnabled(GL_CULL_FACE, cullFace);
        setEnabled(GL_STENCIL_TEST, stencilTest);

        glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
        setEnabled(GL_SCISSOR_TEST, scissorTest);

        glBlendFuncSeparate(blendSrcRGB, blendDstRGB, blendSrcAlpha, blendDstAlpha);
        glBlendEquationSeparate(blendEquationRGB, blendEquationAlpha);

        glDepthFunc(depthFunc);
        glDepthMask(depthMask);

        glCullFace(cullFaceMode);
        glFrontFace(frontFace);
        glStencilFunc(stencilFunc, stencilRef, stencilValueMask);
        glStencilMask(stencilWriteMask);
        glStencilOp(stencilFail, stencilPassDepthFail, stencilPassDepthPass);

        glColorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);

        glPixelStorei(GL_UNPACK_ALIGNMENT, unpackAlignment);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, unpackRowLength);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, unpackSkipPixels);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, unpackSkipRows);
        glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER, pixelUnpackBuffer);

        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glUseProgram(program);

        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, elementArrayBuffer);
        glBindBuffer(GL_UNIFORM_BUFFER, uniformBuffer);
        glBindBufferBase(GL_UNIFORM_BUFFER, 7, ubo7);
        glBindVertexArray(vao);

        for (int i = 0; i < trackedUnits.length; i++) {
            glActiveTexture(GL_TEXTURE0 + trackedUnits[i]);
            glBindTexture(GL_TEXTURE_2D, boundTextures[i]);
            glBindSampler(trackedUnits[i], boundSamplers[i]);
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
