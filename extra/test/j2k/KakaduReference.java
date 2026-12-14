package org.helioviewer.jhv.source;

import java.nio.file.Path;

import org.helioviewer.jhv.wcs.ImageGrid;

import kdu_jni.Jp2_family_src;
import kdu_jni.Jpx_input_box;
import kdu_jni.Jpx_source;
import kdu_jni.Kdu_codestream;
import kdu_jni.Kdu_compositor_buf;
import kdu_jni.Kdu_dims;
import kdu_jni.Kdu_global;
import kdu_jni.Kdu_quality_limiter;
import kdu_jni.Kdu_region_compositor;

// Compiled only for the optional independent pixel and geometry check.
public final class KakaduReference {
    private static final int TOLERANCE = Integer.getInteger("j2k.tolerance", 8);

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static boolean near(byte[] actual, byte[] expected) {
        if (actual.length != expected.length) return false;
        for (int i = 0; i < actual.length; i++)
            if (Math.abs((actual[i] & 0xff) - (expected[i] & 0xff)) > TOLERANCE) return false;
        return true;
    }

    private record Reference(int width, int height, byte[] pixels) {}

    // One component of the codestream for one-byte frames, the rendered layer otherwise.
    private static Reference reference(Path path, int frame, J2KNative.Frame info, int level, int access) throws Exception {
        Jp2_family_src family = new Jp2_family_src();
        Jpx_source file = new Jpx_source();
        Kdu_region_compositor compositor = null;
        Kdu_quality_limiter limiter = new Kdu_quality_limiter(1f / 256);
        Kdu_dims dims = new Kdu_dims();
        Kdu_dims empty = new Kdu_dims();
        Kdu_dims changed = new Kdu_dims();
        Kdu_codestream stream = new Kdu_codestream();
        Jpx_input_box input = null;
        try {
            family.Open(path.toString());
            check(file.Open(family, false) > 0, "reference JPX open failed");
            input = file.Access_codestream(Math.toIntExact(info.stream())).Open_stream();
            stream.Create(input);
            stream.Get_dims(0, dims, true);
            int fullX = dims.Access_pos().Get_x(), fullY = dims.Access_pos().Get_y();
            stream.Apply_input_restrictions(0, 0, level, 0, null, Kdu_global.KDU_WANT_OUTPUT_COMPONENTS);
            stream.Get_dims(0, dims, true);
            ImageGrid grid = info.levels()[level];
            check(grid.firstX() == dims.Access_pos().Get_x() * grid.step() - fullX + .5
                    && grid.firstY() == dims.Access_pos().Get_y() * grid.step() - fullY + .5
                    && grid.width() == dims.Access_size().Get_x() && grid.height() == dims.Access_size().Get_y(),
                    "decoder grid differs from Kakadu: " + path + " frame " + frame + " level " + level);
            stream.Destroy();
            compositor = new Kdu_region_compositor(file);
            compositor.Set_quality_limiting(limiter, -1, -1);
            boolean gray = info.channels() == 1;
            if (gray)
                compositor.Add_primitive_ilayer(Math.toIntExact(info.stream()), new int[]{0}, access, empty, empty);
            else
                compositor.Add_ilayer(frame, empty, empty);
            compositor.Set_scale(false, false, false, 1f / (1 << level));
            check(compositor.Get_total_composition_dims(dims), "reference level failed");
            compositor.Set_buffer_surface(dims);
            Kdu_compositor_buf buffer = compositor.Get_composition_buffer(changed, true);
            while (!compositor.Is_processing_complete())
                check(compositor.Process(1_000_000, changed), "reference decoding failed");
            int width = dims.Access_size().Get_x(), height = dims.Access_size().Get_y();
            int[] words = new int[width * height];
            check(buffer.Get_region(dims, words), "reference pixels unavailable");
            byte[] out = new byte[words.length * info.channels()];
            for (int i = 0; i < words.length; i++) {
                if (gray) {
                    out[i] = (byte) words[i];
                } else {
                    out[4 * i] = (byte) (words[i] >>> 16);
                    out[4 * i + 1] = (byte) (words[i] >>> 8);
                    out[4 * i + 2] = (byte) words[i];
                    out[4 * i + 3] = (byte) (words[i] >>> 24);
                }
            }
            return new Reference(width, height, out);
        } finally {
            if (compositor != null) compositor.Native_destroy();
            if (stream.Exists()) stream.Destroy();
            if (input != null) input.Native_destroy();
            limiter.Native_destroy();
            changed.Native_destroy();
            empty.Native_destroy();
            dims.Native_destroy();
            file.Native_destroy();
            family.Native_destroy();
        }
    }

    private static void compare(Path path, J2KNative source, int access) throws Exception {
        int frames = source.frames();
        for (int frame = 0; frame < frames; frame++) {
            source.xml(frame);
            source.palette(frame);
            J2KNative.Frame info = source.frame(frame);
            int levels = info.levels().length;
            check(levels > 0 && info.ready() == levels, "local frame not ready");
            for (int level = 0; level < levels; level++) {
                Reference expected = reference(path, frame, info, level, access);
                String where = path + " frame " + frame + " level " + level;
                check(info.levels()[level].width() == expected.width() && info.levels()[level].height() == expected.height(),
                        "geometry differs from Kakadu's compositor: " + where);
                check(near(J2KNativeTest.pixels(source, frame, level), expected.pixels()),
                        "pixels differ from Kakadu's compositor: " + where);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Path reference = Path.of(args[0]);
        if (System.getProperty("os.name").startsWith("Windows"))
            System.load(reference.resolve("kdu_v7AR.dll").toString());
        System.load(reference.resolve(System.mapLibraryName("kdu_jni")).toString());
        System.load(Path.of(args[1]).resolve(System.mapLibraryName("jhvj2k_opj")).toString());
        for (int i = 2; i < args.length; i++) {
            Path path = Path.of(args[i]);
            try (J2KNative source = new J2KNative(path)) {
                int access = path.getFileName().toString().equals("sycc.jp2")
                        ? Kdu_global.KDU_WANT_OUTPUT_COMPONENTS : Kdu_global.KDU_WANT_CODESTREAM_COMPONENTS;
                compare(path, source, access);
            }
            System.out.println("Kakadu reference matched " + path);
        }
    }
}
