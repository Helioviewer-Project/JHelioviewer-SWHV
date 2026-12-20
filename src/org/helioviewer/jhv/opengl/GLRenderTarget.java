package org.helioviewer.jhv.opengl;

// A color renderbuffer and optional scene depth owned by one framebuffer.
// All consumers read by blitting or readback. None sample the color as a texture.
final class GLRenderTarget {
    private static final int[] DEPTH_FORMATS = {GL.DEPTH_COMPONENT32F, GL.DEPTH_COMPONENT24, GL.DEPTH_COMPONENT16};

    final int width;
    final int height;
    final int framebuffer;
    private final int color;
    private final int depth;

    GLRenderTarget(int w, int h, int samples, boolean withDepth) {
        if (w < 1 || h < 1 || w > GL.maxRenderbufferSize || h > GL.maxRenderbufferSize)
            throw new IllegalArgumentException("Invalid render target " + w + "x" + h + " (limit " + GL.maxRenderbufferSize + ")");
        width = w;
        height = h;
        int previous = GL.glGetInteger(GL.FRAMEBUFFER_BINDING);
        framebuffer = GL.glGenFramebuffer();
        color = GL.glGenRenderbuffer();
        depth = withDepth ? GL.glGenRenderbuffer() : 0;
        try {
            bind();
            attach(color, GL.COLOR_ATTACHMENT0, GL.RGBA8, samples);
            int status = 0;
            if (withDepth) {
                for (int format : DEPTH_FORMATS) {
                    attach(depth, GL.DEPTH_ATTACHMENT, format, samples);
                    status = GL.glCheckFramebufferStatus(GL.FRAMEBUFFER);
                    if (status == GL.FRAMEBUFFER_COMPLETE)
                        break;
                    for (int i = 0; i < 8; i++) {
                        int err = GL.glGetError();
                        if (err == GL.NO_ERROR || err == GL.CONTEXT_LOST)
                            break;
                    }
                }
            } else {
                status = GL.glCheckFramebufferStatus(GL.FRAMEBUFFER);
            }
            if (status != GL.FRAMEBUFFER_COMPLETE)
                throw new GLException("Incomplete framebuffer " + w + "x" + h + ": 0x" + Integer.toHexString(status));
        } catch (RuntimeException | Error failure) {
            dispose();
            throw failure;
        } finally {
            GL.glBindRenderbuffer(GL.RENDERBUFFER, 0);
            GL.glBindFramebuffer(GL.FRAMEBUFFER, previous);
        }
    }

    private void attach(int id, int attachment, int format, int samples) {
        GL.glBindRenderbuffer(GL.RENDERBUFFER, id);
        if (samples > 0)
            GL.glRenderbufferStorageMultisample(GL.RENDERBUFFER, samples, format, width, height);
        else
            GL.glRenderbufferStorage(GL.RENDERBUFFER, format, width, height);
        GL.glFramebufferRenderbuffer(GL.FRAMEBUFFER, attachment, GL.RENDERBUFFER, id);
    }

    void bind() {
        GL.glBindFramebuffer(GL.FRAMEBUFFER, framebuffer);
    }

    // Leave the destination bound for subsequent composition. The caller controls scissoring.
    void blit(int destination, int x, int y, int w, int h) {
        GL.glBindFramebuffer(GL.READ_FRAMEBUFFER, framebuffer);
        GL.glBindFramebuffer(GL.DRAW_FRAMEBUFFER, destination);
        GL.glBlitFramebuffer(0, 0, width, height, x, y, x + w, y + h, GL.COLOR_BUFFER_BIT, GL.NEAREST);
        GL.glBindFramebuffer(GL.READ_FRAMEBUFFER, destination);
    }

    void dispose() {
        GL.glDeleteFramebuffer(framebuffer);
        GL.glDeleteRenderbuffer(color);
        if (depth != 0)
            GL.glDeleteRenderbuffer(depth);
    }
}
