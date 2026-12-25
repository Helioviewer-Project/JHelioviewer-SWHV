package org.helioviewer.jhv.opengl;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.timelines.ChartGraphics;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;
import org.lwjgl.util.freetype.FT_Vector;
import org.lwjgl.util.freetype.FreeType;
import org.lwjgl.util.harfbuzz.HarfBuzz;
import org.lwjgl.util.harfbuzz.hb_glyph_info_t;
import org.lwjgl.util.harfbuzz.hb_glyph_position_t;

// Each chart owns its mutable FreeType faces and HarfBuzz buffers.
final class ChartFont {
    static {
        // LWJGL ships HarfBuzz in the FreeType native library.
        Configuration.HARFBUZZ_LIBRARY_NAME.set("freetype");
    }

    private static final long LANGUAGE = HarfBuzz.hb_language_from_string("en");

    private ByteBuffer data;
    private FT_Face face;
    private long library;
    private long font;
    private long buffer;
    private final int size;
    private final double scale;
    final int ascent;
    final int descent;

    private ByteBuffer input;
    private String previous;
    private hb_glyph_info_t.Buffer glyphs;
    private hb_glyph_position_t.Buffer positions;
    private int width;

    ChartFont(ChartGraphics.TextStyle style) {
        String name = switch (style) {
            case REGULAR -> "DejaVuSansCondensed.ttf";
            case BOLD -> "DejaVuSansCondensed-Bold.ttf";
            case ICONS -> "materialdesignicons-webfont.ttf";
        };
        size = style == ChartGraphics.TextStyle.ICONS ? 14 : 11;
        byte[] bytes;
        try (InputStream stream = FileUtils.getResource("/fonts/" + name)) {
            bytes = stream.readAllBytes();
        } catch (IOException e) {
            throw new GLException("Cannot load " + name, e);
        }
        data = MemoryUtil.memAlloc(bytes.length).put(bytes).flip();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer out = stack.mallocPointer(1);
            check(FreeType.FT_Init_FreeType(out));
            library = out.get(0);
            check(FreeType.FT_New_Memory_Face(library, data, 0, out));
            face = FT_Face.create(out.get(0));
            scale = (double) size / face.units_per_EM();
            ascent = (int) Math.round(face.ascender() * scale);
            descent = (int) Math.round(-face.descender() * scale);

            // Shape in design units so device scale and hinting cannot change layout.
            long hbFace = HarfBuzz.hb_ft_face_create_referenced(face.address());
            try {
                font = HarfBuzz.hb_font_create(hbFace);
            } finally {
                HarfBuzz.hb_face_destroy(hbFace);
            }
            buffer = HarfBuzz.hb_buffer_create();
        } catch (RuntimeException | Error failure) {
            dispose();
            throw failure;
        }
    }

    void dispose() {
        if (buffer != 0) {
            HarfBuzz.hb_buffer_destroy(buffer);
            buffer = 0;
        }
        if (font != 0) {
            HarfBuzz.hb_font_destroy(font);
            font = 0;
        }
        if (library != 0) {
            FreeType.FT_Done_FreeType(library);
            library = 0;
        }
        face = null;
        previous = null;
        glyphs = null;
        positions = null;
        MemoryUtil.memFree(data);
        data = null;
        MemoryUtil.memFree(input);
        input = null;
    }

    private static void check(int error) {
        if (error != 0)
            throw new GLException("FreeType error " + error);
    }

    int shape(String text) {
        if (text.isEmpty())
            return 0;
        if (text.equals(previous))
            return width;

        // Labels can come from external data. Keep UTF-16 off the fixed-size LWJGL stack.
        int bytes = text.length() * Character.BYTES;
        if (input == null || input.capacity() < bytes)
            input = MemoryUtil.memRealloc(input, Math.max(256, bytes));
        input.clear().limit(bytes);
        MemoryUtil.memUTF16(text, false, input);
        previous = null;
        HarfBuzz.hb_buffer_clear_contents(buffer);
        HarfBuzz.hb_buffer_add_utf16(buffer, input, 0, -1);
        HarfBuzz.hb_buffer_set_language(buffer, LANGUAGE);
        HarfBuzz.hb_buffer_guess_segment_properties(buffer);
        HarfBuzz.hb_shape(font, buffer, null);
        if (!HarfBuzz.hb_buffer_allocation_successful(buffer))
            throw new GLException("Cannot allocate timeline glyph buffer");
        glyphs = HarfBuzz.hb_buffer_get_glyph_infos(buffer);
        positions = HarfBuzz.hb_buffer_get_glyph_positions(buffer);
        long advance = 0;
        for (int i = 0; i < positions.remaining(); i++)
            advance += positions.get(i).x_advance();
        width = (int) Math.round(advance * scale);
        previous = text;
        return width;
    }

    int draw(ChartAtlas atlas, String text, double sx, double sy, int x, int y, boolean vertical, boolean outline) {
        if (text.isEmpty())
            return 0;
        int advance = shape(text);
        double along = vertical ? sy : sx;
        double across = vertical ? sx : sy;
        // Cache sizes in quarter pixels so small viewport rounding changes can reuse glyphs.
        int w = Math.max(4, (int) Math.round(size * along * 4));
        int h = Math.max(4, (int) Math.round(size * across * 4));
        long pen = 0;
        for (int i = 0; i < glyphs.remaining(); i++) {
            hb_glyph_position_t pos = positions.get(i);
            // Quantize only the glyph origin, never the accumulated advance.
            int quarter = (int) Math.round((pen + pos.x_offset()) * scale * along * 4);
            int dy = (int) Math.round(pos.y_offset() * scale * across);
            int px = vertical ? x - dy : x + (quarter >> 2);
            int py = vertical ? y - (quarter >> 2) : y - dy;
            atlas.glyph(this, glyphs.get(i).codepoint(), w, h, quarter & 3, vertical, outline, px, py);
            pen += pos.x_advance();
        }
        return advance;
    }

    FT_GlyphSlot rasterize(int id, int w, int h, int phase, boolean outline) {
        // At 72 dpi one point is one pixel. FreeType uses 26.6 fixed point.
        check(FreeType.FT_Set_Char_Size(face, w * 16L, h * 16L, 72, 72));
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FreeType.FT_Set_Transform(face, null, FT_Vector.malloc(stack).x(phase * 16).y(0));
        }
        check(FreeType.FT_Load_Glyph(face, id, FreeType.FT_LOAD_TARGET_LIGHT));
        FT_GlyphSlot slot = face.glyph();
        if (outline) {
            // The speed label's normal fill is drawn over this one-pixel halo.
            long rx = Math.round(16.0 * w / size);
            long ry = Math.round(16.0 * h / size);
            check(FreeType.FT_Outline_EmboldenXY(slot.outline(), 2 * rx, 2 * ry));
            FreeType.FT_Outline_Translate(slot.outline(), -rx, -ry);
        }
        check(FreeType.FT_Render_Glyph(slot, FreeType.FT_RENDER_MODE_NORMAL));
        return slot;
    }
}
