package org.helioviewer.jhv.opengl.angle;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.io.FileUtils;

import org.lwjgl.system.Configuration;

final class AngleLibraries {
    private static final String SWIFTSHADER_ICD_ENV = "VK_ICD_FILENAMES";
    private static boolean swiftShaderLoaded;

    static void configureLwjglAngleLibraries() {
        Configuration.EGL_LIBRARY_NAME.set(FileUtils.resourcePath(Platform.getResourceDir() + eglLibrary()).toString());
        Configuration.OPENGLES_LIBRARY_NAME.set(FileUtils.resourcePath(Platform.getResourceDir() + openGlesLibrary()).toString());
    }

    @SuppressWarnings("restricted")
    static synchronized boolean loadSwiftShader() {
        String icd = System.getenv(SWIFTSHADER_ICD_ENV);
        if (icd == null || icd.isBlank())
            return false;
        if (swiftShaderLoaded)
            return true;

        Path icdPath = Path.of(icd.split(File.pathSeparator, 2)[0]);
        if (!Files.isRegularFile(icdPath))
            throw new RuntimeException(SWIFTSHADER_ICD_ENV + " does not point to a file: " + icdPath);

        Path libraryPath = icdPath.resolveSibling(swiftShaderLibrary());
        if (!Files.isRegularFile(libraryPath))
            throw new RuntimeException("SwiftShader library not found next to " + icdPath + ": " + libraryPath);
        System.load(libraryPath.toString());
        swiftShaderLoaded = true;
        return true;
    }

    private static String eglLibrary() {
        if (Platform.isMacOS())
            return "libEGL.dylib";
        if (Platform.isWindows())
            return "libEGL.dll";
        if (Platform.isLinux())
            return "libEGL.so";
        throw new IllegalStateException("Unsupported ANGLE platform");
    }

    private static String openGlesLibrary() {
        if (Platform.isMacOS())
            return "libGLESv2.dylib";
        if (Platform.isWindows())
            return "libGLESv2.dll";
        if (Platform.isLinux())
            return "libGLESv2.so";
        throw new IllegalStateException("Unsupported ANGLE platform");
    }

    private static String swiftShaderLibrary() {
        if (Platform.isMacOS())
            return "libvk_swiftshader.dylib";
        if (Platform.isWindows())
            return "vk_swiftshader.dll";
        if (Platform.isLinux())
            return "libvk_swiftshader.so";
        throw new IllegalStateException("Unsupported ANGLE platform");
    }

    private AngleLibraries() {}
}
