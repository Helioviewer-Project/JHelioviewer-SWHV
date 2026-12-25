package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;
import java.util.HashMap;

import org.helioviewer.jhv.layers.swek.SWEKIconImages;

import org.lwjgl.stb.STBImageResize;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_GlyphSlot;

final class ChartAtlas {
    private record Glyph(ChartFont font, int id, int w, int h, int phase, boolean vertical, boolean outline) {}
    private record Icon(SWEKIconImages.Pixels pixels, int width, int height) {}
    private record Region(int x, int y, int width, int height, int left, int top) {}

    private final GLChart chart;
    private final Page<Glyph> glyphs = new Page<>(2048, true);
    private final Page<Icon> icons = new Page<>(512, false);

    ChartAtlas(GLChart _chart) {
        chart = _chart;
    }

    void delete() {
        glyphs.delete();
        icons.delete();
    }

    void glyph(ChartFont font, int id, int w, int h, int phase, boolean vertical, boolean outline, int px, int py) {
        Glyph key = new Glyph(font, id, w, h, phase, vertical, outline);
        Region region = glyphs.regions.get(key);
        if (region == null) {
            FT_GlyphSlot slot = font.rasterize(id, w, h, phase, outline);
            FT_Bitmap bitmap = slot.bitmap();
            int width = vertical ? bitmap.rows() : bitmap.width();
            int height = vertical ? bitmap.width() : bitmap.rows();
            if (width == 0 || height == 0) {
                glyphs.regions.put(key, new Region(0, 0, 0, 0, 0, 0));
                return;
            }
            int pitch = bitmap.pitch();
            ByteBuffer mask = bitmap.buffer(pitch * bitmap.rows());
            if (vertical || pitch != width) {
                ByteBuffer packed = chart.scratch(width * height);
                for (int row = 0; row < height; row++) {
                    for (int col = 0; col < width; col++)
                        packed.put(mask.get(vertical ? col * pitch + height - 1 - row : row * pitch + col));
                }
                mask = packed.flip();
            }
            int left = vertical ? -slot.bitmap_top() : slot.bitmap_left();
            int top = vertical ? -slot.bitmap_left() - height : -slot.bitmap_top();
            region = glyphs.add(key, width, height, left, top, mask);
        }
        if (region.width != 0)
            glyphs.draw(region, px + region.left, py + region.top, region.width, region.height);
    }

    void icon(SWEKIconImages.Pixels icon, int px, int py, int width, int height) {
        if (width <= 0 || height <= 0)
            return;
        int w = Math.min(width, icons.size), h = Math.min(height, icons.size);
        Icon key = new Icon(icon, w, h);
        Region region = icons.regions.get(key);
        if (region == null) {
            // Box-filter the premultiplied icon once per device size, including on headless hosts.
            int bytes = icon.rgba().length;
            ByteBuffer storage = chart.scratch(bytes + 4 * w * h);
            ByteBuffer input = storage.slice(0, bytes).put(icon.rgba()).flip();
            ByteBuffer output = storage.slice(bytes, 4 * w * h);
            if (STBImageResize.stbir_resize(input, icon.width(), icon.height(), 0, output, w, h, 0,
                    STBImageResize.STBIR_RGBA_PM, STBImageResize.STBIR_TYPE_UINT8,
                    STBImageResize.STBIR_EDGE_CLAMP, STBImageResize.STBIR_FILTER_BOX) == null)
                throw new GLException("Cannot resize timeline icon");
            region = icons.add(key, w, h, 0, 0, output);
        }
        icons.draw(region, px, py, width, height);
    }

    // Allocate on first upload. Filling one page leaves the other page's entries intact.
    private final class Page<K> {
        private final HashMap<K, Region> regions = new HashMap<>();
        private final int size;
        private final boolean mask;
        private int texture;
        private int x;
        private int y;
        private int rowHeight;

        private Page(int limit, boolean _mask) {
            size = Math.min(limit, GL.maxTextureSize);
            mask = _mask;
        }

        private void delete() {
            GL.glDeleteTexture(texture);
            texture = 0;
            regions.clear();
            x = y = rowHeight = 0;
        }

        private Region add(K key, int w, int h, int left, int top, ByteBuffer data) {
            if (x + w > size) {
                x = 0;
                y += rowHeight;
                rowHeight = 0;
            }
            if (y + h > size) {
                chart.flush();
                regions.clear();
                x = y = rowHeight = 0;
            }
            int format = mask ? GL.RED : GL.RGBA;
            if (texture == 0) {
                texture = GLChart.texture();
                int internal = mask ? GL.R8 : GL.RGBA8;
                GL.glTexImage2D(GL.TEXTURE_2D, 0, internal, size, size, 0, format, GL.UNSIGNED_BYTE, null);
            } else {
                GL.glActiveTexture(GL.TEXTURE0);
                GL.glBindTexture(GL.TEXTURE_2D, texture);
            }
            GL.glTexSubImage2D(GL.TEXTURE_2D, 0, x, y, w, h, format, GL.UNSIGNED_BYTE, data);
            Region region = new Region(x, y, w, h, left, top);
            regions.put(key, region);
            x += w;
            rowHeight = Math.max(rowHeight, h);
            return region;
        }

        private void draw(Region r, int px, int py, int width, int height) {
            chart.image(texture, mask, px, py, px + width, py + height, r.x / (float) size, r.y / (float) size,
                    (r.x + r.width) / (float) size, (r.y + r.height) / (float) size);
        }
    }
}
