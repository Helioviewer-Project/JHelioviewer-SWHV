package org.helioviewer.jhv.movie;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Commands;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.image.nio.MappedImageFactory;
import org.helioviewer.jhv.opengl.GLGrab;
import org.helioviewer.jhv.thread.AppThread;
import org.helioviewer.jhv.timelines.chart.TimelineChart;
import org.helioviewer.jhv.timelines.draw.DrawController;

import org.json.JSONObject;

public final class ExportMovie {

    public interface StatusListener {
        void recordingStatusChanged();
    }

    private static final int MACROBLOCK = 8;
    private static final ExecutorService encodeExecutor = AppThread.createIdleExecutor("JHV-EncodeMovie", 1);
    private static final ArrayList<StatusListener> statusListeners = new ArrayList<>();

    private static @Nullable RecordingSession recordingSession;
    private static @Nullable TimelineChart timeline;
    private static boolean mainCanvasVisible = true;

    public static void start(Commands.Completion completion, @Nullable JSONObject input) {
        if (isRecording()) {
            completion.finished(false, "Recording already in progress.", null);
            return;
        }

        try {
            if (input != null) {
                ViewState.applyRecording(input);
                ViewState.applyPlayback(input);
            }

            ViewState.PlaybackData playbackData = ViewState.playbackData();
            int fps = playbackData.speedUnit().isRelative() ? playbackData.speed() : Player.FPS_ABSOLUTE;
            recordingSession = new RecordingSession(completion, ViewState.recordingData(), fps);
            notifyStatusChanged();
            recordingSession.start();
        } catch (Exception e) {
            Log.error(e);
            RecordingSession failedSession = recordingSession;
            recordingSession = null;
            if (failedSession != null)
                failedSession.disposeGrabber();
            notifyStatusChanged();
            String message = e.getMessage() == null || e.getMessage().isBlank() ? "Recording failed." : e.getMessage();
            completion.finished(false, message, null);
        }
    }

    public static void shallStop() {
        if (recordingSession != null)
            recordingSession.requestStop();
    }

    public static boolean isRecording() {
        return recordingSession != null;
    }

    static boolean beginPlaybackFrame() {
        return recordingSession == null || recordingSession.beginPlaybackFrame();
    }

    static void playbackFrameReady(boolean last) {
        if (recordingSession != null)
            recordingSession.playbackFrameReady(last);
    }

    public static void renderedFrame() {
        if (recordingSession != null)
            recordingSession.renderedFrame();
    }

    // Called with the host context current, including when the scene is maximized away.
    public static void timelineFrameReady() {
        if (!mainCanvasVisible && recordingSession != null && recordingSession.canvasFramePending)
            recordingSession.captureFrame();
    }

    public static void setMainCanvasVisible(boolean visible) {
        if (mainCanvasVisible == visible)
            return;
        mainCanvasVisible = visible;
        if (recordingSession != null)
            recordingSession.canvasVisibilityChanged();
    }

    public static void setTimeline(@Nullable TimelineChart chart) {
        timeline = chart;
    }

    public static void addStatusListener(StatusListener listener) {
        if (!statusListeners.contains(listener)) {
            statusListeners.add(listener);
            listener.recordingStatusChanged();
        }
    }

    public static void removeStatusListener(StatusListener listener) {
        statusListeners.remove(listener);
    }

    private static void notifyStatusChanged() {
        statusListeners.forEach(StatusListener::recordingStatusChanged);
    }

    public static void dispose() {
        if (recordingSession != null)
            recordingSession.disposeGrabber();
    }

    public static void shutdown() {
        recordingSession = null;
        for (Runnable runnable : encodeExecutor.shutdownNow()) {
            if (runnable instanceof FrameConsumer frameConsumer) {
                frameConsumer.release();
            }
        }
    }

    private static final class RecordingSession {
        private final Commands.Completion completion;
        private final ViewState.RecordingMode mode;
        private final int width;
        private final int height;
        private final float pixelsPerPoint;
        private final ExportWriter writer;

        private @Nullable GLGrab grabber;
        private boolean canvasFramePending;
        private boolean stopAfterFrame;

        RecordingSession(Commands.Completion _completion,
                         ViewState.RecordingData recordingData, int fps) {
            completion = _completion;
            mode = recordingData.mode();
            ViewState.Size size = recordingData.size().getSize();
            width = mode == ViewState.RecordingMode.SHOT ?
                    size.width() : size.width() / MACROBLOCK * MACROBLOCK;

            if (!mainCanvasVisible && timeline == null)
                throw new IllegalStateException("The timeline is not available.");

            int timelineHeight = timeline == null ? 0 :
                    scaledHeight(timeline, width);
            int outputHeight = size.internal() ? size.height() :
                    mainCanvasVisible ? size.height() + timelineHeight : timelineHeight;
            if (mode != ViewState.RecordingMode.SHOT)
                outputHeight = outputHeight / MACROBLOCK * MACROBLOCK;
            height = outputHeight;
            pixelsPerPoint = size.internal() ? GLGrab.fixedSizePixelsPerPoint(width, height) : Display.getRenderPixelsPerPoint();

            writer = new ExportWriter(mode == ViewState.RecordingMode.SHOT ?
                    ExportFormat.PNG : ExportFormat.fromSettings(), width, height, fps);
        }

        void start() {
            if (mode == ViewState.RecordingMode.SHOT) {
                stopAfterFrame = true;
                canvasFramePending = true;
                requestCapture();
            } else if (mode == ViewState.RecordingMode.LOOP) {
                Player.setFrame(0);
                Player.play();
            }
        }

        boolean beginPlaybackFrame() {
            if (canvasFramePending)
                return false;
            canvasFramePending = true;
            return true;
        }

        void playbackFrameReady(boolean last) {
            if (mode == ViewState.RecordingMode.LOOP && last)
                stopAfterFrame = true;
            if (!mainCanvasVisible)
                requestCapture();
        }

        void renderedFrame() {
            if (!mainCanvasVisible || (mode != ViewState.RecordingMode.FREE && !canvasFramePending))
                return;
            captureFrame();
        }

        void canvasVisibilityChanged() {
            if (canvasFramePending || stopAfterFrame)
                requestCapture();
        }

        void requestStop() {
            stopAfterFrame = true;
            canvasFramePending = true;
            // Finish with the displayed image even if a pending decode never delivers.
            if (mainCanvasVisible)
                DisplayController.display();
            else
                requestCapture();
        }

        private void requestCapture() {
            if (mainCanvasVisible)
                DisplayController.render();
            else if (timeline != null)
                timeline.drawMovieLineRequest();
            else
                captureFrame(); // report the missing source without touching GL
        }

        private void captureFrame() {
            if (recordingSession != this)
                return;

            canvasFramePending = false;
            BufferedImage frame = null;
            boolean submitted = false;
            try {
                if (!mainCanvasVisible && timeline == null)
                    throw new IllegalStateException("The timeline is not available.");
                if (timeline != null)
                    DrawController.flushGraphRequests();
                int graphHeight = timeline == null ? 0 : mainCanvasVisible ?
                        Math.min(scaledHeight(timeline, width), height - 1) : height;
                int sceneHeight = height - graphHeight;
                if (grabber == null || grabber.sceneHeight() != sceneHeight) {
                    disposeGrabber();
                    grabber = new GLGrab(width, height, pixelsPerPoint, sceneHeight);
                }
                frame = MappedImageFactory.createRGBImage(width, height);
                grabber.renderFrame(MappedImageFactory.getByteBuffer(frame), timeline);
                encodeExecutor.execute(new FrameConsumer(writer, frame));
                submitted = true;
            } catch (Exception e) {
                Log.error(e);
                writer.recordFailure(e);
                stopAfterFrame = true;
            } finally {
                if (!submitted)
                    MappedImageFactory.free(frame);
            }

            if (stopAfterFrame)
                finish();
        }

        private static int scaledHeight(TimelineChart chart, int width) {
            return (int) Math.round(chart.pixelHeight() / (double) chart.pixelWidth() * width);
        }

        private void finish() {
            if (recordingSession != this)
                return;
            recordingSession = null;
            disposeGrabber();
            notifyStatusChanged();
            encodeExecutor.execute(new CloseWriter(writer, completion));
        }

        void disposeGrabber() {
            if (grabber != null) {
                grabber.dispose();
                grabber = null;
            }
        }
    }

    private record FrameConsumer(ExportWriter writer, BufferedImage frame) implements Runnable {
        @Override
        public void run() {
            try {
                writer.encode(frame);
            } catch (Exception e) {
                Log.error(e);
                writer.recordFailure(e);
            } finally {
                release();
            }
        }

        private void release() {
            MappedImageFactory.free(frame);
        }
    }

    private record CloseWriter(ExportWriter writer,
                               Commands.Completion completion) implements Runnable {
        @Override
        public void run() {
            try {
                String output = writer.close();
                completion.finished(true, "Recording finished.", output);
            } catch (Exception e) {
                Log.error(e);
                String message = e.getMessage() == null || e.getMessage().isBlank() ?
                        "Recording failed." : e.getMessage();
                completion.finished(false, message, null);
            }
            System.gc();
        }
    }

    private ExportMovie() {}
}
