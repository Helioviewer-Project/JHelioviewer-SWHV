package org.helioviewer.jhv.source;

import java.io.File;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.image.ClipSet;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageFilter;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.metadata.MetaDataXml;
import org.helioviewer.jhv.wcs.ImageGrid;

import nom.tam.fits.BasicHDU;
import nom.tam.fits.Fits;
import nom.tam.fits.Header;
import nom.tam.fits.ImageHDU;
import nom.tam.image.compression.hdu.CompressedImageHDU;

// NTF reads headers once; CFITSIO reads pixels from Java-owned input storage.
public final class FITSSource implements Source {

    private static final int MIN_GRID_SAMPLES = 10;

    public record Image(int hdu, @Nullable String name, int planes) {
        public String label() {
            return hdu + " · " + (name == null || name.isBlank() ? "Image" : name.trim());
        }
    }

    public static String planeTooltip(int planeOneBased, int planes, @Nullable String planeName) {
        return "Plane " + planeOneBased + " of " + planes
                + (planeName == null || planeName.isBlank() ? "" : ": " + planeName.trim());
    }

    private final List<Image> images;
    private final ImageProcessingSettings.FITSSelection selection;
    private final Path path;
    private final boolean temporary;
    private final int tileRows;
    private final FITSData data;
    private final String xml;
    private final @Nullable String planeName;
    private final ResolutionSet levels;
    private final @Nullable ClipSet clipSet;
    private boolean closed;

    public FITSSource(File file) throws Exception {
        this(file, null);
    }

    public FITSSource(File file, @Nullable ImageProcessingSettings.FITSSelection requested) throws Exception {
        try (InputStream input = Files.newInputStream(file.toPath())) {
            temporary = input.read() == 0x1f && input.read() == 0x8b;
        }
        path = temporary ? inflate(file.toPath()) : file.toPath();
        try {
            Header header;
            int selectedTileRows;
            try (Fits fits = new Fits(path.toFile())) {
                BasicHDU<?>[] hdus = fits.read(); // File-backed payloads stay deferred.
                List<Image> available = new ArrayList<>();
                Image selected = null;
                for (int i = 0; i < hdus.length; i++) {
                    BasicHDU<?> hdu = hdus[i];
                    // nom.tam returns dimensions in Java order, with the plane count first for cubes.
                    int[] axes = switch (hdu) {
                        case CompressedImageHDU compressed -> compressed.getImageAxes();
                        case ImageHDU image -> image.getAxes();
                        default -> null;
                    };
                    if (axes == null || (axes.length != 2 && axes.length != 3)
                            || axes[0] <= 0 || axes[1] <= 0 || (axes.length == 3 && axes[2] <= 0))
                        continue;

                    Image image = new Image(i, hdu.getHeader().getStringValue("EXTNAME"), axes.length == 3 ? axes[0] : 1);
                    available.add(image);
                    boolean preferred = requested == null ? hdu instanceof CompressedImageHDU : i == requested.hdu();
                    if (selected == null && preferred)
                        selected = image;
                }
                images = List.copyOf(available);
                if (selected == null) {
                    if (requested != null)
                        throw new IllegalArgumentException("No supported image at FITS HDU " + requested.hdu());
                    if (images.isEmpty())
                        throw new Exception("No supported 2D image or 3D cube found");
                    selected = images.getFirst();
                }
                int plane = requested == null ? 0 : requested.plane();
                if (plane < 0 || plane >= selected.planes())
                    throw new IllegalArgumentException("Invalid plane " + (plane + 1) + " for FITS HDU " + selected.hdu());
                selection = new ImageProcessingSettings.FITSSelection(selected.hdu(), plane);
                BasicHDU<?> hdu = hdus[selected.hdu()];
                if (hdu instanceof CompressedImageHDU compressed) {
                    header = compressed.getImageHeader();
                    selectedTileRows = compressed.getHeader().getIntValue("ZTILE2", 1);
                } else {
                    header = hdu.getHeader();
                    selectedTileRows = header.getIntValue("NAXIS2");
                }
            }
            if (header.getIntValue("NAXIS") == 3) {
                for (String key : new String[]{"PC1_3", "PC2_3", "CD1_3", "CD2_3"}) {
                    if (header.getDoubleValue(key, 0) != 0)
                        throw new IllegalArgumentException("Spatially coupled FITS cubes are unsupported: " + key);
                }
            }
            int width = header.getIntValue("NAXIS1", 0);
            int height = header.getIntValue("NAXIS2", 0);
            Math.multiplyExact(width, height); // Display buffers use int pixel indices.
            int bitpix = header.getIntValue("BITPIX");
            if (bitpix != 8 && bitpix != 16 && bitpix != 32 && bitpix != 64 && bitpix != -32 && bitpix != -64)
                throw new IllegalArgumentException("Unsupported FITS BITPIX: " + bitpix);
            tileRows = Math.clamp(selectedTileRows, 1, height);
            float min = header.getFloatValue("HV_DMIN", Float.MAX_VALUE);
            float max = header.getFloatValue("HV_DMAX", Float.MAX_VALUE);
            ClipSet.Range headerRange = min == Float.MAX_VALUE || max == Float.MAX_VALUE ? null : new ClipSet.Range(min, max);
            data = new FITSData(width, height, bitpix, headerRange);
            planeName = header.getStringValue("OBSLAYR" + (selection.plane() + 1));
            xml = MetaDataXml.fromFits(header);
            levels = new ResolutionSet(new ImageGrid[]{new ImageGrid(0, width, height)}, 1);
            clipSet = bitpix == 8 || headerRange != null ? null : readClipSet();
        } catch (Throwable error) {
            if (temporary) {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            throw error;
        }
    }

    public List<Image> images() {
        return images;
    }

    public @Nullable String planeName() {
        return planeName;
    }

    public ImageProcessingSettings.FITSSelection selection() {
        return selection;
    }

    private @Nullable ClipSet readClipSet() throws Exception {
        int stepX = Math.max(data.width() / 256, 1);
        int stepY = Math.max(data.height() / 256, 1);
        try (Arena arena = Arena.ofShared()) {
            if (stepX > 1 || stepY > 1) {
                ClipSet sampled = FITSData.calculateClipSet(readPixels(arena, stepX, stepY), MIN_GRID_SAMPLES);
                if (sampled != null)
                    return sampled;
            }
            // Sparse data can fall between grid points. Once we have the full plane,
            // even fewer than ten finite pixels are enough to compute its percentiles.
            return FITSData.calculateClipSet(readPixels(arena, 1, 1), 1);
        }
    }

    private static Path inflate(Path compressed) throws Exception {
        Path result = Files.createTempFile(Directories.fileCacheDir.toPath(), "fits-", ".fits");
        try (InputStream raw = Files.newInputStream(compressed); InputStream input = new GZIPInputStream(raw)) {
            Files.copy(input, result, StandardCopyOption.REPLACE_EXISTING);
            return result;
        } catch (Throwable error) {
            try {
                Files.deleteIfExists(result);
            } catch (Exception cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    @Override
    public int frames() {
        return 1;
    }

    @Override
    public String xml(int frame) {
        return xml;
    }

    @Override
    public ResolutionSet levels(int frame) {
        return levels;
    }

    @Nullable
    @Override
    public LUT lut() {
        return null;
    }

    @Nullable
    @Override
    public ClipSet clipSet() {
        return clipSet;
    }

    @Override
    public boolean usesFITSParameters() {
        return true;
    }

    @Override
    public ImageBuffer decode(int frame, int level, ImageFilter filter,
                              @Nullable ImageProcessingSettings.FITSParameters fits, @Nullable ClipSet.Range clip) throws Exception {
        try (ImageBuffer.WriteBuffer output = data.createBuffer(clip)) {
            try (Arena arena = Arena.ofShared()) {
                data.writePixels(readPixels(arena, 1, 1), output, fits, clip);
            }
            return output.finish(filter);
        }
    }

    @Override
    public synchronized void close() {
        if (closed)
            return;
        closed = true;
        if (temporary) {
            try {
                Files.deleteIfExists(path);
            } catch (Exception e) {
                Log.error("Cannot remove staged FITS " + path, e);
            }
        }
    }

    private synchronized MemorySegment readPixels(Arena arena, int stepX, int stepY) throws Exception {
        if (closed)
            throw new IllegalStateException("FITS source is closed");
        return FITSReader.read(arena, path, selection.hdu() + 1, data.bitpix(), data.width(), data.height(),
                selection.plane(), tileRows, stepX, stepY);
    }

}
