package kat.respect.b2.render.mobile;

import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL33.*;

public class MobileHueSlider extends MobileInstancedShader {

    public MobileHueSlider() {
        super("gl/2d/color/hue_slider.frag", "gl/2d/color/hue_slider.vert", 84);
        new MobileAttributeBuilder()
                .stride(84)
                .mat4Attrib(0)
                .floatAttrib(4, 64)
                .floatAttrib(1, 80);
    }

    public void slider(Matrix4f model, float x, float y, float w, float h, float z) {
        checkFlush();
        int pos = buffer.position();
        model.get(pos, buffer);
        buffer.putFloat(pos + 64, x);
        buffer.putFloat(pos + 68, y);
        buffer.putFloat(pos + 72, w);
        buffer.putFloat(pos + 76, h);
        buffer.putFloat(pos + 80, z);
        buffer.position(pos + 84);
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
