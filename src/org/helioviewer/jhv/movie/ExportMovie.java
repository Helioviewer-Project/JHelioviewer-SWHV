package org.helioviewer.jhv.movie;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Completion;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.base.BufferUtils;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.opengl.GLGrab;
import org.helioviewer.jhv.thread.AppThread;
import org.helioviewer.jhv.timelines.TimelineChart;

import org.json.JSONObject;

public final class ExportMovie {

    public interface StatusListener {
        void recordingStatusChanged();
    }

    private static final int MACROBLOCK = 8;
    private static final ExecutorService encodeExecutor = AppThread.createIdleExecutor("JHV-EncodeMovie", 1);
    private static final ArrayList<StatusListener> statusListeners = new ArrayList<>();

    private static volatile @Nullable RecordingSession recordingSession;
    private static @Nullable TimelineChart timeline;
    private static boolean mainCanvasVisible = true;

    static {
        // Playback waits until its current time is recorded.
        Player.setAdvanceCondition(() -> recordingSession == null || !recordingSession.frameWanted);
        Player.addTimeListener(milli -> {
            if (recordingSession != null)
                recordingSession.timeChanged();
        });
    }

    public static void start(Completion completion, @Nullable JSONObject input) {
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
            if (recordingSession == null) {
                notifyStatusChanged(); // releases the record button
                failed(completion, e);
            } else
                recordingSession.fail(e);
        }
    }

    public static void shallStop() {
        if (recordingSession != null)
            recordingSession.requestStop();
    }

    public static boolean isRecording() {
        return recordingSession != null;
    }

    public static void renderedFrame() {
        if (recordingSession != null)
            recordingSession.renderedFrame();
    }

    // Called with the host context current, including when the scene is maximized away.
    public static void timelineFrameReady() {
        if (!mainCanvasVisible && recordingSession != null && recordingSession.frameWanted)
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
        RecordingSession session = recordingSession;
        if (session != null) {
            recordingSession = null;
            session.writer.discard();
        }
        for (Runnable runnable : encodeExecutor.shutdownNow()) {
            if (runnable instanceof EncodeMovie movie)
                movie.writer.discard();
        }
    }

    private static final class RecordingSession {
        private final Completion completion;
        private final ViewState.RecordingMode mode;
        private final int width;
        private final int height;
        private final float pixelsPerPoint;
        private final ByteBuffer frameBuffer;
        private final ExportWriter writer;

        private @Nullable GLGrab grabber;
        private boolean frameWanted = true; // of the current time
        private boolean lastFrame; // the wanted frame ends the recording
        private boolean stopping;

        RecordingSession(Completion _completion,
                         ViewState.RecordingData recordingData, int fps) throws IOException {
            completion = _completion;
            mode = recordingData.mode();
            lastFrame = mode == ViewState.RecordingMode.SHOT;
            ViewState.Size size = recordingData.size().getSize();
            if (!mainCanvasVisible && timeline == null)
                throw new IllegalStateException("The timeline is not available.");

            int outputWidth = !size.internal() && !mainCanvasVisible ? timeline.pixelWidth() : size.width();
            width = mode == ViewState.RecordingMode.SHOT ? outputWidth : outputWidth / MACROBLOCK * MACROBLOCK;
            int timelineHeight = timeline == null ? 0 : timeline.visibleHeight();
            int outputHeight = size.internal() ? size.height() :
                    mainCanvasVisible ? size.height() + timelineHeight : timelineHeight;
            if (mode != ViewState.RecordingMode.SHOT)
                outputHeight = outputHeight / MACROBLOCK * MACROBLOCK;
            height = outputHeight;
            pixelsPerPoint = size.internal() ? GLGrab.fixedSizePixelsPerPoint(width, height) : Display.getRenderPixelsPerPoint();

            frameBuffer = BufferUtils.newByteBuffer(Math.multiplyExact(Math.multiplyExact(width, height), 3));
            writer = new ExportWriter(mode == ViewState.RecordingMode.SHOT ?
                    ExportFormat.PNG : ExportFormat.fromSettings(), width, height, fps);
        }

        void start() {
            if (mode == ViewState.RecordingMode.LOOP) {
                Player.setFrame(0);
                Player.play();
            } else {
                // The images shown may be coarser than the ones to record, so ask for this time anew.
                DisplayController.timeChanged(Player.getTime());
                requestCapture();
            }
        }

        void timeChanged() {
            frameWanted = true;
            if (mode == ViewState.RecordingMode.LOOP && Player.isAtEnd())
                lastFrame = true;
            if (!mainCanvasVisible) // else the scene is redrawn
                requestCapture();
        }

        void renderedFrame() {
            if (!mainCanvasVisible)
                return;
            if (frameWanted && (stopping || DisplayController.isCurrentShown()))
                captureFrame();
            else if (mode == ViewState.RecordingMode.FREE) // also takes the redraws
                writeFrame();
        }

        void canvasVisibilityChanged() {
            if (frameWanted)
                requestCapture();
        }

        void requestStop() {
            stopping = true;
            frameWanted = true;
            lastFrame = true;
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
                timeline.requestPresentation();
            else
                captureFrame(); // report the missing source without touching GL
        }

        private void captureFrame() {
            frameWanted = false;
            if (writeFrame() && lastFrame) {
                finish();
                encodeExecutor.execute(new EncodeMovie(writer, completion));
            }
        }

        private boolean writeFrame() {
            try {
                if (!mainCanvasVisible && timeline == null)
                    throw new IllegalStateException("The timeline is not available.");
                int graphHeight = timeline == null ? 0 : mainCanvasVisible ?
                        graphRows(width, height, Display.fullViewport.height, timeline.pixelWidth(), timeline.visibleHeight()) : height;
                int sceneHeight = height - graphHeight;
                if (grabber == null || grabber.sceneHeight() != sceneHeight) {
                    disposeGrabber();
                    grabber = new GLGrab(width, height, pixelsPerPoint, sceneHeight);
                }
                grabber.renderFrame(frameBuffer, timeline);
                writer.writeFrame(frameBuffer);
                return true;
            } catch (Exception e) {
                fail(e);
                return false;
            }
        }

        private void fail(Exception e) {
            writer.discard();
            finish();
            failed(completion, e);
        }

        private void finish() {
            recordingSession = null;
            disposeGrabber();
            notifyStatusChanged();
        }

        void disposeGrabber() {
            if (grabber != null) {
                grabber.dispose();
                grabber = null;
            }
        }
    }

    // Scale the timeline uniformly without letting a narrow window crowd out the solar scene.
    static int graphRows(int width, int height, int sceneHeight, int chartWidth, int visibleHeight) {
        long uniform = Math.round(visibleHeight * (double) width / Math.max(1, chartWidth));
        long split = Math.round(height * (double) visibleHeight / Math.max(1L, (long) sceneHeight + visibleHeight));
        return Math.clamp(Math.min(uniform, split), 0, height - 1);
    }

    private static void failed(Completion completion, Exception e) {
        Log.error(e);
        String message = e.getMessage();
        completion.finished(false, message == null || message.isBlank() ? "Recording failed." : message, null);
    }

    private record EncodeMovie(ExportWriter writer, Completion completion) implements Runnable {
        @Override
        public void run() {
            String output;
            try {
                output = writer.encode();
            } catch (Exception e) {
                failed(completion, e);
                return;
            }
            completion.finished(true, "Recording finished.", output);
        }
    }

    private ExportMovie() {}
}
