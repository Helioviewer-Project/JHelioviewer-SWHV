package org.helioviewer.jhv.movie;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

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

    private @Nullable Path dump;

    ExportWriter(ExportFormat _format, int _w, int _h, int _fps) {
        prefix = Directories.EXPORTS.getPath() + "JHV_" + TimeUtils.formatFilename(System.currentTimeMillis());
        format = _format;
        w = _w;
        h = _h;
        fps = _fps;
    }

    // Each frame owns a disjoint range of the FFmpeg input. Closing the caller's arena
    // unmaps just that range before the next capture, including on failure.
    ByteBuffer mapFrame(Arena arena) throws IOException {
        int bytes = Math.multiplyExact(Math.multiplyExact(w, h), 3);
        if (dump == null) {
            dump = Files.createTempFile(Directories.exportCacheDir.toPath(), "dump", null);
        }
        try (FileChannel channel = FileChannel.open(dump, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            return channel.map(FileChannel.MapMode.READ_WRITE, channel.size(), bytes, arena).asByteBuffer();
        }
    }

    void discard() {
        if (dump != null) {
            try {
                Files.deleteIfExists(dump);
            } catch (IOException e) {
                Log.warn("Cannot remove recording " + dump, e);
                dump.toFile().deleteOnExit();
            }
            dump = null;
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
        if (dump == null)
            throw new IllegalStateException("No frames were recorded.");

        try {
            String outPath = prefix + format.extension;
            runFFmpeg(buildCommand(ensureFFmpeg(), outPath));
            return outPath;
        } catch (Exception e) {
            deleteOutputs();
            throw e;
        } finally {
            discard();
        }
    }

    private static String ensureFFmpeg() throws IOException {
        Path ffmpegPath = Path.of(Directories.libCacheDir, "ffmpeg");
        if (!Files.exists(ffmpegPath)) {
            try {
                try (InputStream in = FileUtils.getResource(Platform.getResourceDir() + "ffmpeg")) {
                    Files.copy(in, ffmpegPath, StandardCopyOption.REPLACE_EXISTING);
                }
                if (Files.getFileAttributeView(ffmpegPath, PosixFileAttributeView.class) != null) {
                    Files.setPosixFilePermissions(ffmpegPath,
                            Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
                }
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(ffmpegPath);
                throw e;
            }
        }
        return ffmpegPath.toString();
    }

    private List<String> buildCommand(String ffmpegPath, String outPath) {
        List<String> input = List.of(
                "-hide_banner",
                "-f", "rawvideo",
                "-pix_fmt", "rgb24",
                "-framerate", String.valueOf(fps),
                "-s", w + "x" + h,
                "-i", dump.toString()
        );

        List<String> command = new ArrayList<>();
        command.add(ffmpegPath);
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
