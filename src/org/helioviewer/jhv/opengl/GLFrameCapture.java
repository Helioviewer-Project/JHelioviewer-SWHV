package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;

import org.helioviewer.jhv.app.Log;

final class GLFrameCapture {
    private static final int[] DEPTH_FORMATS = {GL.DEPTH_COMPONENT32F, GL.DEPTH_COMPONENT24, GL.DEPTH_COMPONENT16};
    static final int EXPORT_SAMPLES = 4;

    private final int width;
    private final int height;
    private final int samples;
    private final int sceneHeight;

    private final int resolveFramebuffer;
    private final int resolveColorRenderbuffer;
    private final int drawFramebuffer;
    private final int drawColorRenderbuffer;
    private final int drawDepthRenderbuffer;
    private final int packBuffer;
    private final byte[] rgbaRow;
    private final byte[] rgbRow;

    GLFrameCapture(int frameWidth, int frameHeight, int sceneH, int requestedSamples) {
        int limit = GL.glGetInteger(GL.MAX_RENDERBUFFER_SIZE);
        if (frameWidth <= 0 || frameHeight <= 0 || frameWidth > limit || frameHeight > limit
                || sceneH < 0 || sceneH > frameHeight || 4L * frameWidth * frameHeight > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Invalid capture size " + frameWidth + "x" + frameHeight + " (limit " + limit + ")");
        int previous = GL.glGetInteger(GL.FRAMEBUFFER_BINDING);
        sceneHeight = sceneH;
        int frameSamples = sceneH == 0 ? 0 : Math.clamp(requestedSamples, 0, GL.glGetInteger(GL.MAX_SAMPLES));
        int colorInternalFormat = GL.RGBA8;
        int resolveFbo = 0;
        int resolveColorRbo = 0;
        int drawFbo = 0;
        int drawColorRbo = 0;
        int drawDepthRbo = 0;
        int chosenDepthFormat;
        int pack = 0;
        byte[] readbackRow = new byte[frameWidth * 4];
        byte[] outputRow = new byte[frameWidth * 3];

        try {
            resolveFbo = GL.glGenFramebuffer();
            GL.glBindFramebuffer(GL.FRAMEBUFFER, resolveFbo);

            resolveColorRbo = GL.glGenRenderbuffer();
            GL.glBindRenderbuffer(GL.RENDERBUFFER, resolveColorRbo);
            GL.glRenderbufferStorage(GL.RENDERBUFFER, colorInternalFormat, frameWidth, frameHeight);
            GL.glFramebufferRenderbuffer(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.RENDERBUFFER, resolveColorRbo);

            if (frameSamples > 0) {
                drawFbo = GL.glGenFramebuffer();
                GL.glBindFramebuffer(GL.FRAMEBUFFER, drawFbo);

                drawColorRbo = GL.glGenRenderbuffer();
                GL.glBindRenderbuffer(GL.RENDERBUFFER, drawColorRbo);
                GL.glRenderbufferStorageMultisample(GL.RENDERBUFFER, frameSamples, colorInternalFormat, frameWidth, sceneH);
                GL.glFramebufferRenderbuffer(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.RENDERBUFFER, drawColorRbo);

                drawDepthRbo = GL.glGenRenderbuffer();
                chosenDepthFormat = attachDepthRenderbuffer(frameWidth, sceneH, frameSamples, drawDepthRbo);

                GL.glBindFramebuffer(GL.FRAMEBUFFER, resolveFbo);
                checkFramebufferComplete("resolve");
            } else if (sceneH > 0) {
                drawFbo = resolveFbo;

                drawDepthRbo = GL.glGenRenderbuffer();
                chosenDepthFormat = attachDepthRenderbuffer(frameWidth, frameHeight, 0, drawDepthRbo);
            } else {
                checkFramebufferComplete("timeline");
                chosenDepthFormat = 0;
            }

            pack = GL.glGenBuffer();
            GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, pack);
            GL.glBufferData(GL.PIXEL_PACK_BUFFER, frameWidth * frameHeight * 4, GL.STREAM_READ);
        } catch (RuntimeException | Error e) {
            if (drawDepthRbo != 0)
                GL.glDeleteRenderbuffer(drawDepthRbo);
            if (drawColorRbo != 0)
                GL.glDeleteRenderbuffer(drawColorRbo);
            if (drawFbo != resolveFbo)
                GL.glDeleteFramebuffer(drawFbo);
            if (resolveColorRbo != 0)
                GL.glDeleteRenderbuffer(resolveColorRbo);
            if (resolveFbo != 0)
                GL.glDeleteFramebuffer(resolveFbo);
            if (pack != 0)
                GL.glDeleteBuffer(pack);
            throw e;
        } finally {
            GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, 0);
            GL.glBindRenderbuffer(GL.RENDERBUFFER, 0);
            GL.glBindFramebuffer(GL.FRAMEBUFFER, previous);
        }

        resolveFramebuffer = resolveFbo;
        resolveColorRenderbuffer = resolveColorRbo;
        drawFramebuffer = drawFbo;
        drawColorRenderbuffer = drawColorRbo;
        drawDepthRenderbuffer = drawDepthRbo;
        width = frameWidth;
        height = frameHeight;
        samples = frameSamples;
        packBuffer = pack;
        rgbaRow = readbackRow;
        rgbRow = outputRow;
        int depthFormat = chosenDepthFormat;
        Log.info("GLFrameCapture config: size=" + width + "x" + height
                + " samples=" + samples
                + " depth=" + depthFormatName(depthFormat));
    }

    void bindForRender() {
        GL.glBindFramebuffer(GL.FRAMEBUFFER, drawFramebuffer);
        if (samples == 0 && sceneHeight < height) {
            GL.glEnable(GL.SCISSOR_TEST);
            GL.glScissor(0, 0, width, sceneHeight);
        }
    }

    void resolveScene() {
        GL.glDisable(GL.SCISSOR_TEST);
        if (samples > 0) {
            GL.glBindFramebuffer(GL.READ_FRAMEBUFFER, drawFramebuffer);
            GL.glBindFramebuffer(GL.DRAW_FRAMEBUFFER, resolveFramebuffer);
            GL.glBlitFramebuffer(0, 0, width, sceneHeight, 0, 0, width, sceneHeight, GL.COLOR_BUFFER_BIT, GL.NEAREST);
        }
        GL.glBindFramebuffer(GL.FRAMEBUFFER, resolveFramebuffer);
    }

    void readPixels(ByteBuffer buffer, int line, int lineWidth, int rgb) {
        int outputSize = width * height * 3;
        if (buffer.capacity() < outputSize)
            throw new IllegalArgumentException("Buffer capacity " + buffer.capacity() + " is less than " + outputSize);

        GL.glBindFramebuffer(GL.READ_FRAMEBUFFER, resolveFramebuffer);
        GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, packBuffer);
        try {
            GL.glReadPixels(0, 0, width, height, GL.RGBA, GL.UNSIGNED_BYTE, 0L);
            ByteBuffer rgba = GL.glMapBufferRange(GL.PIXEL_PACK_BUFFER, 0, width * height * 4, GL.MAP_READ_BIT);
            if (rgba == null)
                throw new GLException("Cannot map captured pixels");
            boolean intact;
            try {
                convertRows(rgba, buffer, line, lineWidth, rgb);
            } finally {
                intact = GL.glUnmapBuffer(GL.PIXEL_PACK_BUFFER);
            }
            if (!intact)
                throw new GLException("Corrupted capture buffer");
        } finally {
            GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, 0);
        }
        buffer.limit(outputSize);
    }

    private void convertRows(ByteBuffer rgba, ByteBuffer buffer, int line, int lineWidth, int rgb) {
        buffer.clear();
        for (int y = 0; y < height; y++) {
            rgba.get(rgbaRow);

            int src = 0;
            int dst = 0;
            for (int x = 0; x < width; x++) {
                rgbRow[dst++] = rgbaRow[src++];
                rgbRow[dst++] = rgbaRow[src++];
                rgbRow[dst++] = rgbaRow[src++];
                src++;
            }

            if (y >= sceneHeight && line >= 0) {
                int left = line - lineWidth / 2;
                for (int x = Math.max(0, left); x < Math.min(width, left + lineWidth); x++) {
                    rgbRow[3 * x] = (byte) (rgb >> 16);
                    rgbRow[3 * x + 1] = (byte) (rgb >> 8);
                    rgbRow[3 * x + 2] = (byte) rgb;
                }
            }
            // Write each region upright in encoder order during the RGB conversion.
            int row = y < sceneHeight ? sceneHeight - 1 - y : sceneHeight + height - 1 - y;
            buffer.put(row * width * 3, rgbRow);
        }
    }

    void dispose() {
        if (drawDepthRenderbuffer != 0)
            GL.glDeleteRenderbuffer(drawDepthRenderbuffer);
        if (drawColorRenderbuffer != 0)
            GL.glDeleteRenderbuffer(drawColorRenderbuffer);
        if (drawFramebuffer != resolveFramebuffer)
            GL.glDeleteFramebuffer(drawFramebuffer);
        if (resolveColorRenderbuffer != 0)
            GL.glDeleteRenderbuffer(resolveColorRenderbuffer);
        if (resolveFramebuffer != 0)
            GL.glDeleteFramebuffer(resolveFramebuffer);
        GL.glDeleteBuffer(packBuffer);
    }

    private static void checkFramebufferComplete(String label) {
        int status = GL.glCheckFramebufferStatus(GL.FRAMEBUFFER);
        if (status != GL.FRAMEBUFFER_COMPLETE)
            throw new GLException("GLFrameCapture " + label + " framebuffer incomplete: 0x" + Integer.toHexString(status));
    }

    static int attachDepthRenderbuffer(int width, int height, int samples, int renderbuffer) {
        GL.glBindRenderbuffer(GL.RENDERBUFFER, renderbuffer);
        for (int depthFormat : DEPTH_FORMATS) {
            if (samples > 0)
                GL.glRenderbufferStorageMultisample(GL.RENDERBUFFER, samples, depthFormat, width, height);
            else
                GL.glRenderbufferStorage(GL.RENDERBUFFER, depthFormat, width, height);
            GL.glFramebufferRenderbuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.RENDERBUFFER, renderbuffer);
            if (GL.glCheckFramebufferStatus(GL.FRAMEBUFFER) == GL.FRAMEBUFFER_COMPLETE)
                return depthFormat;
        }

        checkFramebufferComplete("draw");
        return 0;
    }

    private static String depthFormatName(int depthFormat) {
        return switch (depthFormat) {
            case 0 -> "none";
            case GL.DEPTH_COMPONENT32F -> "32F";
            case GL.DEPTH_COMPONENT24 -> "24";
            default -> "16";
        };
    }

}
