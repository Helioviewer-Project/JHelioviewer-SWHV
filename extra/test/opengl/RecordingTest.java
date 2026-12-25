package org.helioviewer.jhv.layers;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.image.ClipSet;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageFilter;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.metadata.BasicMetaData;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.opengl.AnglePbuffer;
import org.helioviewer.jhv.source.ResolutionSet;
import org.helioviewer.jhv.source.Source;
import org.helioviewer.jhv.thread.QueueUiThread;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeListener;
import org.helioviewer.jhv.wcs.ImageGrid;

import org.json.JSONObject;

// Records a movie of gray images that decode slowly, while the scene is redrawn as when the view is dragged.
public final class RecordingTest {

    private static final int FRAMES = 6, SIZE = 2048;
    private static final int COARSE_GRAY = 20; // of the level that the display needs, unlike any at the finest level
    private static final int DECODE_MS = 30, REDRAW_MS = 5;
    private static final long START = 1_800_000_000_000L; // 2027, inside the bundled ephemerides

    private static volatile boolean lastDownloaded = true;

    private record SlowSource(ResolutionSet levels) implements Source {
        @Override public int frames() { return FRAMES; }
        @Override public String xml(int frame) { return null; }
        @Override public ResolutionSet levels(int frame) { return levels; }
        @Override public LUT lut() { return null; }
        @Override public ImageBuffer decode(int frame, int level, ImageFilter filter, @Nullable ImageProcessingSettings.FITSParameters fits,
                                            @Nullable ClipSet.Range clip) throws Exception {
            Thread.sleep(DECODE_MS);
            int size = SIZE >> level;
            byte[] pixels = new byte[size * size];
            Arrays.fill(pixels, (byte) (level == 0 ? gray(frame) : COARSE_GRAY));
            return ImageBuffer.fromBytes(size, size, pixels);
        }
        @Override public boolean displayable(int frame) { return lastDownloaded || frame < FRAMES - 1; }
        @Override public void close() {}
    }

    private static int gray(int frame) {
        return 40 * (frame + 1);
    }

    public static void main(String[] args) throws Exception {
        QueueUiThread uiThread = new QueueUiThread(); // and the thread of the GL context
        UiThread.install(uiThread);
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        Settings.setProperty("video.format", "PNG");
        AnglePbuffer renderer = new AnglePbuffer();
        DisplayController.setRenderRequestHandler(renderer::requestRender);

        Thread test = new Thread(() -> {
            try {
                check();
                System.out.println("PASS: every movie frame has its own image, movie end, hidden layers, time changes during a screenshot, and sharp screenshots, also while playing");
                System.exit(0);
            } catch (Throwable t) {
                t.printStackTrace();
                System.exit(1);
            }
        }, "Test");
        test.setDaemon(true);
        test.start();
        uiThread.run();
    }

    private static void check() throws Exception {
        Frames frames = frames(FRAMES);
        UiThread.postAndWait(() -> {
            ImageLayer layer = new ImageLayer(frames);
            Layers.add(layer);
            Layers.imageLayerLoaded(layer, true, false);
        });

        // Starts at another frame, whose image is still shown at first.
        UiThread.postAndWait(() -> Player.setFrame(3));
        awaitImage(3);
        List<Integer> movie = record("LOOP", true, () -> {});
        check(movie.equals(List.of(0, 1, 2, 3, 4, 5)), "Movie of images " + movie);
        movie = record("LOOP", false, () -> {});
        check(movie.equals(List.of(0, 1, 2, 3, 4, 5)), "Movie of images without redraws " + movie);

        lastDownloaded = false;
        movie = record("LOOP", true, () -> {});
        check(movie.equals(List.of(0, 1, 2, 3, 4, 4)), "Movie without its last image: " + movie);
        lastDownloaded = true;

        // The movie still ends when its range is cut before its last image is there.
        TimeListener.Change cut = milli -> {
            if (ExportMovie.isRecording() && milli == frames.timeAt(1).milli)
                UiThread.post(() -> Player.setPlaybackRange(0, 0));
        };
        UiThread.postAndWait(() -> {
            Player.setPlaybackRange(0, 1);
            Player.addTimeListener(cut);
        });
        movie = record("LOOP", true, () -> {});
        check(movie.equals(List.of(0, 1)), "Movie with a cut range " + movie);
        UiThread.postAndWait(() -> {
            Player.removeTimeListener(cut);
            Player.setPlaybackRange(0, FRAMES - 1);
        });

        // So does the movie of a single image when a layer with more images becomes the master before it is recorded.
        ImageLayer several = UiThread.postAndWait(Layers::getActiveImageLayer);
        ImageLayer single = new ImageLayer(frames(1));
        UiThread.postAndWait(() -> {
            Layers.add(single);
            Layers.imageLayerLoaded(single, true, false);
            single.setVisible(-1); // it would blend with the other layer
        });
        movie = record("LOOP", true, () -> Layers.setActiveImageLayer(several));
        check(movie.equals(List.of(0)), "Movie of a single image " + movie);
        UiThread.postAndWait(() -> Layers.remove(single));

        // The image of a hidden layer may still arrive between a time step and its drawing.
        UiThread.postAndWait(() -> Player.setFrame(0));
        awaitImage(0);
        movie = record("LOOP", false, () -> {
            DisplayController.render(); // delivers the cached image
            Layers.getActiveImageLayer().setVisible(-1);
            Player.setFrame(0);
        });
        check(movie.equals(List.of(-1, -1, -1, -1, -1, -1)), "Movie of a hidden layer " + movie);
        UiThread.postAndWait(() -> Layers.getActiveImageLayer().setVisible(0));

        // A screenshot has the finest level, also when the coarser image of the display is drawn again meanwhile.
        UiThread.postAndWait(() -> Player.setFrame(2));
        awaitImage(2);
        check(UiThread.postAndWait(() -> Layers.getActiveImageLayer().getImageData().imageBuffer().width) == SIZE / 2, "The display needs the finest level");
        List<Integer> screenshot = record("SHOT", true, () -> {});
        check(screenshot.equals(List.of(2)), "Screenshot of the displayed image " + screenshot);

        // A layer may finish loading, and set its time, before the screenshot is taken.
        UiThread.postAndWait(() -> Player.setFrame(0));
        screenshot = record("SHOT", true, () -> Player.setFrame(2));
        check(screenshot.equals(List.of(2)), "Screenshot of image " + screenshot);
        JHVTime time = UiThread.postAndWait(Player::getTime);
        check(time.equals(frames.timeAt(2)), "The screenshot dropped the new time");

        // Playback faster than the decoding must wait for the screenshot, else it replaces the decode every time.
        int[] steps = {0};
        TimeListener.Change listener = milli -> {
            if (ExportMovie.isRecording())
                steps[0]++;
        };
        UiThread.postAndWait(() -> Player.addTimeListener(listener));
        screenshot = record("SHOT", true, () -> {
            Player.setDesiredRelativeSpeed(100);
            Player.play();
            Player.setFrame(4); // still to be decoded
            steps[0] = 0;
        });
        check(screenshot.equals(List.of(4)), "Screenshot while playing of image " + screenshot);
        check(steps[0] == 0, "Playback went on for " + steps[0] + " steps before the screenshot");
    }

    private static void awaitImage(int frame) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!UiThread.postAndWait(() -> {
            ImageData data = Layers.getActiveImageLayer().getImageData();
            return data != null && data.frame().index() == frame;
        })) {
            check(System.nanoTime() < end, "No image " + frame);
            Thread.sleep(REDRAW_MS);
        }
    }

    // Returns the index of the image in each recorded frame, -1 for none. Playback is left paused, with no image cached.
    private static List<Integer> record(String mode, boolean redraw, Runnable started) throws Exception {
        CompletableFuture<String> output = new CompletableFuture<>();
        UiThread.postAndWait(() -> {
            ExportMovie.start((success, message, file) -> {
                if (success)
                    output.complete(file);
                else
                    output.completeExceptionally(new AssertionError(message));
            }, new JSONObject().put("mode", mode).put("size", "ORIGINAL"));
            started.run();
        });
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!output.isDone()) {
            check(System.nanoTime() < end, mode + " recording did not end");
            if (redraw)
                UiThread.postAndWait(() -> DisplayController.display());
            Thread.sleep(REDRAW_MS);
        }
        UiThread.postAndWait(() -> {
            Player.pause();
            Layers.getActiveImageLayer().frames().clearCache();
        });

        List<Integer> images = new ArrayList<>();
        while (true) {
            Path file = Path.of(String.format(output.get(), images.size() + 1));
            if (!Files.exists(file))
                return images;
            int gray = ImageIO.read(file.toFile()).getRGB(520, 520) & 0xff; // beside the axes of the grid
            images.add(Math.round(gray / 40f) - 1);
            check(Math.abs(gray - gray(images.getLast())) <= 2, "Gray level " + gray);
        }
    }

    private static Frames frames(int count) throws Exception {
        Constructor<ResolutionSet> constructor = ResolutionSet.class.getDeclaredConstructor(ImageGrid[].class, int.class);
        constructor.setAccessible(true);
        ResolutionSet levels = constructor.newInstance(new ImageGrid[]{new ImageGrid(0, SIZE, SIZE), new ImageGrid(1, SIZE / 2, SIZE / 2)}, 2);
        Method complete = ResolutionSet.class.getDeclaredMethod("setCompleteLevels", int.class);
        complete.setAccessible(true);
        complete.invoke(levels, 2);

        Source source = new SlowSource(levels);
        BasicMetaData metaData = new BasicMetaData(SIZE, SIZE, "Recording test");
        List<Frames.Frame> list = new ArrayList<>();
        for (int i = 0; i < count; i++)
            list.add(new Frames.Frame(new JHVTime(START + i * 60_000L), metaData, Frames.EMPTY_METAXML, source, i));
        return new Frames(list);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }
}
