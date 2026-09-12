package kat.respect.b2.render.mobile;

import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL33.*;

public class MobileShader {

    public static final int CAMERA_UBO_BINDING = 7;

    protected final int vao;
    protected final int program;

    public MobileShader(String fragSource, String vertSource) {
        this.program = MobileShaderUtil.createShader(fragSource, vertSource);
        if (this.program != -1) {
            int index = glGetUniformBlockIndex(this.program, "Camera");
            if (index != GL_INVALID_INDEX) {
                glUniformBlockBinding(this.program, index, CAMERA_UBO_BINDING);
            }
        }
        this.vao = glGenVertexArrays();
    }

    public int getProgram() {
        return program;
    }

    public int getVao() {
        return vao;
    }

    public void cleanup() {
        if (vao != 0) glDeleteVertexArrays(vao);
        if (program != -1 && program != 0) glDeleteProgram(program);
    }
}
