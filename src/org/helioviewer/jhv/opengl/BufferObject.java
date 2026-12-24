package org.helioviewer.jhv.opengl;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

import org.helioviewer.jhv.base.BufferUtils;

class BufferObject {

    private static ByteBuffer uploadBuffer;

    private final int target;
    private final int usage;

    private int bufferID;

    BufferObject(int _target, int _usage) {
        target = _target;
        bufferID = GL.glGenBuffer();
        usage = _usage;
    }

    void delete() {
        if (bufferID == -1)
            return;
        GL.glDeleteBuffer(bufferID);
        bufferID = -1;
    }

    void bind() {
        GL.glBindBuffer(target, bufferID);
    }

    void setBufferData(ByteBuffer buffer) {
        bind();
        GL.glBufferData(target, stage(buffer), usage);
    }

    void setBufferData(FloatBuffer buffer) {
        requireDirect(buffer);
        bind();
        GL.glBufferData(target, buffer, usage);
    }

    void setBufferData(IntBuffer buffer) {
        requireDirect(buffer);
        bind();
        GL.glBufferData(target, buffer, usage);
    }

    void setBufferData(ShortBuffer buffer) {
        requireDirect(buffer);
        bind();
        GL.glBufferData(target, buffer, usage);
    }

    private static void requireDirect(Buffer buffer) {
        if (!buffer.isDirect())
            throw new IllegalArgumentException("Buffer must be direct");
    }

    private static ByteBuffer stage(ByteBuffer buffer) {
        if (buffer.isDirect())
            return buffer;

        int size = buffer.remaining();
        if (uploadBuffer == null || uploadBuffer.capacity() < size)
            uploadBuffer = BufferUtils.newByteBuffer(size);
        return BufferUtils.putRemaining(uploadBuffer.clear(), buffer).flip();
    }

    static void releaseUploadBuffer() {
        uploadBuffer = null;
    }

    int getID() {
        return bufferID;
    }

}
