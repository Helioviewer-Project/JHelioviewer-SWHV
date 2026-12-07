package org.helioviewer.jhv.app;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;

import org.helioviewer.jhv.astronomy.Spice;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.io.samp.SampClient;
import org.helioviewer.jhv.metadata.AIAResponse;
import org.helioviewer.jhv.metadata.DetectorMask;
import org.helioviewer.jhv.source.jpip.JPIPCacheManager;

import nom.tam.fits.FitsFactory;

public final class AppInit {

    public static void prologue(boolean headless, String[] arguments) throws Exception {
        System.setProperty("user.timezone", TimeZone.getDefault().getID());
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Locale.setDefault(Locale.US);
        JHVUncaughtExceptionHandler.setupHandlerForThread(headless);
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        Log.info("JHelioviewer started with command-line options: " + String.join(" ", arguments));
        AppInfo.loadVersion();
    }

    public static void init(boolean webProfilePopup) throws Exception {
        SampClient.init(webProfilePopup);
        ExitHooks.attach();
        initDomain();
    }

    // Shared image, cache and export prerequisites. Native hosts own their UI and service lifetime.
    public static void initDomain() throws Exception {
        loadLibs(Platform.getResourceDir());

        try {
            JPIPCacheManager.init();
        } catch (Exception e) {
            Log.error("JPIP cache initialization error", e);
        }
        try {
            AIAResponse.load();
        } catch (Exception e) {
            Log.error("AIA response map load error", e);
        }

        FitsFactory.setUseHierarch(true);
        FitsFactory.setLongStringsEnabled(true);
        DetectorMask.loadBuiltins();
    }

    @SuppressWarnings("restricted")
    private static void loadLib(String name, String resourceDir) throws Exception {
        String libraryName = System.mapLibraryName(name);
        try (InputStream in = FileUtils.getResource(resourceDir + libraryName)) {
            Path libraryPath = Path.of(Directories.libCacheDir, libraryName);
            Files.copy(in, libraryPath, StandardCopyOption.REPLACE_EXISTING);
            System.load(libraryPath.toString());
        }
    }

    private static void loadLibs(String resourceDir) throws Exception {
        String bridge = switch (System.getProperty("jhv.j2k.decoder", "openjpeg")) {
            case "kdu" -> "jhvj2k_kdu";
            case "openjpeg" -> "jhvj2k_opj";
            default -> throw new IllegalArgumentException("jhv.j2k.decoder must be kdu or openjpeg");
        };
        if (bridge.equals("jhvj2k_kdu")) {
            if (Platform.isWindows()) {
                loadLib("kdu_v7AR", resourceDir);
            }
            loadLib("kdu_jni", resourceDir);
        }
        loadLib(bridge, resourceDir);

        Path ffmpegPath = Path.of(Directories.libCacheDir, "ffmpeg");
        try (InputStream in = FileUtils.getResource(resourceDir + "ffmpeg")) {
            Files.copy(in, ffmpegPath, StandardCopyOption.REPLACE_EXISTING);
        }
        if (Files.getFileAttributeView(ffmpegPath, PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(ffmpegPath,
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
        }
    }

    public static void loadSpice() throws Exception {
        loadLib("JNISpice", Platform.getResourceDir());

        List<String> kernels = List.of(
                "naif0012.tls",
                "pck00011.tpc",
                "de432s_reduced.bsp",
                "ahead_2017_061_5295day_predict.epm.bsp",
                "sta.bsp",
                /* SOLO */
                "solo_ANC_soc-sc-fk_V10.tf",
                "solo_ANC_soc-sci-fk_V09.tf",
                "solo_ANC_soc-sclk-fict_20000101_V01.tsc",
                "solo_ANC_soc-orbit-stp_20200210-20301120_438_V1_00595_V01.bsp",
                "solo_ANC_soc-default-att-stp_20200210-20301120_438_V1_00595_V01.bc");

        List<String> builtinKernels = kernels.parallelStream().map(k -> { // order does not matter
            try (InputStream in = FileUtils.getResource("/kernels/" + k)) {
                Path kp = Path.of(Directories.dataCacheDir, k);
                Files.copy(in, kp, StandardCopyOption.REPLACE_EXISTING);
                return kp.toString();
            } catch (Exception e) {
                Log.error("SPICE kernel copy error", e);
                return null;
            }
        }).filter(Objects::nonNull).toList();
        Spice.loadKernels(builtinKernels);

        Path userKernelsPath = Path.of(Directories.KERNELS.getPath());
        List<String> userKernels = new ArrayList<>();
        Files.walkFileTree(userKernelsPath, Set.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path filePath, BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && Files.isReadable(filePath)) {
                    userKernels.add(filePath.toString());
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path filePath, IOException exc) {
                Log.warn("Skipping inaccessible kernel path: " + filePath, exc);
                return FileVisitResult.CONTINUE;
            }
        });
        userKernels.sort(String::compareTo);
        Spice.loadKernels(userKernels);
    }

    private AppInit() {}
}
