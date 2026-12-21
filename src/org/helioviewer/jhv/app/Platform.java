package org.helioviewer.jhv.app;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

import javax.annotation.Nullable;

import org.lwjgl.system.SharedLibrary;
import org.lwjgl.system.linux.LinuxLibrary;
import org.lwjgl.system.windows.WindowsLibrary;

public final class Platform {

    private static boolean isLinux = false;
    private static boolean isMacOS = false;
    private static boolean isWindows = false;
    private static Path jhvDir;
    private static Path nativeDir;

    private Platform() {}

    // HotSpot entry point: resolves the single unpacked /jhv directory on the classpath.
    public static void init() {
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
    public static void init(Path _jhvDir) {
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

        Path dir = _jhvDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(dir))
            throw new IllegalStateException("Missing jhv directory: " + dir);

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

    public static Path resourceFile(String path) throws IOException {
        if (nativeDir == null)
            init();
        String relative = path.startsWith("/") ? path.substring(1) : path;
        Path resolved;
        try {
            resolved = jhvDir.resolve(relative).normalize();
        } catch (InvalidPathException e) {
            throw new IOException("Invalid resource path: " + path, e);
        }
        if (!resolved.startsWith(jhvDir) || !Files.isRegularFile(resolved))
            throw new IOException("Resource " + path + " not found");
        return resolved;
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
        if (isWindows || isLinux) {
            // Windows: LoadLibraryW accepts Unicode paths.
            // Linux: uses src/org/lwjgl/system/linux/LinuxLibrary.java override (RTLD_DEEPBIND with fallback).
            SharedLibrary library = isWindows ? new WindowsLibrary(path.toString()) : new LinuxLibrary(path.toString());
            return symbol -> {
                long address = library.getFunctionAddress(symbol);
                return address == 0 ? Optional.empty() : Optional.of(MemorySegment.ofAddress(address));
            };
        }
        return SymbolLookup.libraryLookup(path, Arena.global());
    }

    @SuppressWarnings("restricted")
    public static SymbolLookup loadSystemLibrary(String name) {
        return SymbolLookup.libraryLookup(name, Arena.global());
    }

    @SuppressWarnings("restricted")
    public static MethodHandle downcall(SymbolLookup library, String name, @Nullable MemoryLayout returnLayout, MemoryLayout... argLayouts) {
        MemorySegment function = library.find(name).orElseThrow(() -> new UnsatisfiedLinkError("Missing native symbol: " + name));
        FunctionDescriptor descriptor = returnLayout == null
                ? FunctionDescriptor.ofVoid(argLayouts)
                : FunctionDescriptor.of(returnLayout, argLayouts);
        return Linker.nativeLinker().downcallHandle(function, descriptor);
    }

}
