package org.helioviewer.jhv.opengl;

import java.nio.FloatBuffer;

import org.helioviewer.jhv.display.Viewport;

class GLSLPointShader extends GLSLShader {

    static final GLSLPointShader point = new GLSLPointShader("/glsl/point.vert", "/glsl/point.frag");

    private static final UniformBufferObject pointBuffer = new UniformBufferObject(UniformBlockLayout.POINT, GL.STREAM_DRAW);

    private int opaquePassRef;

    private GLSLPointShader(String vertex, String fragment) {
        super(vertex, fragment);
    }

    static void init() {
        pointBuffer.init();
        try {
            pointBuffer.bind();
            point._init();
        } catch (RuntimeException | Error e) {
            pointBuffer.dispose();
            throw e;
        }
    }

    static void dispose() {
        point._dispose();
        pointBuffer.dispose();
    }

    @Override
    protected void initUniforms(int id) {
        setupUniformBlock(id, UniformBlockLayout.POINT);
        opaquePassRef = requiredUniform(id, "opaquePass");
    }

    void bindParams(Viewport vp, double factor, FloatBuffer mvp) {
        FloatBuffer values = pointBuffer.begin(mvp);
        values.put(2f / vp.width).put(2f / vp.height);
        values.put((float) factor).put(0);
        pointBuffer.uploadIfChanged();
    }

    void bindOpaquePass(boolean opaque) {
        GL.glUniform1i(opaquePassRef, opaque ? 1 : 0);
    }

}
