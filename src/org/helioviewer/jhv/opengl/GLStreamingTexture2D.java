package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;

import org.helioviewer.jhv.image.ImageBuffer;

final class GLStreamingTexture2D {

    private final GLTexture texture;
    private final int filter;
    private final BufferObject pbo;

    private ImageBuffer uploaded;

    GLStreamingTexture2D(int _filter) {
        texture = new GLTexture(GL.TEXTURE_2D);
        filter = _filter;
        pbo = new BufferObject(GL.PIXEL_UNPACK_BUFFER, GL.STREAM_DRAW);
    }

    void bind(GLTexture.Unit unit) {
        texture.bind(unit);
    }

    void delete() {
        uploaded = null;
        texture.delete();
        pbo.delete();
    }

    boolean contains(ImageBuffer image) {
        return uploaded == image;
    }

    boolean upload(ImageBuffer image) {
        if (uploaded == image)
            return true;

        int width = image.width;
        int height = image.height;
        GLTexture.Format format = textureFormat(image.format);
        // A failed transfer can leave the texture with neither the old nor the requested pixels.
        ImageBuffer previous = uploaded;
        uploaded = null;
        if (previous == null || width != previous.width || height != previous.height || image.format != previous.format) {
            if (!texture.upload2D(format, width, height, filter, null))
                return false;
        } else {
            GLException.checkErrors("before texture update");
            texture.bind(GLTexture.Unit.ZERO);
            GL.glPixelStorei(GL.UNPACK_ALIGNMENT, format.alignment);
            GL.glPixelStorei(GL.UNPACK_ROW_LENGTH, width);
        }

        try {
            switch (image.format) {
                case Gray8, RGBA32 -> pbo.setBufferData((ByteBuffer) image.buffer);
                case Gray16F -> pbo.setBufferData((ShortBuffer) image.buffer);
            }
            GL.glTexSubImage2D(GL.TEXTURE_2D, 0, 0, 0, width, height, format.inputFormat, format.inputType, 0L);
        } finally {
            GL.glBindBuffer(GL.PIXEL_UNPACK_BUFFER, 0);
        }
        if (GLException.checkErrors("texture update"))
            return false;
        uploaded = image;
        return true;
    }

    private static GLTexture.Format textureFormat(ImageBuffer.Format format) {
        return switch (format) {
            case Gray8 -> GLTexture.Format.R8;
            case Gray16F -> GLTexture.Format.R16F;
            case RGBA32 -> GLTexture.Format.RGBA8;
        };
    }
}
