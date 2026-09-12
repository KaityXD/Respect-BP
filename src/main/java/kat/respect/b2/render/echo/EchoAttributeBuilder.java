package kat.respect.b2.render.echo;

import static org.lwjgl.opengl.GL33.*;

public class EchoAttributeBuilder {
    private int stride;
    private int index = 0;

    public EchoAttributeBuilder stride(int stride) {
        this.stride = stride;
        return this;
    }

    public EchoAttributeBuilder floatAttrib(int size, long pointer) {
        glEnableVertexAttribArray(index);
        glVertexAttribPointer(index, size, GL_FLOAT, false, stride, pointer);
        glVertexAttribDivisor(index, 1);
        index++;
        return this;
    }

    public EchoAttributeBuilder intAttrib(int size, long pointer) {
        glEnableVertexAttribArray(index);
        glVertexAttribIPointer(index, size, GL_INT, stride, pointer);
        glVertexAttribDivisor(index, 1);
        index++;
        return this;
    }

    public EchoAttributeBuilder mat4Attrib(long offset) {
        for (int i = 0; i < 4; i++) {
            glEnableVertexAttribArray(index);
            glVertexAttribPointer(index, 4, GL_FLOAT, false, stride, offset + i * 16L);
            glVertexAttribDivisor(index, 1);
            index++;
        }
        return this;
    }
}
