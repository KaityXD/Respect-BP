package kat.respect.b2.render.mobile;

import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL33.*;

public class MobileRoundedOutline extends MobileInstancedShader {

    public MobileRoundedOutline() {
        super("gl/2d/shapes/rounded_outline.frag", "gl/2d/shapes/rounded_outline.vert", 120);

        new MobileAttributeBuilder()
                .stride(120)
                .mat4Attrib(0)
                .floatAttrib(4, 64)
                .floatAttrib(4, 80)
                .intAttrib(4, 96)
                .floatAttrib(1, 112)
                .floatAttrib(1, 116);
    }

    public void addOutline(Matrix4f model, float x, float y, float w, float h, float radius, float thickness, int color, float z) {
        checkFlush();
        int pos = buffer.position();
        model.get(pos, buffer);
        buffer.putFloat(pos + 64, x);
        buffer.putFloat(pos + 68, y);
        buffer.putFloat(pos + 72, w);
        buffer.putFloat(pos + 76, h);
        buffer.putFloat(pos + 80, radius);
        buffer.putFloat(pos + 84, radius);
        buffer.putFloat(pos + 88, radius);
        buffer.putFloat(pos + 92, radius);
        buffer.putInt(pos + 96, color);
        buffer.putInt(pos + 100, color);
        buffer.putInt(pos + 104, color);
        buffer.putInt(pos + 108, color);
        buffer.putFloat(pos + 112, z);
        buffer.putFloat(pos + 116, thickness);
        buffer.position(pos + 120);
        count++;
    }

    @Override
    public void flush() {
        if (count == 0) return;
        glUseProgram(program);
        glBindVertexArray(vao);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, flushBuffer());
        glBindVertexArray(0);
        glUseProgram(0);
    }
}
