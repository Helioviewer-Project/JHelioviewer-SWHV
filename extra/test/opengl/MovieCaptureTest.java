package org.helioviewer.jhv.movie;

import java.awt.Color;
import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.opengl.GLGrab;
import org.helioviewer.jhv.opengl.GLRenderer;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.chart.TimelineChart;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawController;

public final class MovieCaptureTest {
    // Deliberately leave both rows and frame offsets unaligned.
    private static final int WIDTH = 321, SCENE = 160, GRAPH = 123, HEIGHT = SCENE + GRAPH;
    private static final long START = 1_700_000_000_000L;

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        if (ExportMovie.graphRows(1024, 1024, 675, 1600, 225) != 144
                || ExportMovie.graphRows(1920, 1080, 400, 1000, 600) != 648
                || ExportMovie.graphRows(800, 800, 600, 800, 200) != 200
                || ExportMovie.graphRows(800, 100, 0, 800, 200) != 99)
            throw new AssertionError("Capture lost timeline aspect ratio or scene split");
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        AngleRenderer renderer = AngleRenderer.pbuffer(WIDTH, HEIGHT);
        try {
            GLRenderer.reshape(WIDTH, HEIGHT);
            GLRenderer.display(Sun.StartEarth, true);
            checkFrames();
            checkEncoder();
        } finally {
            renderer.destroy();
        }
        System.out.println("PASS: combined RGB recording, cached graph, frame offsets, discard and PNG export");
    }

    private static void checkEncoder() throws Exception {
        ExportWriter writer = new ExportWriter(ExportFormat.PNG, WIDTH, HEIGHT, 30);
        try (Arena frame = Arena.ofConfined()) {
            writer.mapFrame(frame).put((byte) 255).put((byte) 0).put((byte) 0);
        }
        Path image = Path.of(writer.encode().replace("%04d", "0001"));
        if (ImageIO.read(image.toFile()).getRGB(0, 0) != Color.RED.getRGB())
            throw new AssertionError("FFmpeg did not encode the recorded pixel");
    }

    private static void checkFrames() throws Exception {
        TimelineChart chart = new TimelineChart(new ChartGraphics.Theme(Color.GRAY.getRGB(), Color.BLUE.getRGB(),
                Color.DARK_GRAY.getRGB(), Color.WHITE.getRGB(), Color.WHITE.getRGB(), Color.BLUE.getRGB(), Color.MAGENTA.getRGB()), () -> {});
        DrawController.setSelectedInterval(START, START + 3600000);
        chart.resize(WIDTH, GRAPH, WIDTH, GRAPH);
        GLGrab scene = new GLGrab(WIDTH, SCENE, 1);
        GLGrab graph = new GLGrab(WIDTH, GRAPH, 1, 0);
        GLGrab combined = new GLGrab(WIDTH, HEIGHT, 1, SCENE);
        ExportWriter writer = new ExportWriter(ExportFormat.PNG, WIDTH, HEIGHT, 30);
        Path dump;
        try {
            ByteBuffer sun = ByteBuffer.allocate(WIDTH * SCENE * 3);
            ByteBuffer plot = ByteBuffer.allocate(WIDTH * GRAPH * 3);
            scene.renderFrame(sun);
            ByteBuffer expected = ByteBuffer.allocate(WIDTH * HEIGHT * 3 * 2);
            for (int i = 1; i <= 2; i++) {
                DrawController.timeChanged(START + i * 1200000);
                graph.renderFrame(plot, chart);
                expected.put(sun.rewind()).put(plot);
                try (Arena frame = Arena.ofConfined()) {
                    combined.renderFrame(writer.mapFrame(frame), chart);
                }
            }
            try (Stream<Path> files = Files.list(Directories.exportCacheDir.toPath())) {
                dump = files.filter(path -> path.getFileName().toString().startsWith("dump")).findFirst().orElseThrow();
            }
            if (!Arrays.equals(expected.array(), Files.readAllBytes(dump)))
                throw new AssertionError("Combined recording differs from the individual scene and graph captures");
        } finally {
            writer.discard();
            combined.dispose();
            graph.dispose();
            scene.dispose();
        }
        if (Files.exists(dump))
            throw new AssertionError("Discard left a mapped recording on disk");
    }
}
