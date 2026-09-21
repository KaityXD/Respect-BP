package kat.respect.b2.render.mobile;

import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL33.*;

public class MobileRoundedImage extends MobileShader {

    public MobileRoundedImage() {
        super("gl/2d/image/rounded_image.frag", "gl/2d/image/rounded_image.vert");
    }

    public void draw(Matrix4f model, int textureId, float x, float y, float w, float h, float radius, float alpha, float z) {
        if (textureId <= 0 || alpha <= 0.001f || program == -1) return;
        glUseProgram(program);
        MobileGLUniforms.uniformMatrix4f(program, "modelMat", model);
        MobileGLUniforms.uniform4f(program, "rect", x, y, w, h);
        MobileGLUniforms.uniform4f(program, "radius", radius, radius, radius, radius);
        MobileGLUniforms.uniform1f(program, "z", z);
        MobileGLUniforms.uniform1f(program, "uAlpha", alpha);
        MobileGLUniforms.uniformTexture(program, "Sampler0", textureId);
        glBindVertexArray(vao);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        glBindVertexArray(0);
        glUseProgram(0);
    }
}
