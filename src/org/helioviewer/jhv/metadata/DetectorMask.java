package org.helioviewer.jhv.metadata;

import java.io.InputStream;
import java.nio.ByteBuffer;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.io.FileUtils;

import nom.tam.fits.Header;
import nom.tam.util.FitsInputStream;

public final class DetectorMask {

    private static final ImageBuffer BUILTIN_NONE = ImageBuffer.fromBytes(1, 1, new byte[]{(byte) 0xFF});
    private static final String EUI_OCCULTED_RESOURCE = "/data/eui_mask_2x2_1504.fits";

    public static final DetectorMask NONE = new DetectorMask(BUILTIN_NONE);
    public static DetectorMask EUI_OCCULTED = NONE;

    private final ImageBuffer imageBuffer;

    private DetectorMask(ImageBuffer _imageBuffer) {
        imageBuffer = _imageBuffer;
    }

    public static void loadBuiltins() {
        EUI_OCCULTED = new DetectorMask(loadImageBuffer(EUI_OCCULTED_RESOURCE));
    }

    public ImageBuffer getImageBuffer() {
        return imageBuffer;
    }

    private static ImageBuffer loadImageBuffer(String resourcePath) {
        try (InputStream in = FileUtils.getResource(resourcePath);
             FitsInputStream input = new FitsInputStream(in)) {
            Header header = Header.readHeader(input);
            if (header == null || header.getIntValue("BITPIX") != 8 || header.getIntValue("NAXIS") != 2
                    || header.getDoubleValue("BZERO", 0) != 0 || header.getDoubleValue("BSCALE", 1) != 1)
                throw new Exception("Detector mask must be an unscaled 8-bit FITS image");
            int height = header.getIntValue("NAXIS2");
            int width = header.getIntValue("NAXIS1");
            if (width <= 0 || height <= 0)
                throw new Exception("Detector mask must be a non-empty 2D FITS image");
            byte[] row = new byte[width];
            try (ImageBuffer.WriteBuffer output = ImageBuffer.createWriteBuffer(width, height, ImageBuffer.Format.Gray8)) {
                ByteBuffer outputPixels = output.byteBuffer();
                for (int y = 0; y < height; y++) {
                    input.readFully(row);
                    outputPixels.put(width * (height - 1 - y), row);
                }
                return output.finish();
            }
        } catch (Exception e) {
            Log.error("Cannot load detector mask " + resourcePath, e);
            return BUILTIN_NONE;
        }
    }

}
