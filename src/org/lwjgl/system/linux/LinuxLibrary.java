/*
 * Copyright LWJGL. All rights reserved.
 * License terms: https://www.lwjgl.org/license
 */
package org.lwjgl.system.linux;

import java.nio.ByteBuffer;

import javax.annotation.Nullable;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.system.SharedLibraryUtil;

// Overrides LWJGL's LinuxLibrary to open absolute-path (bundled/extracted) shared libraries
// with RTLD_DEEPBIND so system libraries loaded globally by the JVM/GTK (e.g. libfreetype.so.6)
// cannot interpose internal PLT calls inside LWJGL's bundled libraries.
// Remove once upstream LWJGL opens bundled Linux libraries with RTLD_DEEPBIND or links them
// with -Wl,-Bsymbolic-functions.
public class LinuxLibrary extends SharedLibrary.Default {

    public LinuxLibrary(String name) {
        this(name, loadLibrary(name));
    }

    public LinuxLibrary(String name, long handle) {
        super(name, handle);
    }

    private static long loadLibrary(String name) {
        long handle;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer encoded = stack.UTF8(name);
            int flags = DynamicLinkLoader.RTLD_LAZY | DynamicLinkLoader.RTLD_LOCAL;
            if (!name.isEmpty() && name.charAt(0) == '/') {
                handle = DynamicLinkLoader.dlopen(encoded, flags | DynamicLinkLoader.RTLD_DEEPBIND);
                if (handle == MemoryUtil.NULL)
                    handle = DynamicLinkLoader.dlopen(encoded, flags);
            } else {
                handle = DynamicLinkLoader.dlopen(encoded, flags);
            }
        }
        if (handle == MemoryUtil.NULL)
            throw new UnsatisfiedLinkError("Failed to dynamically load library: " + name + "(error = " + DynamicLinkLoader.dlerror() + ")");
        return handle;
    }

    @Override
    @Nullable
    public String getPath() {
        return SharedLibraryUtil.getLibraryPath(address());
    }

    @Override
    public long getFunctionAddress(ByteBuffer functionName) {
        return DynamicLinkLoader.dlsym(address(), functionName);
    }

    @Override
    public void free() {
        DynamicLinkLoader.dlclose(address());
    }

}
