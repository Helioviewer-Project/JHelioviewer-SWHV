package org.helioviewer.jhv.source;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.image.ClipSet;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageFilter;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.wcs.ImageGrid;

import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

// One raster image (PNG or JPEG); the file is read again for each decode.
public final class RasterSource implements Source {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final int IHDR = 0x49484452;
    private static final int PLTE = 0x504C5445;
    private static final int IDAT = 0x49444154;
    private static final int IEND = 0x49454E44;
    private static final int TRNS = 0x74524E53;
    private static final int TEXT = 0x74455874;
    private static final int ZTXT = 0x7A545874;
    private static final int ITXT = 0x69545874;
    private static final int MAX_TEXT_BYTES = 16 * 1024 * 1024;

    private record Info(@Nullable String xml, int width, int height, @Nullable LUT lut) {}

    private record PngHeader(int width, int height, int bitDepth, int colorType,
                             boolean hasTransparency, int plteOffset, int plteLength, @Nullable String xml) {
        boolean isIndexed8() {
            return colorType == 3 && bitDepth == 8;
        }
    }

    private final File file;
    private final @Nullable String xml;
    private final ResolutionSet levels;
    private final @Nullable LUT lut;

    public RasterSource(File _file) throws Exception {
        file = _file;
        Info info = readInfo(file, readFile(file));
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
        byte[] data = readFile(file);
        if (isPng(data)) {
            PngHeader png = parsePng(file, data, false);
            ByteBuffer encoded = toDirectBuffer(data);
            try {
                if (png.isIndexed8()) {
                    maskIndexedPngAsGray8(encoded, data);
                    return decodeStbGray8(encoded, filter);
                }
                if (png.colorType == 0 && !png.hasTransparency)
                    return png.bitDepth == 16 ? decodeStbGray16(encoded, filter) : decodeStbGray8(encoded, filter);
                return decodeStbRgba(encoded, png.colorType == 2 && !png.hasTransparency);
            } finally {
                MemoryUtil.memFree(encoded);
            }
        }

        ByteBuffer encoded = toDirectBuffer(data);
        try {
            int comp;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer w = stack.mallocInt(1);
                IntBuffer h = stack.mallocInt(1);
                IntBuffer c = stack.mallocInt(1);
                if (!STBImage.stbi_info_from_memory(encoded, w, h, c))
                    throw new IOException("Failed to inspect image: " + STBImage.stbi_failure_reason());
                comp = c.get(0);
            }
            if (comp == 1)
                return STBImage.stbi_is_16_bit_from_memory(encoded)
                        ? decodeStbGray16(encoded, filter)
                        : decodeStbGray8(encoded, filter);
            return decodeStbRgba(encoded, comp == 3);
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    @Override
    public void close() {}

    private static byte[] readFile(File file) throws IOException {
        byte[] data = Files.readAllBytes(file.toPath());
        if (data.length == 0)
            throw new IOException("Empty image file");
        return data;
    }

    private static Info readInfo(File file, byte[] data) throws IOException {
        if (isPng(data)) {
            PngHeader png = parsePng(file, data, true);
            LUT builtIn = png.isIndexed8() ? readPngLut(data, png.plteOffset, png.plteLength) : null;
            return new Info(png.xml, png.width, png.height, builtIn);
        }

        ByteBuffer encoded = toDirectBuffer(data);
        try {
            int width;
            int height;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer w = stack.mallocInt(1);
                IntBuffer h = stack.mallocInt(1);
                IntBuffer comp = stack.mallocInt(1);
                if (!STBImage.stbi_info_from_memory(encoded, w, h, comp) || w.get(0) <= 0 || h.get(0) <= 0)
                    throw new IOException("Unsupported image: " + STBImage.stbi_failure_reason());
                width = w.get(0);
                height = h.get(0);
            }
            Math.multiplyExact(width, height);
            String comment = isJpeg(data) ? readJpegComment(data) : null;
            return new Info(comment, width, height, null);
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    private static ByteBuffer toDirectBuffer(byte[] data) {
        ByteBuffer buffer = MemoryUtil.memAlloc(data.length);
        buffer.put(data).flip();
        return buffer;
    }

    private static ImageBuffer decodeStbGray8(ByteBuffer encoded, ImageFilter filter) throws IOException {
        int width;
        int height;
        ByteBuffer decoded;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer w = stack.mallocInt(1);
            IntBuffer h = stack.mallocInt(1);
            IntBuffer comp = stack.mallocInt(1);
            decoded = STBImage.stbi_load_from_memory(encoded, w, h, comp, 1);
            if (decoded == null)
                throw new IOException("Failed to decode image: " + STBImage.stbi_failure_reason());
            width = w.get(0);
            height = h.get(0);
        }
        try {
            try (ImageBuffer.WriteBuffer output = ImageBuffer.createWriteBuffer(width, height, ImageBuffer.Format.Gray8)) {
                ByteBuffer out = output.byteBuffer();
                MemoryUtil.memCopy(MemoryUtil.memAddress(decoded), MemoryUtil.memAddress(out), out.capacity());
                return output.finish(filter);
            }
        } finally {
            STBImage.stbi_image_free(decoded);
        }
    }

    private static ImageBuffer decodeStbGray16(ByteBuffer encoded, ImageFilter filter) throws IOException {
        int width;
        int height;
        ShortBuffer decoded;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer w = stack.mallocInt(1);
            IntBuffer h = stack.mallocInt(1);
            IntBuffer comp = stack.mallocInt(1);
            decoded = STBImage.stbi_load_16_from_memory(encoded, w, h, comp, 1);
            if (decoded == null)
                throw new IOException("Failed to decode 16-bit image: " + STBImage.stbi_failure_reason());
            width = w.get(0);
            height = h.get(0);
        }
        try {
            try (ImageBuffer.WriteBuffer output = ImageBuffer.createWriteBuffer(width, height, ImageBuffer.Format.Gray16F)) {
                ShortBuffer out = output.shortBuffer();
                int count = out.capacity();
                for (int i = 0; i < count; i++)
                    out.put(i, Float.floatToFloat16((decoded.get(i) & 0xFFFF) / 65535f));
                return output.finish(filter);
            }
        } finally {
            STBImage.stbi_image_free(decoded);
        }
    }

    private static ImageBuffer decodeStbRgba(ByteBuffer encoded, boolean opaque) throws IOException {
        int width;
        int height;
        ByteBuffer decoded;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer w = stack.mallocInt(1);
            IntBuffer h = stack.mallocInt(1);
            IntBuffer comp = stack.mallocInt(1);
            decoded = STBImage.stbi_load_from_memory(encoded, w, h, comp, 4);
            if (decoded == null)
                throw new IOException("Failed to decode image: " + STBImage.stbi_failure_reason());
            width = w.get(0);
            height = h.get(0);
        }
        try {
            try (ImageBuffer.WriteBuffer output = ImageBuffer.createWriteBuffer(width, height, ImageBuffer.Format.RGBA32)) {
                ByteBuffer out = output.byteBuffer();
                int bytes = out.capacity();
                if (opaque) {
                    MemoryUtil.memCopy(MemoryUtil.memAddress(decoded), MemoryUtil.memAddress(out), bytes);
                } else {
                    for (int i = 0; i < bytes; i += 4) {
                        int a = decoded.get(i + 3) & 0xFF;
                        if (a == 255) {
                            out.put(i, decoded.get(i));
                            out.put(i + 1, decoded.get(i + 1));
                            out.put(i + 2, decoded.get(i + 2));
                            out.put(i + 3, (byte) 0xFF);
                        } else if (a == 0) {
                            out.putInt(i, 0);
                        } else {
                            out.put(i, (byte) (((decoded.get(i) & 0xFF) * a + 127) / 255));
                            out.put(i + 1, (byte) (((decoded.get(i + 1) & 0xFF) * a + 127) / 255));
                            out.put(i + 2, (byte) (((decoded.get(i + 2) & 0xFF) * a + 127) / 255));
                            out.put(i + 3, (byte) a);
                        }
                    }
                }
                return output.finish();
            }
        } finally {
            STBImage.stbi_image_free(decoded);
        }
    }

    private static boolean isPng(byte[] data) {
        if (data.length < PNG_SIGNATURE.length)
            return false;
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (data[i] != PNG_SIGNATURE[i])
                return false;
        }
        return true;
    }

    private static boolean isJpeg(byte[] data) {
        return data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
    }

    private static PngHeader parsePng(File file, byte[] data, boolean readMetadata) throws IOException {
        if (data.length < 33 || be32(data, 8) != 13 || be32(data, 12) != IHDR)
            throw new IOException("Invalid PNG header");

        int width = be32(data, 16);
        int height = be32(data, 20);
        if (width <= 0 || height <= 0)
            throw new IOException("Invalid PNG dimensions");
        Math.multiplyExact(width, height);

        int bitDepth = data[24] & 0xFF;
        int colorType = data[25] & 0xFF;
        int compression = data[26] & 0xFF;
        int filterMethod = data[27] & 0xFF;
        int interlace = data[28] & 0xFF;
        if (compression != 0 || filterMethod != 0 || (interlace != 0 && interlace != 1) || !validPngFormat(colorType, bitDepth))
            throw new IOException("Unsupported PNG format");

        int plteOffset = -1;
        int plteLength = 0;
        boolean hasTransparency = false;
        boolean hasIdat = false;
        boolean hasIend = false;

        int textStart = -1;
        int textEnd = -1;
        int itxtStart = -1;
        int itxtEnd = -1;
        int ztxtStart = -1;
        int ztxtEnd = -1;

        int pos = 33;
        while (pos <= data.length - 12) {
            int len = be32(data, pos);
            int type = be32(data, pos + 4);
            int dataStart = pos + 8;
            if (len < 0 || len > data.length - dataStart - 4)
                throw new IOException("Truncated PNG chunk");
            int dataEnd = dataStart + len;

            if (type == PLTE) {
                if (hasIdat)
                    throw new IOException("PNG palette after image data");
                if (colorType == 3 && plteOffset < 0) {
                    if (len == 0 || len > 256 * 3 || len % 3 != 0)
                        throw new IOException("Invalid PNG palette");
                    plteOffset = dataStart;
                    plteLength = len;
                }
            } else if (type == TRNS) {
                if ((colorType == 0 || colorType == 2) && len > 0)
                    hasTransparency = true;
            } else if (type == IDAT) {
                hasIdat = true;
            } else if (readMetadata && type == TEXT && textStart < 0) {
                textStart = dataStart;
                textEnd = dataEnd;
            } else if (readMetadata && type == ITXT && itxtStart < 0) {
                itxtStart = dataStart;
                itxtEnd = dataEnd;
            } else if (readMetadata && type == ZTXT && ztxtStart < 0) {
                ztxtStart = dataStart;
                ztxtEnd = dataEnd;
            } else if (type == IEND) {
                hasIend = true;
                break;
            }
            pos = dataEnd + 4;
        }

        if (!hasIdat)
            throw new IOException("Missing PNG image data");
        if (!hasIend)
            throw new IOException("Missing PNG IEND chunk");
        if (colorType == 3 && plteOffset < 0)
            throw new IOException("Missing PNG palette");

        String xml = null;
        if (readMetadata) {
            // Match ImageIO javax_imageio_1.0 TextEntry priority: tEXt, then iTXt, then zTXt.
            try {
                if (textStart >= 0)
                    xml = readPngText(TEXT, data, textStart, textEnd);
                else if (itxtStart >= 0)
                    xml = readPngText(ITXT, data, itxtStart, itxtEnd);
                else if (ztxtStart >= 0)
                    xml = readPngText(ZTXT, data, ztxtStart, ztxtEnd);
            } catch (Exception e) {
                Log.error(file.toString(), e);
            }
        }
        return new PngHeader(width, height, bitDepth, colorType, hasTransparency, plteOffset, plteLength, xml);
    }

    private static boolean validPngFormat(int colorType, int bitDepth) {
        return switch (colorType) {
            case 0 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8 || bitDepth == 16;
            case 2, 4, 6 -> bitDepth == 8 || bitDepth == 16;
            case 3 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8;
            default -> false;
        };
    }

    private static LUT readPngLut(byte[] data, int offset, int length) {
        int count = length / 3;
        byte[] r = new byte[256];
        byte[] g = new byte[256];
        byte[] b = new byte[256];
        for (int i = 0; i < count; i++) {
            int base = offset + i * 3;
            r[i] = data[base];
            g[i] = data[base + 1];
            b[i] = data[base + 2];
        }
        if (count < 256) {
            // Match JDK PNGImageReader: pad short 8-bit palettes by repeating the last color.
            Arrays.fill(r, count, 256, r[count - 1]);
            Arrays.fill(g, count, 256, g[count - 1]);
            Arrays.fill(b, count, 256, b[count - 1]);
        }
        return LUT.fromOpaqueRgb("built-in", r, g, b);
    }

    private static String readPngText(int type, byte[] data, int start, int end) throws IOException {
        int nul = findZero(data, start, end);
        if (nul < 0)
            throw new IOException("Malformed PNG text chunk");
        if (type == TEXT)
            return new String(data, nul + 1, end - nul - 1, StandardCharsets.ISO_8859_1);
        if (type == ZTXT) {
            if (nul + 2 > end || data[nul + 1] != 0)
                throw new IOException("Malformed PNG zTXt chunk");
            return new String(inflateText(data, nul + 2, end - nul - 2), StandardCharsets.ISO_8859_1);
        }
        if (nul + 3 > end)
            throw new IOException("Malformed PNG iTXt chunk");
        int compFlag = data[nul + 1] & 0xFF;
        int compMethod = data[nul + 2] & 0xFF;
        int nul2 = findZero(data, nul + 3, end);
        if (nul2 < 0)
            throw new IOException("Malformed PNG iTXt chunk");
        int nul3 = findZero(data, nul2 + 1, end);
        if (nul3 < 0)
            throw new IOException("Malformed PNG iTXt chunk");
        int textStart = nul3 + 1;
        int textLen = end - textStart;
        if (compFlag == 0)
            return new String(data, textStart, textLen, StandardCharsets.UTF_8);
        if (compFlag == 1 && compMethod == 0)
            return new String(inflateText(data, textStart, textLen), StandardCharsets.UTF_8);
        throw new IOException("Unsupported PNG iTXt compression");
    }

    private static byte[] inflateText(byte[] data, int offset, int length) throws IOException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data, offset, length);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(length, 32768) * 2);
            byte[] buf = new byte[4096];
            int total = 0;
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n > 0) {
                    total += n;
                    if (total > MAX_TEXT_BYTES)
                        throw new IOException("PNG text chunk exceeds size limit");
                    out.write(buf, 0, n);
                } else if (!inflater.finished()) {
                    throw new IOException("Truncated compressed PNG text");
                }
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new IOException("Corrupt compressed PNG text", e);
        } finally {
            inflater.end();
        }
    }

    private static void maskIndexedPngAsGray8(ByteBuffer encoded, byte[] data) {
        // 8-bit indexed PNG (colorType 3) shares the exact 1-byte/pixel IDAT stream, filters
        // and Adam7 layout of 8-bit grayscale (colorType 0); STBImage ignores CRCs and unknown
        // ancillary chunks, so patching IHDR and masking PLTE/tRNS decodes raw indices in native C.
        encoded.put(25, (byte) 0);
        int pos = 33;
        while (pos <= data.length - 12) {
            int len = be32(data, pos);
            int type = be32(data, pos + 4);
            if (type == PLTE)
                encoded.put(pos + 4, (byte) 'p');
            else if (type == TRNS)
                encoded.put(pos + 7, (byte) 'z');
            else if (type == IEND)
                break;
            pos += 12 + len;
        }
    }

    @Nullable
    private static String readJpegComment(byte[] data) {
        int pos = 2;
        while (pos < data.length) {
            if ((data[pos] & 0xFF) != 0xFF)
                return null;
            while (pos < data.length && (data[pos] & 0xFF) == 0xFF)
                pos++;
            if (pos >= data.length)
                return null;
            int marker = data[pos++] & 0xFF;
            if (marker == 0xD9) // EOI
                return null;
            if (marker == 0x00 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD8))
                continue;
            if (pos + 2 > data.length)
                return null;
            int segLen = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            if (segLen < 2 || pos + segLen > data.length)
                return null;
            if (marker == 0xFE) // COM
                return new String(data, pos + 2, segLen - 2, StandardCharsets.ISO_8859_1);
            pos += segLen;
            if (marker == 0xDA) { // SOS: skip entropy-coded data until next marker
                while (pos < data.length) {
                    if ((data[pos++] & 0xFF) != 0xFF)
                        continue;
                    while (pos < data.length && (data[pos] & 0xFF) == 0xFF)
                        pos++;
                    if (pos >= data.length)
                        return null;
                    int next = data[pos] & 0xFF;
                    if (next == 0x00 || (next >= 0xD0 && next <= 0xD7)) {
                        pos++;
                        continue;
                    }
                    pos--;
                    break;
                }
            }
        }
        return null;
    }

    private static int findZero(byte[] data, int start, int end) {
        for (int i = start; i < end; i++) {
            if (data[i] == 0)
                return i;
        }
        return -1;
    }

    private static int be32(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24)
                | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8)
                | (data[offset + 3] & 0xFF);
    }

}
