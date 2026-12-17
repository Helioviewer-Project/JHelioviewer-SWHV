package org.helioviewer.jhv.app;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Path;
import java.util.Optional;

import org.lwjgl.system.LibraryResource;
import org.lwjgl.system.windows.WindowsLibrary;

public class Platform {

    // Reads the builtin Java properties to determine the platform and set simplified properties used by JHV
    public static void init() {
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

        resourceDir = "/jhv/" + osDir + '-' + archDir + '/';
    }

    private static boolean isLinux = false;
    private static boolean isMacOS = false;
    private static boolean isWindows = false;
    private static String resourceDir;

    public static boolean isLinux() {
        return isLinux;
    }

    public static boolean isMacOS() {
        return isMacOS;
    }

    public static boolean isWindows() {
        return isWindows;
    }

    public static String getResourceDir() {
        return resourceDir;
    }

    @SuppressWarnings("restricted")
    public static SymbolLookup loadLibrary(String name) {
        if (resourceDir == null)
            init();
        Path path = LibraryResource.load(Platform.class, "jhv", resourceDir.substring(1) + System.mapLibraryName(name));
        if (isWindows) {
            // LoadLibraryW accepts Unicode paths. Keep the DLL loaded for the lifetime of the downcalls.
            WindowsLibrary library = new WindowsLibrary(path.toString());
            return symbol -> {
                long address = library.getFunctionAddress(symbol);
                return address == 0 ? Optional.empty() : Optional.of(MemorySegment.ofAddress(address));
            };
        }
        return SymbolLookup.libraryLookup(path, Arena.global());
    }

}
