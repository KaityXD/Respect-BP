package kat.respect.b2.render.mobile;

import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL33.*;

public class MobileLiquidGlass extends MobileInstancedShader {

    private static final int STRIDE = 108;

    public MobileLiquidGlass() {
        super("gl/2d/glass/liquid_glass.frag", "gl/2d/glass/liquid_glass.vert", STRIDE);

        new MobileAttributeBuilder()
                .stride(STRIDE)
                .mat4Attrib(0)
                .floatAttrib(4, 64)
                .floatAttrib(4, 80)
                .intAttrib(1, 96)
                .floatAttrib(1, 100)
                .floatAttrib(1, 104);
    }

    public void add(Matrix4f model, float x, float y, float w, float h,
                    float r1, float r2, float r3, float r4,
                    int tint, float refractionStrength, float z) {
        checkFlush();
        int pos = buffer.position();
        model.get(pos, buffer);
        buffer.putFloat(pos + 64, x);
        buffer.putFloat(pos + 68, y);
        buffer.putFloat(pos + 72, w);
        buffer.putFloat(pos + 76, h);
        buffer.putFloat(pos + 80, r1);
        buffer.putFloat(pos + 84, r2);
        buffer.putFloat(pos + 88, r3);
        buffer.putFloat(pos + 92, r4);
        buffer.putInt(pos + 96, tint);
        buffer.putFloat(pos + 100, refractionStrength);
        buffer.putFloat(pos + 104, z);
        buffer.position(pos + STRIDE);
        count++;
    }

    public void flush(int blurTextureId) {
        if (count == 0) {
            buffer.clear();
            return;
        }
        if (blurTextureId <= 0) {
            count = 0;
            buffer.clear();
            MobileDraw2D.getInstance().requestBlur();
            return;
        }

        MobileDraw2D.getInstance().requestBlur();
        glUseProgram(program);
        MobileGLUniforms.uniformTexture(program, "blurTex", blurTextureId);
        glBindVertexArray(vao);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, flushBuffer());
        glBindVertexArray(0);
        glUseProgram(0);
    }

    @Override
    public void flush() {
        flush(0);
    }
}
