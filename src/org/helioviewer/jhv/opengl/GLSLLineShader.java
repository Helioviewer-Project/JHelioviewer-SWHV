package org.helioviewer.jhv.opengl;

import java.nio.FloatBuffer;

import org.helioviewer.jhv.display.Viewport;

class GLSLLineShader extends GLSLShader {

    static final GLSLLineShader line = new GLSLLineShader("/glsl/line.vert", "/glsl/line.frag");

    private static final UniformBufferObject screenBuffer = new UniformBufferObject(UniformBlockLayout.LINE, GL.STREAM_DRAW);

    private int opaquePassRef;

    private GLSLLineShader(String vertex, String fragment) {
        super(vertex, fragment);
    }

    public static void init() {
        screenBuffer.init();
        try {
            screenBuffer.bind();
            line._init();
        } catch (RuntimeException | Error e) {
            screenBuffer.dispose();
            throw e;
        }
    }

    public static void dispose() {
        line._dispose();
        screenBuffer.dispose();
    }

    @Override
    protected void initUniforms(int id) {
        setupUniformBlock(id, UniformBlockLayout.LINE);
        opaquePassRef = requiredUniform(id, "opaquePass");
    }

    void bindParams(Viewport vp, double _thickness, FloatBuffer mvp) {
        FloatBuffer values = screenBuffer.begin(mvp);
        values.put(vp.glslArray);
        values.put(2f / vp.width).put(2f / vp.height);
        values.put((float) (0.25 * _thickness * vp.height)).put(0);
        screenBuffer.uploadIfChanged();
    }

    void bindOpaquePass(boolean opaque) {
        GL.glUniform1i(opaquePassRef, opaque ? 1 : 0);
    }

}
