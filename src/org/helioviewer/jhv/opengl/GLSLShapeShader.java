package org.helioviewer.jhv.opengl;

import java.nio.FloatBuffer;

class GLSLShapeShader extends GLSLShader {

    static final GLSLShapeShader shape = new GLSLShapeShader("/glsl/shape.vert", "/glsl/shape.frag");

    private int refModelViewProjectionMatrix;

    private GLSLShapeShader(String vertex, String fragment) {
        super(vertex, fragment);
    }

    static void init() {
        shape._init();
    }

    static void dispose() {
        shape._dispose();
    }

    @Override
    protected void initUniforms(int id) {
        refModelViewProjectionMatrix = requiredUniform(id, "ModelViewProjectionMatrix");
    }

    void bindMVP(FloatBuffer mvp) {
        GL.glUniformMatrix4fv(refModelViewProjectionMatrix, false, mvp);
    }

}
