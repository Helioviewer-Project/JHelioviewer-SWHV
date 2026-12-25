package org.helioviewer.jhv.display;

// Orthographic mode renders directly in 3D, while non-orthographic modes project
// through an explicit map basis shared by rendering and mouse unprojection.
public enum MapMode {
    Orthographic,
    HPC,
    Latitudinal,
    RadialWarp,
    RectWarp;

    public boolean usesWarpLambda() {
        return this == RadialWarp || this == RectWarp;
    }

    boolean supportsOneToOne() {
        return this == Orthographic || this == HPC;
    }
}
