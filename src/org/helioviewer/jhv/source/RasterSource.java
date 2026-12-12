package org.helioviewer.jhv.source;

import java.awt.Graphics;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferUShort;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.awt.image.SampleModel;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.Iterator;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.ImageInputStream;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.image.ClipSet;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageFilter;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.wcs.ImageGrid;

// One image readable by ImageIO; the file is read again for each decode.
public final class RasterSource implements Source {

    private record Info(@Nullable String xml, int width, int height, @Nullable LUT lut) {}

    private interface ReaderAction<T> {
        T run(ImageReader reader) throws Exception;
    }

    private final File file;
    private final @Nullable String xml;
    private final ResolutionSet levels;
    private final @Nullable LUT lut;

    public RasterSource(File _file) throws Exception {
        file = _file;
        Info info = withReader(file, reader -> readInfo(file, reader));
        xml = info.xml();
        levels = new ResolutionSet(new ImageGrid[]{new ImageGrid(0, info.width(), info.height())}, 1);
        lut = info.lut();
    }

    @Override
    public int frames() {
        return 1;
    }

    @Nullable
    @Override
    public String xml(int frame) {
        return xml;
    }

    @Override
    public ResolutionSet levels(int frame) {
        return levels;
    }

    @Nullable
    @Override
    public LUT lut() {
        return lut;
    }

    @Override
    public ImageBuffer decode(int frame, int level, ImageFilter filter,
                              @Nullable ImageProcessingSettings.FITSParameters fits, @Nullable ClipSet.Range clip) throws Exception {
        return withReader(file, reader -> convertImage(reader.read(0), filter));
    }

    @Override
    public void close() {}

    private static <T> T withReader(File file, ReaderAction<T> action) throws Exception {
        try (ImageInputStream iis = new FileImageInputStream(file)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext())
                throw new Exception("No image reader found");
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true);
                return action.run(reader);
            } finally {
                reader.dispose();
            }
        }
    }

    private static Info readInfo(File file, ImageReader reader) throws Exception {
        String xml = null;
        // read metadata of first image
        try {
            IIOMetadata metadata = reader.getImageMetadata(0); // random files may have malformed metadata
            IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree("javax_imageio_1.0");
            Object text = root.getElementsByTagName("TextEntry").item(0);
            if (text instanceof IIOMetadataNode mn) {
                xml = mn.getAttribute("value");
            }
        } catch (Exception e) {
            Log.error(file.toString(), e);
        }
        LUT lut = readLUT(reader.getImageTypes(0).next().getColorModel());
        return new Info(xml, reader.getWidth(0), reader.getHeight(0), lut);
    }

    private static ImageBuffer convertImage(BufferedImage image, ImageFilter filter) {
        int w = image.getWidth();
        int h = image.getHeight();

        switch (image.getType()) {
            case BufferedImage.TYPE_BYTE_GRAY, BufferedImage.TYPE_BYTE_INDEXED -> {
                return ImageBuffer.fromBytes(w, h, ((DataBufferByte) image.getRaster().getDataBuffer()).getData(), filter);
            }
            case BufferedImage.TYPE_USHORT_GRAY -> {
                return ImageBuffer.fromShorts(w, h, toHalfFloatInPlace(((DataBufferUShort) image.getRaster().getDataBuffer()).getData()), filter);
            }
            default -> {
                try (ImageBuffer.WriteBuffer output = ImageBuffer.createWriteBuffer(w, h, ImageBuffer.Format.RGBA32)) {
                    // Java2D composites over transparent black directly in the final upload buffer.
                    ByteBuffer pixels = output.clearPixels().byteBuffer();
                    DataBuffer data = new DataBuffer(DataBuffer.TYPE_BYTE, pixels.capacity()) {
                        @Override public int getElem(int bank, int i) { return pixels.get(i) & 255; }
                        @Override public void setElem(int bank, int i, int value) { pixels.put(i, (byte) value); }
                    };
                    ColorModel rgba = new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB),
                            true, true, Transparency.TRANSLUCENT, DataBuffer.TYPE_BYTE);
                    SampleModel model = rgba.createCompatibleSampleModel(w, h);
                    BufferedImage target = new BufferedImage(rgba, Raster.createWritableRaster(model, data, null), true, null);
                    Graphics g = target.getGraphics();
                    try {
                        g.drawImage(image, 0, 0, null);
                    } finally {
                        g.dispose();
                    }
                    return output.finish();
                }
            }
        }
    }

    private static short[] toHalfFloatInPlace(short[] data) {
        for (int i = 0; i < data.length; i++)
            data[i] = Float.floatToFloat16((data[i] & 0xFFFF) / 65535f);
        return data;
    }

    @Nullable
    private static LUT readLUT(ColorModel cm) {
        if (cm instanceof IndexColorModel icm) {
            int num = icm.getMapSize();
            byte[] r = new byte[num];
            byte[] g = new byte[num];
            byte[] b = new byte[num];
            icm.getReds(r);
            icm.getGreens(g);
            icm.getBlues(b);
            return LUT.fromOpaqueRgb("built-in", r, g, b);
        }
        return null;
    }

}
