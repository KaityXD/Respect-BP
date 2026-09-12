package kat.respect.b2.render.mobile;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL30.*;
import static org.lwjgl.opengl.GL33.*;

/**
 * Implementation of Dual Kawase blur from Mobile client.
 */
public class MobileBlur {

    private final int max = 8;
    private final int down;
    private final int up;
    private final int vao;
    private final int sampler;
    private final int[] fbo = new int[max];
    private final int[] texture = new int[max];
    private final int[] width = new int[max];
    private final int[] height = new int[max];
    private int lwidth = -1;
    private int lheight = -1;

    public MobileBlur() {
        vao = glGenVertexArrays();
        down = MobileShaderUtil.createShader("gl/post/kawase_down.frag", "gl/post/post.vert");
        up = MobileShaderUtil.createShader("gl/post/kawase_up.frag", "gl/post/post.vert");

        sampler = glGenSamplers();
        glSamplerParameteri(sampler, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glSamplerParameteri(sampler, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glSamplerParameteri(sampler, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glSamplerParameteri(sampler, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

        for (int i = 0; i < max; i++) {
            fbo[i] = glGenFramebuffers();
            texture[i] = glGenTextures();
        }
    }

    public void cleanup() {
        glDeleteVertexArrays(vao);
        if (down != -1) glDeleteProgram(down);
        if (up != -1) glDeleteProgram(up);
        glDeleteSamplers(sampler);
        for (int i = 0; i < max; i++) {
            glDeleteFramebuffers(fbo[i]);
            glDeleteTextures(texture[i]);
        }
    }

    private void resize(int screenWidth, int screenHeight) {
        if (lwidth != screenWidth || lheight != screenHeight) {
            lwidth = screenWidth;
            lheight = screenHeight;

            for (int i = 0; i < max; i++) {
                int w = Math.max(1, screenWidth >> (i + 1));
                int h = Math.max(1, screenHeight >> (i + 1));

                width[i] = w;
                height[i] = h;

                resizeFbo(fbo[i], texture[i], w, h);
            }
        }
    }

    private void resizeFbo(int fbo, int tex, int w, int h) {
        MobileGlState state = new MobileGlState();
        glBindTexture(GL_TEXTURE_2D, tex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);

        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glBindTexture(GL_TEXTURE_2D, 0);
        state.restore();
    }

    public int blur(MobileCrossTexture sourceTexture, int sourceWidth, int sourceHeight, int levels, float offsetMul) {
        if (sourceTexture == null || sourceTexture.glId <= 0 || down == -1 || up == -1) {
            return -1;
        }

        MobileGlState state = new MobileGlState();
        resize(sourceWidth, sourceHeight);
        levels = Math.min(levels, max);

        glDisable(GL_DEPTH_TEST);
        glDisable(GL_BLEND);
        glBindVertexArray(vao);

        glBindSampler(8, sampler);
        glBindSampler(9, sampler);

        glUseProgram(down);
        MobileGLUniforms.uniform1i(down, "tex", 8);
        for (int i = 0; i < levels; i++) {
            glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]);
            glViewport(0, 0, width[i], height[i]);

            int tex = (i == 0) ? sourceTexture.glId : texture[i - 1];
            glActiveTexture(GL_TEXTURE8);
            glBindTexture(GL_TEXTURE_2D, tex);

            MobileGLUniforms.uniform1f(down, "offset", (i + 0.5f) * offsetMul);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        }

        glUseProgram(up);
        MobileGLUniforms.uniform1i(up, "tex", 9);
        for (int i = levels - 2; i >= 0; i--) {
            glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]);
            glViewport(0, 0, width[i], height[i]);

            glActiveTexture(GL_TEXTURE9);
            glBindTexture(GL_TEXTURE_2D, texture[i + 1]);

            MobileGLUniforms.uniform1f(up, "offset", (i + 0.5f) * offsetMul);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        }

        glBindSampler(8, 0);
        glBindSampler(9, 0);

        state.restore();
        return texture[0];
    }
}
