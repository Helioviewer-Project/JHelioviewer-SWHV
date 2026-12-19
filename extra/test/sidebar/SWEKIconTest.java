package org.helioviewer.jhv.layers.swek.swing;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.thread.UiThread;

import org.lwjgl.stb.STBImageResize;

public final class SWEKIconTest {
    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        System.setProperty("java.io.tmpdir", System.getProperty("user.home"));
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        UiThread.postAndWait(() -> {
            UIGlobals.setLaf();
            SWEKLayer.SESSION.catalog();
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        SWEKIconImages.Pixels full;
        while ((full = UiThread.postAndWait(() -> SWEKIconImages.full("Flare"))) == null) {
            if (System.nanoTime() >= deadline)
                throw new AssertionError("Missing OpenGL icon");
            Thread.sleep(10);
        }

        BufferedImage source = ImageIO.read(SWEKIconTest.class.getResource("/images/EventIcons/fl_icon.png"));
        SWEKIcon[] icons = UiThread.postAndWait(() -> new SWEKIcon[]{
                new SWEKIcon("Flare", SWEKIcon.TEXT), new SWEKIcon("Flare", SWEKIcon.DESCRIPTION)});
        for (SWEKIcon icon : icons) {
            // Expected device origins for translate(.75, .5), scale, paint at (3, 2).
            check(icon, source, 1, 4, 2);
            check(icon, source, 1.25, 4, 3);
            check(icon, source, 1.5, 5, 3);
            check(icon, source, 2, 7, 4);
            check(icon, source, 1.25, 4, 3);
        }
        if (UiThread.postAndWait(() -> SWEKIconImages.full("Flare")) != full)
            throw new AssertionError("Changing Swing scale replaced the OpenGL icon");
        System.out.println("PASS Swing event icon pixels and placement at 100%, 125%, 150% and 200% and stable OpenGL pixels");
    }

    private static void check(SWEKIcon icon, BufferedImage source, double scale, int x, int y) throws Exception {
        // Decode and premultiply with Java's color model, independently of the icon loader.
        int w = source.getWidth();
        int h = source.getHeight();
        int size = (int) Math.round(icon.getIconWidth() * scale);
        ByteBuffer input = ByteBuffer.allocateDirect(4 * w * h);
        input.asIntBuffer().put(source.getRGB(0, 0, w, h, null, 0, w));
        ByteBuffer output = ByteBuffer.allocateDirect(4 * size * size);
        if (STBImageResize.stbir_resize(input, w, h, 0, output, size, size, 0, STBImageResize.STBIR_ARGB,
                STBImageResize.STBIR_TYPE_UINT8_SRGB, STBImageResize.STBIR_EDGE_CLAMP, STBImageResize.STBIR_FILTER_BOX) == null)
            throw new AssertionError("Reference resize failed");
        int[] argb = new int[size * size];
        output.asIntBuffer().get(argb);
        BufferedImage expected = new BufferedImage(size + 10, size + 10, BufferedImage.TYPE_INT_ARGB_PRE);
        expected.setRGB(x, y, size, size, argb, 0, size);

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!UiThread.postAndWait(() -> painted(icon, scale, expected))) {
            if (System.nanoTime() >= deadline)
                throw new AssertionError("Missing icon at " + size + " pixels");
            Thread.sleep(10);
        }
    }

    private static boolean painted(SWEKIcon icon, double scale, BufferedImage expected) {
        BufferedImage image = new BufferedImage(expected.getWidth(), expected.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = image.createGraphics();
        try {
            g.translate(0.75, 0.5);
            g.scale(scale, scale);
            AffineTransform transform = g.getTransform();
            icon.paintIcon(null, g, 3, 2);
            if (!transform.equals(g.getTransform()))
                throw new AssertionError("Painting changed the caller's transform");
        } finally {
            g.dispose();
        }
        int[] actual = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        if (Arrays.equals(actual, new int[actual.length])) return false;
        int[] reference = ((DataBufferInt) expected.getRaster().getDataBuffer()).getData();
        int mismatch = Arrays.mismatch(actual, reference);
        if (mismatch >= 0)
            throw new AssertionError("Wrong pixel at " + mismatch + " at scale " + scale
                    + ": expected " + Integer.toHexString(reference[mismatch]) + ", got " + Integer.toHexString(actual[mismatch]));
        return true;
    }
}
