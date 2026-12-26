package org.helioviewer.jhv.opengl;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.TimeZone;

import javax.imageio.ImageIO;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.base.BufferUtils;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.display.MapMode;
import org.helioviewer.jhv.display.MapScale;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.GridLayer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;

public final class GridRenderingTest {
    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        if (args.length > 1)
            throw new IllegalArgumentException("usage: GridRenderingTest [output-directory]");
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Locale.setDefault(Locale.US);
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        Position viewpoint = Sun.getEarth(new JHVTime("2026-01-15T12:00:00"));
        DisplayController.setRenderRequestHandler(_ -> {});
        DisplayController.setViewpointUpdate(_ -> viewpoint, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
        AngleRenderer renderer = AngleRenderer.pbuffer(1024, 1024);
        try {
            GridLayer grid = new GridLayer(null);
            Layers.add(grid);
            // The same logical canvas at 1x and 2x separates HiDPI from size effects.
            // The comparison of ANGLE versions saves the images of more sizes.
            int[][] sizes = args.length == 1
                    ? new int[][]{{128, 128}, {256, 192}, {192, 384}, {512, 128}, {512, 512}}
                    : new int[][]{{128, 128}, {512, 128}, {192, 384}};
            for (int[] size : sizes) {
                for (int scale : new int[]{1, 2}) {
                    int width = size[0] * scale;
                    int height = size[1] * scale;
                    Display.pixelScale[0] = scale;
                    Display.pixelScale[1] = scale;
                    GLRenderer.reshape(width, height);
                    for (MapMode mode : MapMode.values()) {
                        Display.setMapMode(mode);
                        for (boolean labels : new boolean[]{false, true}) {
                            grid.setLabelAlpha(labels ? 1 : 0);
                            renderer.render(viewpoint, false);
                            ByteBuffer pixels = BufferUtils.newByteBuffer(width * height * 4);
                            GL.glReadPixels(0, 0, width, height, GL.RGBA, GL.UNSIGNED_BYTE, pixels);
                            GLException.checkErrors("GridRenderingTest " + mode);
                            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                            int colored = 0;
                            for (int y = 0; y < height; y++) {
                                for (int x = 0; x < width; x++) {
                                    int offset = 4 * (y * width + x);
                                    int r = pixels.get(offset) & 255;
                                    int g = pixels.get(offset + 1) & 255;
                                    int b = pixels.get(offset + 2) & 255;
                                    if (g > r + 10 && g > b + 10)
                                        colored++;
                                    image.setRGB(x, height - 1 - y, (r << 16) | (g << 8) | b);
                                }
                            }
                            if (colored == 0)
                                throw new AssertionError("No green grid pixels: " + mode + " " + width + "x" + height);
                            if (args.length == 1) {
                                Path directory = Path.of(args[0]);
                                Files.createDirectories(directory);
                                String name = mode + "-" + size[0] + "x" + size[1] + "-" + scale + "x-" + (labels ? "labels" : "lines");
                                if (!ImageIO.write(image, "png", directory.resolve(name + ".png").toFile()))
                                    throw new AssertionError("PNG writer unavailable");
                            }
                        }
                    }
                }
            }
            checkFixedExports(grid, renderer, viewpoint);
            checkRadialWarpCache(grid, viewpoint);
        } finally {
            renderer.destroy();
        }
        System.out.println("GridRenderingTest passed");
    }

    private static void checkFixedExports(GridLayer grid, AngleRenderer renderer, Position viewpoint) {
        GLGrab grab = new GLGrab(1024, 1024);
        ByteBuffer normal = ByteBuffer.allocate(3 * grab.w * grab.h);
        ByteBuffer retina = ByteBuffer.allocate(normal.capacity());
        try {
            for (MapMode mode : MapMode.values()) {
                Display.setMapMode(mode);
                Display.pixelScale[0] = Display.pixelScale[1] = 1;
                GLRenderer.reshape(640, 360);
                grid.setLabelAlpha(1);
                renderer.render(viewpoint, false);
                grab.renderFrame(normal);
                Display.pixelScale[0] = Display.pixelScale[1] = 2;
                GLRenderer.reshape(800, 600);
                grab.renderFrame(retina);
                if (!normal.equals(retina))
                    throw new AssertionError("Fixed-size grid text changed with monitor DPI: " + mode);
                grid.setLabelAlpha(0);
                grab.renderFrame(retina);
                if (normal.equals(retina))
                    throw new AssertionError("Grid export lacked labels: " + mode);
            }
        } finally {
            grab.dispose();
        }
    }

    private static void checkRadialWarpCache(GridLayer grid, Position viewpoint) {
        int size = 256;
        Display.setMapMode(MapMode.RadialWarp);
        Display.pixelScale[0] = Display.pixelScale[1] = 1;
        GLRenderer.reshape(size, size);
        Viewport vp = Display.getViewport(0);
        GL.glViewport(0, 0, size, size);
        grid.setLabelAlpha(0);

        int originalLonStep = (int) grid.getLonStep();
        double originalAlpha = grid.getGridAlpha();
        try {
            ByteBuffer initial = renderRadialWarp(grid, viewpoint, vp, MapScale.boxCoxRadial(32, 0.5), size);
            ByteBuffer afterLambda = renderRadialWarp(grid, viewpoint, vp, MapScale.boxCoxRadial(32, -0.5), size);
            if (initial.equals(afterLambda))
                throw new AssertionError("RadialWarpGrid cache ignored warp lambda change");

            ByteBuffer afterRadius = renderRadialWarp(grid, viewpoint, vp, MapScale.boxCoxRadial(10, -0.5), size);
            if (afterLambda.equals(afterRadius))
                throw new AssertionError("RadialWarpGrid cache ignored radial size change");

            grid.setLonStep(45);
            ByteBuffer afterSpokes = renderRadialWarp(grid, viewpoint, vp, MapScale.boxCoxRadial(10, -0.5), size);
            if (afterRadius.equals(afterSpokes))
                throw new AssertionError("RadialWarpGrid cache ignored spoke step change");

            grid.setGridAlpha(0.5);
            ByteBuffer afterColor = renderRadialWarp(grid, viewpoint, vp, MapScale.boxCoxRadial(10, -0.5), size);
            if (afterSpokes.equals(afterColor))
                throw new AssertionError("RadialWarpGrid cache ignored grid color change");

            grid.dispose();
            grid.init();
            ByteBuffer afterRecover = renderRadialWarp(grid, viewpoint, vp, MapScale.boxCoxRadial(10, -0.5), size);
            if (!afterColor.equals(afterRecover))
                throw new AssertionError("RadialWarpGrid did not rebuild after dispose/init");
        } finally {
            grid.setLonStep(originalLonStep);
            grid.setGridAlpha(originalAlpha);
        }
    }

    private static ByteBuffer renderRadialWarp(GridLayer grid, Position viewpoint, Viewport vp, MapScale scale, int size) {
        MapView mv = MapView.create(Display.getCamera(), viewpoint, MapMode.RadialWarp, GridType.Viewpoint, new MapScale[]{scale});
        GL.glClearColor(0, 0, 0, 0);
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
        Transform.ortho2D(vp.aspect, mv.cameraWidth(vp), mv.cameraTranslationX(), mv.cameraTranslationY());
        GLSLScreenShader.setView(mv, vp);
        grid.renderScale(mv, vp);
        ByteBuffer pixels = BufferUtils.newByteBuffer(size * size * 4);
        GL.glReadPixels(0, 0, size, size, GL.RGBA, GL.UNSIGNED_BYTE, pixels);
        GLException.checkErrors("GridRenderingTest.radialWarpCache");
        return pixels;
    }
}
