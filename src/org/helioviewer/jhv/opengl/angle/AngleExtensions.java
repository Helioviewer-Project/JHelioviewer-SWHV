package org.helioviewer.jhv.opengl.angle;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Optional;

import org.helioviewer.jhv.app.Platform;

import org.lwjgl.opengles.GLES;
import org.lwjgl.opengles.GLES30;

// ANGLE entry points without LWJGL bindings. Calls require a current GLES context.
public final class AngleExtensions {
    private static final int GL_FIRST_VERTEX_CONVENTION_ANGLE = 0x8E4D;

    // Flat varyings are constant per instance, so the provoking vertex does not affect their values.
    // The first-vertex convention avoids Metal index rewrites and D3D11 geometry shaders.
    public static void useFirstVertexConvention() {
        String extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS);
        if (extensions == null || !extensions.contains("GL_ANGLE_provoking_vertex"))
            return;

        SymbolLookup library = name -> Optional.of(MemorySegment.ofAddress(GLES.getFunctionProvider().getFunctionAddress(name)));
        MethodHandle provokingVertex = Platform.downcall(library, "glProvokingVertexANGLE", null, ValueLayout.JAVA_INT);
        try {
            provokingVertex.invokeExact(GL_FIRST_VERTEX_CONVENTION_ANGLE);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to set the provoking vertex convention", t);
        }
    }

    private AngleExtensions() {}
}
