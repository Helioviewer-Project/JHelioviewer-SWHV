package org.helioviewer.jhv.opengl;

import java.util.List;

import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.Viewport;

public final class GLText {
    public static final float[] SHADOW_COLOR = {0.1f, 0.1f, 0.1f, 0.75f};
    public static final int SHADOW_OFFSET_X = 2;
    public static final int SHADOW_OFFSET_Y = -2;
    private static final int FLOAT_TEXT_SIZE = 14;
    private static final float FLOAT_TEXT_LINE_HEIGHT = 1.1f;

    private static SdfTextRenderer renderer;

    public static SdfTextRenderer renderer() {
        if (renderer == null)
            renderer = new SdfTextRenderer();
        return renderer;
    }

    static void dispose() {
        SdfTextRenderer current = renderer;
        if (current != null) {
            renderer = null;
            current.dispose();
        }
    }

    public static void drawTextFloat(Viewport vp, List<String> lines, int x, int y) {
        if (lines.isEmpty())
            return;

        SdfTextRenderer renderer = renderer();
        float pixelScale = Display.getRenderPixelsPerPoint();
        int textSize = (int) (FLOAT_TEXT_SIZE * pixelScale);
        float textScaleFactor = textSize / renderer.getFontSize();
        int lineStep = (int) (textSize * FLOAT_TEXT_LINE_HEIGHT);
        float shadowX = SHADOW_OFFSET_X * pixelScale;
        float shadowY = SHADOW_OFFSET_Y * pixelScale;

        float width = 0;
        float lastDescent = 0;
        for (String line : lines) {
            SdfTextRenderer.LineMetrics metrics = renderer.measureLine(line);
            width = Math.max(width, metrics.width() * textScaleFactor);
            lastDescent = metrics.descent() * textScaleFactor;
        }
        float rightExtent = width + shadowX;
        float bottomExtent = (lines.size() - 1) * lineStep + lastDescent - shadowY;

        int textX = Math.max(0, x);
        int textY = Math.max(textSize, y);
        if (textX + rightExtent > vp.width)
            textX = Math.max(0, (int) (vp.width - rightExtent));
        if (textY + bottomExtent > vp.height)
            textY = Math.max(textSize, (int) (vp.height - bottomExtent));

        int baselineTop = vp.height - textY;
        renderer.beginRendering(vp.width, vp.height);
        renderer.setColor(SHADOW_COLOR);
        int baselineY = baselineTop;
        for (String line : lines) {
            renderer.draw(line, textX + shadowX, baselineY + shadowY, 0, textScaleFactor);
            baselineY -= lineStep;
        }
        renderer.setColor(Colors.LightGrayFloat);
        baselineY = baselineTop;
        for (String line : lines) {
            renderer.draw(line, textX, baselineY, 0, textScaleFactor);
            baselineY -= lineStep;
        }
        renderer.endRendering();
    }

    private GLText() {}
}
