package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

class VertexArrayObject {

    private final VertexAttribute[] attributes;
    private final int usage;

    private BufferObject vertexBuffer;
    private int vaoID = -1;
    private long boundOffset;

    VertexArrayObject(boolean dynamic, VertexAttribute... _attributes) {
        attributes = _attributes;
        usage = dynamic ? GL.DYNAMIC_DRAW : GL.STATIC_DRAW;
    }

    public void init() {
        if (vertexBuffer != null)
            return;

        BufferObject newVertexBuffer = new BufferObject(GL.ARRAY_BUFFER, usage);
        int newVaoID = -1;
        try {
            newVaoID = GL.glGenVertexArray();
            GL.glBindVertexArray(newVaoID);
            newVertexBuffer.bind();
            for (VertexAttribute attribute : attributes)
                attribute.enable();
        } catch (RuntimeException | Error e) {
            if (newVaoID != -1)
                GL.glDeleteVertexArray(newVaoID);
            newVertexBuffer.delete();
            throw e;
        }

        vertexBuffer = newVertexBuffer;
        vaoID = newVaoID;
        boundOffset = 0;
    }

    public void dispose() {
        if (vertexBuffer == null)
            return;

        GL.glDeleteVertexArray(vaoID);
        vaoID = -1;
        vertexBuffer.delete();
        vertexBuffer = null;
    }

    protected void uploadVertexBuffer(ByteBuffer buffer) {
        vertexBuffer.setBufferData(buffer);
    }

    protected void uploadVertexBuffer(FloatBuffer buffer) {
        vertexBuffer.setBufferData(buffer);
    }

    protected void bind() {
        bind(0);
    }

    protected void bind(long byteOffset) {
        GL.glBindVertexArray(vaoID);
        if (byteOffset != boundOffset) {
            vertexBuffer.bind();
            for (VertexAttribute attribute : attributes)
                attribute.bindOffset(byteOffset);
            boundOffset = byteOffset;
        }
    }

}
