package org.helioviewer.jhv.app;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.lwjgl.system.linux.DynamicLinkLoader;
import org.lwjgl.system.windows.WindowsLibrary;

public final class Platform {

    private static boolean isLinux = false;
    private static boolean isMacOS = false;
    private static boolean isWindows = false;
    private static Path jhvDir;
    private static volatile Path nativeDir;

    private Platform() {}

    // HotSpot entry point: resolves the single unpacked /jhv directory on the classpath.
    public static synchronized void init() {
        URL resource = Platform.class.getResource("/jhv");
        if (resource == null || !"file".equals(resource.getProtocol()))
            throw new IllegalStateException("Expected a directory on the classpath for /jhv, found " + resource);
        try {
            init(Path.of(resource.toURI()));
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Invalid /jhv resource URL: " + resource, e);
        }
    }

    // Native-host entry point: uses the supplied unpacked jhv/ root directly.
    public static synchronized void init(Path _jhvDir) {
        String os = System.getProperty("os.name");
        String arch = System.getProperty("os.arch");
        if (os == null || arch == null)
            throw new IllegalStateException("Could not determine platform. OS: " + os + " - arch: " + arch);

        os = os.toLowerCase();
        arch = arch.toLowerCase();

        String archDir;
        if (arch.contains("x86_64") || arch.contains("amd64"))
            archDir = "amd64";
        else if (arch.contains("aarch64"))
            archDir = "arm64";
        else
            throw new IllegalStateException("Please install Java 64-bit to run JHelioviewer.");

        isWindows = false;
        isMacOS = false;
        isLinux = false;

        String osDir;
        if (os.contains("windows")) {
            isWindows = true;
            osDir = "windows";
        } else if (os.contains("mac os")) {
            isMacOS = true;
            osDir = "macos";
        } else if (os.contains("linux")) {
            isLinux = true;
            osDir = "linux";
        } else
            throw new IllegalStateException("Could not determine platform. OS: " + os + " - arch: " + arch);

        Path dir = _jhvDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(dir))
            throw new IllegalStateException("Missing jhv directory: " + dir);

        jhvDir = dir;
        nativeDir = dir.resolve(osDir + '-' + archDir);
    }

    public static boolean isLinux() {
        return isLinux;
    }

    public static boolean isMacOS() {
        return isMacOS;
    }

    public static boolean isWindows() {
        return isWindows;
    }

    public static Path kernelFile(String name) {
        if (nativeDir == null)
            init();
        Path path = jhvDir.resolve("kernels").resolve(name);
        if (!Files.isRegularFile(path))
            throw new IllegalStateException("Missing kernel file: " + path);
        return path;
    }

    public static Path nativeFile(String name) {
        if (nativeDir == null)
            init();
        Path path = nativeDir.resolve(name);
        if (!Files.isRegularFile(path))
            throw new IllegalStateException("Missing native file: " + path);
        return path;
    }

    @SuppressWarnings("restricted")
    public static SymbolLookup loadLibrary(String name) {
        Path path = nativeFile(System.mapLibraryName(name));
        if (isWindows) {
            // LoadLibraryW accepts Unicode paths. Keep the DLL loaded for the lifetime of the downcalls.
            WindowsLibrary library = new WindowsLibrary(path.toString());
            return symbol -> {
                long address = library.getFunctionAddress(symbol);
                return address == 0 ? Optional.empty() : Optional.of(MemorySegment.ofAddress(address));
            };
        }
        if (isLinux) {
            // Isolate bundled libraries from globally-loaded system symbols (e.g. libz, libfreetype).
            long handle = DynamicLinkLoader.dlopen(path.toString(),
                    DynamicLinkLoader.RTLD_LAZY | DynamicLinkLoader.RTLD_LOCAL | DynamicLinkLoader.RTLD_DEEPBIND);
            if (handle == 0)
                throw new UnsatisfiedLinkError("Failed to load " + path + ": " + DynamicLinkLoader.dlerror());
            return symbol -> {
                long address = DynamicLinkLoader.dlsym(handle, symbol);
                return address == 0 ? Optional.empty() : Optional.of(MemorySegment.ofAddress(address));
            };
        }
        return SymbolLookup.libraryLookup(path, Arena.global());
    }

}
