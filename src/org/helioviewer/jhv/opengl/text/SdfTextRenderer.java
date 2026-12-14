package org.helioviewer.jhv.opengl.text;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.io.JSONUtils;
import org.helioviewer.jhv.opengl.BufCoord;
import org.helioviewer.jhv.opengl.GL;
import org.helioviewer.jhv.opengl.GLSLTexture;
import org.helioviewer.jhv.opengl.GLTexture;
import org.helioviewer.jhv.opengl.Transform;

import org.joml.Vector3f;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

public final class SdfTextRenderer {
    private static final String ATLAS_IMAGE = "/sdf/atlas-128.png";
    private static final String ATLAS_JSON = "/sdf/atlas-128.json";
    private static final String ATLAS_CHARSET = "/sdf/charset";
    private static final float ATLAS_PADDING = 12; // -pxpadding in extra/font/generate-atlas.sh
    private static final int FALLBACK_CODE_POINT = '?';

    private static final int VERTICES_PER_QUAD = 6;
    private static final int QUADS_PER_BUFFER = 512;
    private static final int TOTAL_BUFFER_VERTICES = QUADS_PER_BUFFER * VERTICES_PER_QUAD;
    private static final float SURFACE_EPSILON = 0.03f;

    private final GLTexture texture;
    private final Map<Integer, Glyph> glyphs = new HashMap<>();
    private final Glyph[] asciiGlyphs = new Glyph[128];
    private final Glyph fallbackGlyph;
    private final float[] kerning;
    private final int glyphCount;
    private final Set<Integer> missingGlyphs = new HashSet<>();
    private final float fontSize;
    private final float unitRangeX;
    private final float unitRangeY;

    private final GLSLTexture glslTexture = new GLSLTexture();
    private float[] textColor = Colors.WhiteFloat;
    private boolean rendering3D;
    private final BufCoord coordBuf = new BufCoord(TOTAL_BUFFER_VERTICES);

    private final Vector3f transformedA = new Vector3f();
    private final Vector3f transformedB = new Vector3f();
    private final Vector3f transformedC = new Vector3f();
    private final Vector3f transformedD = new Vector3f();

    private CoordPut coordPut = this::putDirect;

    public SdfTextRenderer() {
        try {
            AtlasMetadata atlas = loadAtlas();
            fallbackGlyph = glyphs.get(FALLBACK_CODE_POINT);
            kerning = atlas.kerning;
            glyphCount = atlas.glyphCount;
            validateCharset();
            texture = loadAtlasTexture(ATLAS_IMAGE, atlas);
            try {
                glslTexture.init();
            } catch (RuntimeException | Error e) {
                texture.delete();
                throw e;
            }
            fontSize = atlas.size;
            unitRangeX = atlas.distanceRange / atlas.width;
            unitRangeY = atlas.distanceRange / atlas.height;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load SDF atlas", e);
        }
    }

    public float getFontSize() {
        return fontSize;
    }

    public float measureWidth(String str) {
        return measureLine(str).width();
    }

    public record LineMetrics(float width, float descent) {}

    public LineMetrics measureLine(String str) {
        float width = 0;
        float bottom = 0;
        Glyph previousGlyph = null;
        int len = str.length();
        for (int offset = 0; offset < len; ) {
            int codePoint = str.codePointAt(offset);
            Glyph glyph = getGlyph(codePoint);
            if (previousGlyph != null)
                width += getKerning(previousGlyph, glyph);
            width += glyph.advance;
            bottom = Math.min(bottom, glyph.y0);
            previousGlyph = glyph;
            offset += Character.charCount(codePoint);
        }
        return new LineMetrics(width, Math.max(0, -bottom - ATLAS_PADDING));
    }

    public void beginRendering(int width, int height) {
        beginRendering(true, width, height);
    }

    public void begin3DRendering() {
        beginRendering(false, 0, 0);
    }

    public void setColor(float[] color) {
        flush();
        textColor = color;
    }

    public void draw(String str, float x, float y, float z, float scaleFactor) {
        int len = str.length();
        Glyph previousGlyph = null;
        for (int offset = 0; offset < len; ) {
            int codePoint = str.codePointAt(offset);
            Glyph glyph = getGlyph(codePoint);
            if (previousGlyph != null)
                x += getKerning(previousGlyph, glyph) * scaleFactor;
            float advance = glyph.draw(x, y, z, scaleFactor);
            x += advance * scaleFactor;
            previousGlyph = glyph;
            offset += Character.charCount(codePoint);
        }
    }

    public void draw(String str, Vector3f origin, Vector3f basisX, Vector3f basisY, float scaleFactor) {
        float x = 0;
        int len = str.length();
        Glyph previousGlyph = null;
        for (int offset = 0; offset < len; ) {
            int codePoint = str.codePointAt(offset);
            Glyph glyph = getGlyph(codePoint);
            if (previousGlyph != null)
                x += getKerning(previousGlyph, glyph) * scaleFactor;
            float advance = glyph.draw(origin, basisX, basisY, x, 0, scaleFactor);
            x += advance * scaleFactor;
            previousGlyph = glyph;
            offset += Character.charCount(codePoint);
        }
    }

    public void flush() {
        drawVertices();
    }

    public void endRendering() {
        endRendering(true);
    }

    public void end3DRendering() {
        endRendering(false);
    }

    public void dispose() {
        texture.delete();
        glslTexture.dispose();
    }

    public void setDirectPut() {
        coordPut = this::putDirect;
    }

    public void setSurfacePut() {
        coordPut = this::putSurface;
    }

    private void beginRendering(boolean ortho, int width, int height) {
        if (ortho) {
            GL.glDisable(GL.DEPTH_TEST);

            Transform.pushProjection();
            Transform.setOrtho2DProjection(0, width, 0, height);
            Transform.pushView();
            Transform.setIdentityView();
        } else
            rendering3D = true;
    }

    private void endRendering(boolean ortho) {
        flush();
        if (ortho) {
            GL.glEnable(GL.DEPTH_TEST);

            Transform.popView();
            Transform.popProjection();
        } else
            rendering3D = false;
    }

    private AtlasMetadata loadAtlas() throws IOException {
        JSONObject json;
        try (InputStream input = FileUtils.getResource(ATLAS_JSON)) {
            json = JSONUtils.get(input);
        }

        JSONObject atlasJson = json.getJSONObject("atlas");
        String type = atlasJson.getString("type");
        if (!"sdf".equals(type))
            throw new IOException(ATLAS_JSON + " must contain a single-channel SDF atlas, found: " + type);
        if (atlasJson.optFloat("distanceRangeMiddle", 0) != 0)
            throw new IOException(ATLAS_JSON + " must use a symmetric SDF distance range");

        int width = atlasJson.getInt("width");
        int height = atlasJson.getInt("height");
        int maxMipLevel = atlasJson.getInt("maxMipLevel");
        if (width <= 0 || height <= 0 || maxMipLevel < 0 || maxMipLevel > Integer.numberOfTrailingZeros(width | height))
            throw new IOException(ATLAS_JSON + " dimensions must align to the coarsest mip level");
        float distanceRange = atlasJson.getFloat("distanceRange");
        float size = atlasJson.getFloat("size");

        JSONArray glyphArray = json.getJSONArray("glyphs");
        int atlasGlyphCount = glyphArray.length();
        float[] atlasKerning = new float[atlasGlyphCount * atlasGlyphCount];
        for (int i = 0; i < atlasGlyphCount; i++) {
            JSONObject glyphJson = glyphArray.getJSONObject(i);
            int codePoint = glyphJson.getInt("unicode");
            float advance = glyphJson.getFloat("advance") * size;
            JSONObject planeBounds = glyphJson.optJSONObject("planeBounds");
            JSONObject atlasBounds = glyphJson.optJSONObject("atlasBounds");
            Glyph glyph = planeBounds == null || atlasBounds == null
                    ? new Glyph(i, advance)
                    : new Glyph(i, advance, size, width, height, planeBounds, atlasBounds);
            glyphs.put(codePoint, glyph);
            if (codePoint >= 0 && codePoint < asciiGlyphs.length)
                asciiGlyphs[codePoint] = glyph;
        }

        JSONArray kerningArray = json.optJSONArray("kerning");
        if (kerningArray != null) {
            for (int i = 0; i < kerningArray.length(); i++) {
                JSONObject kerningJson = kerningArray.getJSONObject(i);
                int left = kerningJson.getInt("unicode1");
                int right = kerningJson.getInt("unicode2");
                float kerningAdvance = kerningJson.getFloat("advance") * size;
                atlasKerning[glyphs.get(left).index * atlasGlyphCount + glyphs.get(right).index] = kerningAdvance;
            }
        }

        if (!glyphs.containsKey(FALLBACK_CODE_POINT))
            throw new IOException(ATLAS_JSON + " is missing fallback glyph " + describeCodePoint(FALLBACK_CODE_POINT));

        return new AtlasMetadata(width, height, maxMipLevel, distanceRange, size, atlasGlyphCount, atlasKerning);
    }

    private void validateCharset() throws IOException {
        String charset = FileUtils.readResourceString(ATLAS_CHARSET).trim();
        if (charset.length() >= 2 && charset.charAt(0) == '"' && charset.charAt(charset.length() - 1) == '"')
            charset = charset.substring(1, charset.length() - 1);

        int len = charset.length();
        for (int offset = 0; offset < len; ) {
            int codePoint = charset.codePointAt(offset);
            if (!glyphs.containsKey(codePoint))
                Log.warn("SDF charset glyph absent from atlas: " + describeCodePoint(codePoint));
            offset += Character.charCount(codePoint);
        }
    }

    private Glyph getGlyph(int codePoint) {
        Glyph glyph = codePoint >= 0 && codePoint < asciiGlyphs.length ? asciiGlyphs[codePoint] : glyphs.get(codePoint);
        if (glyph != null)
            return glyph;

        if (missingGlyphs.add(codePoint))
            Log.warn("SDF glyph absent from atlas: " + describeCodePoint(codePoint) + ", using '?'");
        return fallbackGlyph;
    }

    private static String describeCodePoint(int codePoint) {
        return "'" + new String(Character.toChars(codePoint)) + "' (U+" + Integer.toHexString(codePoint).toUpperCase() + ")";
    }

    private float getKerning(Glyph left, Glyph right) {
        return kerning[left.index * glyphCount + right.index];
    }

    private void putDirect(float x, float y, float z, float w, float c0, float c1) {
        coordBuf.putCoord(x, y, z, w, c0, c1);
    }

    private void putSurface(float x, float y, float z, float w, float c0, float c1) {
        float n = 1 - x * x - y * y;
        if (n > 0) {
            float scale = 1 + SURFACE_EPSILON;
            float zSurface = (float) Math.sqrt(n);
            coordBuf.putCoord(x * scale, y * scale, zSurface * scale, w, c0, c1);
        } else {
            coordBuf.putCoord(x, y, SURFACE_EPSILON, w, c0, c1);
        }
    }

    private void drawVertices() {
        int vertexCount = coordBuf.getCount();
        if (vertexCount > 0) {
            if (rendering3D)
                GL.glDepthMask(false);

            texture.bind();

            glslTexture.setCoord(coordBuf);
            glslTexture.renderSdfTexture(textColor, unitRangeX, unitRangeY);

            if (rendering3D)
                GL.glDepthMask(true);
        }
    }

    private interface CoordPut {
        void put(float x, float y, float z, float w, float c0, float c1);
    }

    private record AtlasMetadata(int width, int height, int maxMipLevel, float distanceRange, float size, int glyphCount, float[] kerning) {}

    private final class Glyph {
        private final int index;
        private final float advance;
        private final boolean drawable;
        private final float x0;
        private final float y0;
        private final float x1;
        private final float y1;
        private final float u0;
        private final float v0;
        private final float u1;
        private final float v1;

        private Glyph(int glyphIndex, float glyphAdvance) { // glyph which only advances the pen.
            index = glyphIndex;
            advance = glyphAdvance;
            drawable = false;
            x0 = y0 = x1 = y1 = u0 = v0 = u1 = v1 = 0;
        }

        private Glyph(int glyphIndex, float glyphAdvance, float size, int atlasWidth, int atlasHeight,
                      JSONObject planeBounds, JSONObject atlasBounds) {
            index = glyphIndex;
            advance = glyphAdvance;
            drawable = true;
            x0 = planeBounds.getFloat("left") * size;
            y0 = planeBounds.getFloat("bottom") * size;
            x1 = planeBounds.getFloat("right") * size;
            y1 = planeBounds.getFloat("top") * size;
            u0 = atlasBounds.getFloat("left") / atlasWidth;
            u1 = atlasBounds.getFloat("right") / atlasWidth;
            v0 = 1f - atlasBounds.getFloat("bottom") / atlasHeight;
            v1 = 1f - atlasBounds.getFloat("top") / atlasHeight;
        }

        private float draw(float inX, float inY, float z, float scaleFactor) {
            if (drawable) {
                float xLeft = inX + x0 * scaleFactor;
                float xRight = inX + x1 * scaleFactor;
                float yBottom = inY + y0 * scaleFactor;
                float yTop = inY + y1 * scaleFactor;

                coordPut.put(xLeft, yBottom, z, 1, u0, v0); // A
                coordPut.put(xRight, yBottom, z, 1, u1, v0); // B
                coordPut.put(xRight, yTop, z, 1, u1, v1); // C
                coordPut.put(xLeft, yBottom, z, 1, u0, v0); // A
                coordPut.put(xRight, yTop, z, 1, u1, v1); // C
                coordPut.put(xLeft, yTop, z, 1, u0, v1); // D
                flushIfFull();
            }
            return advance;
        }

        private float draw(Vector3f origin, Vector3f basisX, Vector3f basisY, float inX, float inY, float scaleFactor) {
            if (drawable) {
                float xLeft = inX + x0 * scaleFactor;
                float xRight = inX + x1 * scaleFactor;
                float yBottom = inY + y0 * scaleFactor;
                float yTop = inY + y1 * scaleFactor;

                transformedA.set(origin).fma(xLeft, basisX).fma(yBottom, basisY);
                transformedB.set(origin).fma(xRight, basisX).fma(yBottom, basisY);
                transformedC.set(origin).fma(xRight, basisX).fma(yTop, basisY);
                transformedD.set(origin).fma(xLeft, basisX).fma(yTop, basisY);

                coordPut.put(transformedA.x, transformedA.y, transformedA.z, 1, u0, v0); // A
                coordPut.put(transformedB.x, transformedB.y, transformedB.z, 1, u1, v0); // B
                coordPut.put(transformedC.x, transformedC.y, transformedC.z, 1, u1, v1); // C
                coordPut.put(transformedA.x, transformedA.y, transformedA.z, 1, u0, v0); // A
                coordPut.put(transformedC.x, transformedC.y, transformedC.z, 1, u1, v1); // C
                coordPut.put(transformedD.x, transformedD.y, transformedD.z, 1, u0, v1); // D
                flushIfFull();
            }
            return advance;
        }
    }

    private void flushIfFull() {
        if (coordBuf.getCount() >= TOTAL_BUFFER_VERTICES)
            drawVertices();
    }

    private static GLTexture loadAtlasTexture(String resource, AtlasMetadata atlas) throws IOException {
        ByteBuffer encoded;
        try (InputStream input = FileUtils.getResource(resource)) {
            byte[] bytes = input.readAllBytes();
            encoded = MemoryUtil.memAlloc(bytes.length);
            encoded.put(bytes).flip();
        }

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer width = stack.mallocInt(1);
            IntBuffer height = stack.mallocInt(1);
            IntBuffer ignoredChannels = stack.mallocInt(1);
            ByteBuffer pixels = STBImage.stbi_load_from_memory(encoded, width, height, ignoredChannels, 1);
            if (pixels == null)
                throw new IOException("Failed to decode " + resource + ": " + STBImage.stbi_failure_reason());

            try {
                int actualWidth = width.get(0);
                int actualHeight = height.get(0);
                if (actualWidth != atlas.width || actualHeight != atlas.height) {
                    throw new IOException(resource + " dimensions " + actualWidth + "x" + actualHeight + " do not match atlas JSON "
                            + atlas.width + "x" + atlas.height);
                }

                GLTexture texture = new GLTexture(GL.TEXTURE_2D, GLTexture.Unit.THREE);
                try {
                    if (!texture.upload2D(GLTexture.Format.R8, atlas.width, atlas.height, GL.LINEAR_MIPMAP_LINEAR, GL.LINEAR,
                            GL.CLAMP_TO_EDGE, GL.CLAMP_TO_EDGE, atlas.maxMipLevel, pixels))
                        throw new IOException("Failed to upload " + resource);
                    return texture;
                } catch (IOException | RuntimeException | Error e) {
                    texture.delete();
                    throw e;
                }
            } finally {
                STBImage.stbi_image_free(pixels);
            }
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }
}
