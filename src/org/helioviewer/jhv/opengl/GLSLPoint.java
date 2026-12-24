package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import org.helioviewer.jhv.display.Viewport;

public class GLSLPoint extends VertexArrayObject implements GLSLVertexReceiver {

    private int count;
    private boolean hasOpaque;

    public GLSLPoint(boolean _dynamic) {
        super(_dynamic,
                VertexAttribute.instancedFloats(0, BufVertex.POSITION_COMPONENTS, BufVertex.BYTES_PER_VERTEX, 0),
                VertexAttribute.instancedNormalizedUnsignedBytes(1, BufVertex.COLOR_COMPONENTS, BufVertex.BYTES_PER_VERTEX, BufVertex.POSITION_BYTES));
    }

    @Override
    public void upload(BufVertex vertices) {
        count = vertices.getCount();
        hasOpaque = vertices.hasOpaque();
        upload(vertices.toBuffer());
    }

    @Override
    public void upload(DirectBufVertex vertices) {
        count = vertices.count();
        hasOpaque = vertices.hasOpaque();
        upload(vertices.buffer());
    }

    private void upload(ByteBuffer vertices) {
        if (count == 0)
            return;
        uploadVertexBuffer(vertices);
    }

    public void renderPoints(Viewport vp, double factor) {
        renderPoints(vp, factor, 0, count, Transform.get());
    }

    public void renderPoints(Viewport vp, double factor, int first, int toDraw) {
        renderPoints(vp, factor, first, toDraw, Transform.get());
    }

    void renderPoints(Viewport vp, double factor, FloatBuffer mvp) {
        renderPoints(vp, factor, 0, count, mvp);
    }

    private void renderPoints(Viewport vp, double factor, int first, int toDraw, FloatBuffer mvp) {
        if (toDraw == 0)
            return;

        GLSLPointShader.point.use();
        GLSLPointShader.point.bindParams(vp, factor, mvp);

        bind(first * (long) BufVertex.BYTES_PER_VERTEX);

        if (hasOpaque) {
            GLSLPointShader.point.bindOpaquePass(true);
            GL.glDrawArraysInstanced(GL.TRIANGLE_STRIP, 0, 4, toDraw);
        }

        GLSLPointShader.point.bindOpaquePass(false);
        GL.glDepthMask(false);
        GL.glDrawArraysInstanced(GL.TRIANGLE_STRIP, 0, 4, toDraw);
        GL.glDepthMask(true);
    }

}
