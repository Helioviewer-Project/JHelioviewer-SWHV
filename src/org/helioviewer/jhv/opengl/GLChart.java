package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;

import javax.annotation.Nullable;

import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.timelines.ChartGraphics;
import org.helioviewer.jhv.timelines.Rect;

import org.lwjgl.system.MemoryUtil;

// One instance per context. Each pass has a physical GL viewport and a top-down logical drawing space.
public final class GLChart extends GLSLShader implements ChartGraphics {
    private static final int SOLID = 0, TRACE = 1, LINE = 2, CIRCLE = 3, ICON = 4, RADIO = 5, SLICE = 6, GLYPH = 7;
    private static final int STRIDE = 9 * Float.BYTES + 4;

    private final EnumMap<TextStyle, ChartFont> fonts = new EnumMap<>(TextStyle.class);
    private ChartFont font;
    private final HashMap<Crop, Integer> crops = new HashMap<>();
    private final HashSet<Crop> used = new HashSet<>();
    private record Crop(byte[] samples, int x, int y) {}

    private final ChartAtlas atlas = new ChartAtlas(this);
    private ByteBuffer buffer;
    private ByteBuffer upload;
    private int vao;
    private int vbo;
    private int lookup;
    private int shades;
    private LUT lastLut;
    private int extentRef;
    private int source;
    private Theme theme;
    private int color;
    private float lineWidth;
    private double sx, sy;
    private int dx, dy;
    private int originX, originY, width, height;
    private int clipLeft, clipTop, clipRight, clipBottom;
    private @Nullable Rect traceClip;

    public GLChart() {
        super("/glsl/chart.vert", "/glsl/chart.frag");
        try {
            _init();
            buffer = MemoryUtil.memAlloc(8192 * STRIDE);
            vao = GL.glGenVertexArray();
            vbo = GL.glGenBuffer();
            GL.glBindVertexArray(vao);
            GL.glBindBuffer(GL.ARRAY_BUFFER, vbo);
            for (int i = 0; i < 3; i++) {
                GL.glEnableVertexAttribArray(i);
                GL.glVertexAttribPointer(i, 4, i == 2 ? GL.UNSIGNED_BYTE : GL.FLOAT, i == 2, STRIDE, 16L * i);
                GL.glVertexAttribDivisor(i, 1);
            }
            GL.glEnableVertexAttribArray(3);
            GL.glVertexAttribPointer(3, 1, GL.FLOAT, false, STRIDE, 36L);
            GL.glVertexAttribDivisor(3, 1);
            GL.glBindVertexArray(0);
            GL.glBindBuffer(GL.ARRAY_BUFFER, 0);
            GL.glBindBuffer(GL.PIXEL_UNPACK_BUFFER, 0);
            lookup = texture();
            shades = texture();
        } catch (RuntimeException | Error failure) {
            dispose();
            throw failure;
        }
    }

    @Override
    protected void initUniforms(int id) {
        extentRef = requiredUniform(id, "extent");
        setTextureUnit(id, "source", GLTexture.Unit.ZERO);
        setTextureUnit(id, "lookup", GLTexture.Unit.ONE);
    }

    public void dispose() {
        fonts.values().forEach(ChartFont::dispose);
        fonts.clear();
        font = null;
        MemoryUtil.memFree(buffer);
        buffer = null;
        MemoryUtil.memFree(upload);
        upload = null;
        atlas.delete();
        releaseCrops();
        GL.glDeleteTexture(lookup);
        GL.glDeleteTexture(shades);
        lookup = 0;
        shades = 0;
        lastLut = null;
        GL.glDeleteBuffer(vbo);
        GL.glDeleteVertexArray(vao);
        vbo = 0;
        vao = 0;
        _dispose();
    }

    static int texture() {
        int id = GL.glGenTexture();
        GL.glActiveTexture(GL.TEXTURE0);
        GL.glBindTexture(GL.TEXTURE_2D, id);
        GL.glTexParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, GL.NEAREST);
        GL.glTexParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, GL.NEAREST);
        GL.glTexParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.CLAMP_TO_EDGE);
        GL.glTexParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.CLAMP_TO_EDGE);
        return id;
    }

    ByteBuffer scratch(int bytes) {
        if (upload == null || upload.capacity() < bytes) {
            MemoryUtil.memFree(upload);
            upload = null;
            upload = MemoryUtil.memAlloc(bytes);
        }
        return upload.clear().limit(bytes);
    }

    public void begin(Theme _theme, int x, int y, int w, int h, double scaleX, double scaleY, int offsetX, int offsetY) {
        theme = _theme;
        originX = x;
        originY = y;
        width = w;
        height = h;
        sx = scaleX;
        sy = scaleY;
        dx = offsetX;
        dy = offsetY;
        lineWidth = 1;
        color = theme.label();
        setFont(TextStyle.REGULAR);
        use();
        GL.glUniform2f(extentRef, w, h);
        GL.glViewport(x, y, w, h);
        GL.glColorMask(true, true, true, true);
        GL.glDisable(GL.DEPTH_TEST);
        GL.glDisable(GL.CULL_FACE);
        GL.glEnable(GL.BLEND);
        GL.glBlendEquation(GL.FUNC_ADD);
        GL.glBlendFunc(GL.ONE, GL.ONE_MINUS_SRC_ALPHA);
        GL.glEnable(GL.SCISSOR_TEST);
        GL.glBindBuffer(GL.PIXEL_UNPACK_BUFFER, 0);
        GL.glPixelStorei(GL.UNPACK_ALIGNMENT, 1);
        GL.glPixelStorei(GL.UNPACK_ROW_LENGTH, 0);
        GL.glBindVertexArray(vao);
        GL.glBindBuffer(GL.ARRAY_BUFFER, vbo);
        setClip(null);
    }

    public void end() {
        try {
            flush();
        } finally {
            buffer.clear();
            source = 0;
            GL.glBindVertexArray(0);
            GL.glBindBuffer(GL.ARRAY_BUFFER, 0);
            GL.glActiveTexture(GL.TEXTURE0);
            GL.glPixelStorei(GL.UNPACK_ALIGNMENT, 4);
            GL.glDisable(GL.SCISSOR_TEST);
            GL.glEnable(GL.DEPTH_TEST);
            GL.glEnable(GL.CULL_FACE);
            GL.glUseProgram(0);
        }
    }

    @Override
    public void setClip(@Nullable Rect area) {
        flush();
        traceClip = sx < 1 || sy < 1 ? area : null;
        int left = 0, top = 0, right = width, bottom = height;
        if (area != null) {
            left = Math.max(0, px(area.x()));
            top = Math.max(0, py(area.y()));
            right = Math.min(width, px(area.right()));
            bottom = Math.min(height, py(area.bottom()));
        }
        clipLeft = left;
        clipTop = top;
        clipRight = right;
        clipBottom = bottom;
        GL.glScissor(originX + left, originY + height - bottom, Math.max(0, right - left), Math.max(0, bottom - top));
    }

    private void instance(int type, int texture, float x0, float y0, float x1, float y1,
                          float u0, float v0, float u1, float v1, int tint) {
        if ((texture != 0 && source != 0 && source != texture) || buffer.remaining() < STRIDE)
            flush();
        if (texture != 0)
            source = texture;
        buffer.putFloat(x0).putFloat(y0).putFloat(x1).putFloat(y1);
        buffer.putFloat(u0).putFloat(v0).putFloat(u1).putFloat(v1);
        buffer.put((byte) Colors.red(tint)).put((byte) Colors.green(tint)).put((byte) Colors.blue(tint)).put((byte) Colors.alpha(tint));
        buffer.putFloat(type);
    }

    void flush() {
        if (buffer.position() == 0)
            return;
        GL.glActiveTexture(GL.TEXTURE0);
        GL.glBindTexture(GL.TEXTURE_2D, source);
        GL.glBufferData(GL.ARRAY_BUFFER, buffer.flip(), GL.STREAM_DRAW);
        GL.glDrawArraysInstanced(GL.TRIANGLE_STRIP, 0, 4, buffer.remaining() / STRIDE);
        buffer.clear();
        source = 0;
    }

    @Override public Theme theme() { return theme; }
    @Override public double scaleX() { return sx; }
    @Override public double scaleY() { return sy; }
    @Override public void setColor(int value) { color = value; }
    @Override public void setFont(TextStyle style) { font = fonts.computeIfAbsent(style, ChartFont::new); }
    @Override public int stringWidth(String text) { return font.shape(text); }
    @Override public int ascent() { return font.ascent; }
    @Override public int descent() { return font.descent; }
    @Override public void setLineWidth(float value) { lineWidth = value; }

    private int px(int x) { return (int) Math.floor(sx * x + dx + .5); }
    private int py(int y) { return (int) Math.floor(sy * y + dy + .5); }

    @Override
    public void fillRect(int x, int y, int w, int h) {
        if (w > 0 && h > 0)
            instance(SOLID, 0, px(x), py(y), px(x + w), py(y + h), 0, 0, 0, 0, color);
    }

    @Override
    public void drawLine(int x0, int y0, int x1, int y1) {
        int ax = px(x0), ay = py(y0), bx = px(x1), by = py(y1);
        int weight = Math.max(1, (int) Math.round(sx * lineWidth));
        if (ax == bx || ay == by) {
            float pad = weight / 2;
            float tail = weight - pad;
            instance(SOLID, 0, Math.min(ax, bx) - pad, Math.min(ay, by) - pad,
                    Math.max(ax, bx) + tail, Math.max(ay, by) + tail, 0, 0, 0, 0, color);
        } else {
            float center = (weight & 1) * .5f;
            instance(LINE, 0, ax + center, ay + center, bx + center, by + center, weight, 0, 0, 0, color);
        }
    }

    @Override
    public void drawCircle(int x, int y, int diameter) {
        int weight = Math.max(1, (int) Math.round(sx * lineWidth));
        float center = (weight & 1) * .5f;
        float cx = px(x) + center, cy = py(y) + center;
        float r = (float) (sx * diameter * .5);
        instance(CIRCLE, 0, cx - r, cy - r, cx + r, cy + r, weight, 0, 0, 0, color);
    }

    @Override
    public void trace(int x0, int y0, int x1, int y1) {
        int ax = px(x0), ay = py(y0), bx = px(x1), by = py(y1);
        // Downscaling can round an interior sample onto the exclusive plot edge.
        // Use the plot bounds before intersection with the current tile.
        if (traceClip != null) {
            int right = traceClip.right(), bottom = traceClip.bottom();
            int lastX = px(right) - 1, lastY = py(bottom) - 1;
            if (x0 < right)
                ax = Math.min(ax, lastX);
            if (x1 < right)
                bx = Math.min(bx, lastX);
            if (y0 < bottom)
                ay = Math.min(ay, lastY);
            if (y1 < bottom)
                by = Math.min(by, lastY);
        }
        if (Math.max(ax, bx) < 0 || Math.min(ax, bx) >= width || Math.max(ay, by) < 0 || Math.min(ay, by) >= height)
            return;
        // Very distant endpoints lose pixel precision in a float. Evaluate only visible samples in double.
        if (Math.abs((double) bx - ax) > 32768 || Math.abs((double) by - ay) > 32768) {
            if (ax == bx || ay == by) {
                instance(TRACE, 0, Math.max(0, Math.min(ax, bx)), Math.max(0, Math.min(ay, by)),
                        Math.min(width - 1, Math.max(ax, bx)), Math.min(height - 1, Math.max(ay, by)),
                        0, 0, 0, 0, color);
                return;
            }
            boolean steep = Math.abs((double) by - ay) > Math.abs((double) bx - ax);
            int a = steep ? ay : ax, b = steep ? by : bx;
            int c = steep ? ax : ay, d = steep ? bx : by;
            int last = Math.min((steep ? height : width) - 1, Math.max(a, b));
            for (int i = Math.max(0, Math.min(a, b)); i <= last; i++) {
                int j = (int) Math.floor(c + (i - (double) a) * (d - (double) c) / (b - (double) a) + .5);
                if (j < 0 || j >= (steep ? width : height))
                    continue;
                int x = steep ? j : i, y = steep ? i : j;
                instance(SOLID, 0, x, y, x + 1, y + 1, 0, 0, 0, 0, color);
            }
        } else {
            instance(TRACE, 0, ax, ay, bx, by, 0, 0, 0, 0, color);
        }
    }

    @Override
    public int drawString(String text, int x, int baseline) {
        return font.draw(atlas, text, sx, sy, px(x), py(baseline), false, false);
    }

    @Override
    public void verticalLabel(String text, int x, int baseline) {
        font.draw(atlas, text, sx, sy, px(x), py(baseline), true, false);
    }

    @Override
    public void outlinedLabel(String text, int x, int baseline) {
        font.draw(atlas, text, sx, sy, px(x), py(baseline), false, true);
    }

    @Override
    public void icon(String name, int x, int y, int size) {
        SWEKIconImages.Pixels icon = SWEKIconImages.full(name);
        if (icon != null)
            atlas.icon(icon, px(x), py(y), px(x + size) - px(x), py(y + size) - py(y));
    }

    void image(int texture, boolean mask, int x0, int y0, int x1, int y1, float u0, float v0, float u1, float v1) {
        instance(mask ? GLYPH : ICON, texture, x0, y0, x1, y1, u0, v0, u1, v1, color);
    }

    @Override
    public void radio(byte[] samples, int w, int h, LUT palette, int x0, int y0, int x1, int y1) {
        int left = px(x0), top = py(y0), right = px(x1), bottom = py(y1);
        if (Math.max(left, right) <= clipLeft || Math.min(left, right) >= clipRight
                || Math.max(top, bottom) <= clipTop || Math.min(top, bottom) >= clipBottom)
            return;
        flush();
        GL.glActiveTexture(GL.TEXTURE0 + 1);
        GL.glBindTexture(GL.TEXTURE_2D, lookup);
        if (lastLut != palette) {
            lastLut = null;
            ByteBuffer colors = palette.rgba();
            GL.glTexImage2D(GL.TEXTURE_2D, 0, GL.RGBA8, colors.remaining() / 4, 1, 0, GL.RGBA, GL.UNSIGNED_BYTE, colors);
            lastLut = palette;
        }
        int limit = GL.maxTextureSize;
        double stepX = ((double) right - left) / w, stepY = ((double) bottom - top) / h;
        for (int y = 0; y < h; y += limit) {
            int th = Math.min(limit, h - y);
            float cy0 = (float) (top + y * stepY);
            float cy1 = (float) (top + (y + th) * stepY);
            if (Math.max(cy0, cy1) <= clipTop || Math.min(cy0, cy1) >= clipBottom)
                continue;
            for (int x = 0; x < w; x += limit) {
                int tw = Math.min(limit, w - x);
                float cx0 = (float) (left + x * stepX);
                float cx1 = (float) (left + (x + tw) * stepX);
                if (Math.max(cx0, cx1) <= clipLeft || Math.min(cx0, cx1) >= clipRight)
                    continue;
                Crop crop = new Crop(samples, x, y);
                used.add(crop);
                Integer id = crops.get(crop);
                if (id == null) {
                    ByteBuffer data = scratch(tw * th);
                    for (int row = y; row < y + th; row++)
                        data.put(samples, row * w + x, tw);
                    id = texture();
                    GL.glTexImage2D(GL.TEXTURE_2D, 0, GL.R8, tw, th, 0, GL.RED, GL.UNSIGNED_BYTE, data.flip());
                    crops.put(crop, id);
                }
                instance(RADIO, id, cx0, cy0, cx1, cy1, 0, 0, 1, 1, Colors.White.argb());
            }
        }
        flush();
    }

    // Only the current revision's crops need GPU storage. Palette changes leave the scalar textures intact.
    public void releaseUnusedCrops() {
        crops.entrySet().removeIf(entry -> {
            if (used.contains(entry.getKey()))
                return false;
            GL.glDeleteTexture(entry.getValue());
            return true;
        });
        used.clear();
    }

    void releaseCrops() {
        crops.values().forEach(GL::glDeleteTexture);
        crops.clear();
        used.clear();
    }

    int cropCount() {
        return crops.size();
    }

    @Override
    public void slice(int x, int y, float[][] columns, int[] bins) {
        flush();
        int left = px(x), top = py(y);
        int start = Math.max(0, -left), end = Math.min(columns.length, width - left);
        int first = Math.max(0, -top), last = Math.min(bins.length, height - top);
        if (start >= end || first >= last)
            return;

        // Upload each contributing source column once. The two index rows map device pixels
        // to source columns and bins, leaving gaps and missing values transparent.
        IdentityHashMap<float[], Integer> indices = new IdentityHashMap<>();
        int count = 0;
        int stride = Math.max(end - start, last - first);
        ByteBuffer map = scratch(2 * stride * Float.BYTES);
        for (int i = start; i < end; i++) {
            float[] values = columns[i];
            if (values != null && !indices.containsKey(values)) {
                indices.put(values, indices.size());
                count = values.length;
            }
            map.putFloat(values == null ? -1 : indices.get(values));
        }
        if (indices.isEmpty())
            return;
        map.position(stride * Float.BYTES);
        for (int i = first; i < last; i++)
            map.putFloat(bins[i]);
        lastLut = null;
        GL.glActiveTexture(GL.TEXTURE0 + 1);
        GL.glBindTexture(GL.TEXTURE_2D, lookup);
        GL.glTexImage2D(GL.TEXTURE_2D, 0, GL.R32F, stride, 2, 0, GL.RED, GL.FLOAT, map.rewind());

        // The quantile stretch can produce negative shades. Clamp them to black and reserve -1 for gaps.
        int columnBytes = count * Short.BYTES;
        ByteBuffer data = scratch(columnBytes * indices.size());
        for (float[] values : indices.keySet()) {
            data.position(indices.get(values) * columnBytes);
            for (float value : values) {
                float shade = Float.isNaN(value) ? -1f : Math.clamp(value, 0f, 1f);
                data.putShort(Float.floatToFloat16(shade));
            }
        }
        GL.glActiveTexture(GL.TEXTURE0);
        GL.glBindTexture(GL.TEXTURE_2D, shades);
        GL.glTexImage2D(GL.TEXTURE_2D, 0, GL.R16F, count, indices.size(), 0, GL.RED, GL.HALF_FLOAT, data.rewind());
        instance(SLICE, shades, left + start, top + first, left + end, top + last, 0, 0, 1, 1, Colors.White.argb());
        flush();
    }
}
