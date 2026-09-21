package kat.respect.b2.render.mobile;

import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL33.*;

public abstract class MobileInstancedShader extends MobileShader {

    private static final float GROW_FACTOR = 2f;

    protected final int stride;
    protected final int vbo;
    protected ByteBuffer buffer;
    protected int max;
    protected int count = 0;

    protected MobileInstancedShader(String fragResource, String vertResource, int bytes) {
        super(fragResource, vertResource);
        this.stride = bytes;
        int initialSize = Math.max(1 << 16, bytes * 256);
        this.max = initialSize / bytes;
        this.buffer = BufferUtils.createByteBuffer(initialSize);

        this.vbo = glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, initialSize, GL_DYNAMIC_DRAW);
    }

    public abstract void flush();

    @Override
    public void cleanup() {
        super.cleanup();
        if (vbo != 0) glDeleteBuffers(vbo);
        buffer.clear();
    }

    protected void checkFlush() {
        if (count >= max) grow();
    }

    private void grow() {
        int newMax = (int) (max * GROW_FACTOR);
        ByteBuffer newBuffer = BufferUtils.createByteBuffer(newMax * stride);

        buffer.flip();
        newBuffer.put(buffer);
        buffer = newBuffer;

        max = newMax;

        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, (long) newMax * stride, GL_DYNAMIC_DRAW);
    }

    protected int flushBuffer() {
        if (count == 0) {
            buffer.clear();
            return 0;
        }
        buffer.flip();
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        // Orphan the previous storage so the driver never has to stall waiting for the
        // draw that still references it.
        glBufferData(GL_ARRAY_BUFFER, (long) buffer.remaining(), GL_STREAM_DRAW);
        glBufferSubData(GL_ARRAY_BUFFER, 0, buffer);
        buffer.clear();
        int c = count;
        count = 0;
        return c;
    }
}
