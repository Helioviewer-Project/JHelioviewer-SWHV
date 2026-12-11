package org.helioviewer.jhv.movie;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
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

import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.image.nio.MappedImageFactory;
import org.helioviewer.jhv.image.nio.NativeImageFactory;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.time.TimeUtils;

class ExportWriter {

    private static final long FFMPEG_TIMEOUT_MINUTES = 30;

    private final String prefix;
    private final ExportFormat format;
    private final int w;
    private final int h;
    private final int fps;

    private File tempFile;
    private @Nullable Exception failure;

    ExportWriter(ExportFormat _format, int _w, int _h, int _fps) {
        prefix = Directories.EXPORTS.getPath() + "JHV_" + TimeUtils.formatFilename(System.currentTimeMillis());
        format = _format;
        w = _w;
        h = _h;
        fps = _fps;
    }

    void encode(@Nullable BufferedImage mainImage, @Nullable BufferedImage timelineImage,
                int movieLinePosition) throws Exception {
        if (tempFile == null) {
            tempFile = File.createTempFile("dump", null, Directories.exportCacheDir);
            tempFile.deleteOnExit();
        }

        int mainH = mainImage == null ? 0 : mainImage.getHeight();
        BufferedImage scaled = null;
        ByteBuffer timelineData = null;
        if (timelineImage != null) {
            scaled = scaleImage(timelineImage, w, h - mainH, movieLinePosition);
            timelineData = NativeImageFactory.getByteBuffer(scaled).clear().limit(3 * w * scaled.getHeight());
        }

        try (FileChannel channel = FileChannel.open(tempFile.toPath(), StandardOpenOption.APPEND)) {
            if (mainImage != null) {
                ByteBuffer mainData = MappedImageFactory.getByteBuffer(mainImage).clear().limit(3 * w * mainH);
                for (int j = mainH - 1; j >= 0; j--) { // write image flipped
                    int pos = 3 * w * j;
                    mainData.position(pos);
                    mainData.limit(pos + 3 * w);
                    writeFully(channel, mainData);
                }
            }
            if (timelineData != null)
                writeFully(channel, timelineData);
        } catch (Exception e) {
            tempFile.delete();
            tempFile = null;
            throw e;
        } finally {
            NativeImageFactory.free(scaled);
        }
    }

    void recordFailure(Exception e) {
        if (failure == null)
            failure = e;
    }

    private static BufferedImage scaleImage(BufferedImage img, int newW, int newH, int movieLinePosition) {
        BufferedImage simg = NativeImageFactory.createRGBImage(newW, newH);

        Graphics2D g = simg.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, 0, 0, newW, newH, null);
        if (movieLinePosition != -1) {
            int oldW = img.getWidth(), oldH = img.getHeight();
            g.setColor(ExportMovie.movieLineColor);
            g.setTransform(AffineTransform.getScaleInstance(newW / (double) oldW, newH / (double) oldH));
            g.drawLine(movieLinePosition, 0, movieLinePosition, oldH);
        }
        g.dispose();

        return simg;
    }

    private static void writeFully(FileChannel channel, ByteBuffer data) throws Exception {
        while (data.hasRemaining()) {
            channel.write(data);
        }
    }

    private static final List<String> formatVideo = List.of(
            "-pix_fmt", "yuv420p",
            "-tune", "psnr",
            // Scale converts matrix and range; setparams only tags primaries and transfer.
            "-vf", "scale=out_range=full:out_color_matrix=bt709,setparams=color_primaries=bt709:color_trc=iec61966-2-1",
            "-movflags", "+faststart"
    );

    String close() throws Exception {
        if (failure != null) {
            if (tempFile != null) {
                tempFile.delete();
                tempFile = null;
            }
            throw failure;
        }
        if (tempFile == null)
            throw new IllegalStateException("No frames were recorded.");

        try {
            String outPath = prefix + format.extension;
            runFFmpeg(buildCommand(ensureFFmpeg(), outPath));
            return outPath;
        } catch (Exception e) {
            deleteOutputs();
            throw e;
        } finally {
            if (tempFile != null) {
                tempFile.delete();
                tempFile = null;
            }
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
                "-i", tempFile.getPath()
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
