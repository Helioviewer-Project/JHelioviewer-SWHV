package org.helioviewer.jhv.movie;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.time.TimeUtils;

final class ExportWriter {

    private static final long FFMPEG_TIMEOUT_MINUTES = 30;

    private final String prefix;
    private final ExportFormat format;
    private final int w;
    private final int h;
    private final int fps;
    private final Path dump;
    private final FileChannel channel;

    private boolean hasFrames;

    ExportWriter(ExportFormat _format, int _w, int _h, int _fps) throws IOException {
        prefix = Directories.EXPORTS.getPath() + "JHV_" + TimeUtils.formatFilename(System.currentTimeMillis());
        format = _format;
        w = _w;
        h = _h;
        fps = _fps;
        dump = Files.createTempFile(Directories.exportCacheDir.toPath(), "dump", null);
        try {
            channel = FileChannel.open(dump, StandardOpenOption.WRITE);
        } catch (IOException | RuntimeException | Error e) {
            try {
                Files.deleteIfExists(dump);
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    void writeFrame(ByteBuffer frame) throws IOException {
        long bytes = (long) w * h * 3;
        if (frame.remaining() != bytes)
            throw new IllegalArgumentException("Expected " + bytes + " bytes, got " + frame.remaining());
        while (frame.hasRemaining())
            channel.write(frame);
        hasFrames = true;
    }

    void discard() {
        try {
            channel.close();
        } catch (IOException e) {
            Log.warn("Cannot close recording " + dump, e);
        }
        try {
            Files.deleteIfExists(dump);
        } catch (IOException e) {
            Log.warn("Cannot remove recording " + dump, e);
            dump.toFile().deleteOnExit();
        }
    }

    private static final List<String> formatVideo = List.of(
            "-pix_fmt", "yuv420p",
            "-tune", "psnr",
            // Scale converts matrix and range; setparams only tags primaries and transfer.
            "-vf", "scale=out_range=full:out_color_matrix=bt709,setparams=color_primaries=bt709:color_trc=iec61966-2-1",
            "-movflags", "+faststart"
    );

    String encode() throws Exception {
        if (!hasFrames) {
            discard();
            throw new IllegalStateException("No frames were recorded.");
        }

        try {
            channel.close();
            String outPath = prefix + format.extension;
            runFFmpeg(buildCommand(outPath));
            return outPath;
        } catch (Exception e) {
            deleteOutputs();
            throw e;
        } finally {
            discard();
        }
    }

    private List<String> buildCommand(String outPath) {
        List<String> input = List.of(
                "-hide_banner",
                "-f", "rawvideo",
                "-pix_fmt", "rgb24",
                "-framerate", String.valueOf(fps),
                "-s", w + "x" + h,
                "-i", dump.toString()
        );

        List<String> command = new ArrayList<>();
        command.add(Platform.nativeFile("ffmpeg").toString());
        command.addAll(input);
        command.addAll(format.settings);
        if (format != ExportFormat.PNG)
            command.addAll(formatVideo);
        command.add("-y");
        command.add(outPath);
        return command;
    }

    private void runFFmpeg(List<String> command) throws Exception {
        ProcessBuilder builder = new ProcessBuilder()
                .directory(Directories.exportCacheDir)
                .redirectError(File.createTempFile("fferr", null, Directories.exportCacheDir))
                .redirectOutput(File.createTempFile("ffout", null, Directories.exportCacheDir))
                .command(command);

        Process process = builder.start();
        try {
            if (!process.waitFor(FFMPEG_TIMEOUT_MINUTES, TimeUnit.MINUTES))
                throw new Exception("FFmpeg timed out after " + FFMPEG_TIMEOUT_MINUTES + " minutes");
            int exitCode = process.exitValue();
            if (exitCode != 0)
                throw new Exception("FFmpeg exit code " + exitCode);
        } finally {
            process.destroyForcibly();
        }
    }

    private void deleteOutputs() throws Exception {
        DirectoryStream.Filter<Path> filter = p -> p.toString().startsWith(prefix);
        FileUtils.deleteFromDir(Path.of(Directories.EXPORTS.getPath()), filter);
    }

}
