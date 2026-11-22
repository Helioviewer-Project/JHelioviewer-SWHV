package org.helioviewer.jhv.layers.pfss;

import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.opengl.BufVertex;

public final class PfssLine {

    public static final int MAX_DETAIL = 8;
    public static final double MIN_RADIUS = 1.1;
    public static final double MAX_RADIUS = 2.5;

    private static final byte[] openFieldColor = Colors.Red.bytes();
    private static final byte[] insideFieldColor = Colors.Blue.bytes();

    private static void computeBrightColor(float b, boolean whiteBackground, byte[] brightColor) {
        byte midpoint = whiteBackground ? 0 : (byte) 255;
        float t = Math.abs(b);
        byte strong = mix(midpoint, (byte) 255, t);
        byte weak = mix(midpoint, (byte) 0, t);
        brightColor[0] = b > 0 ? strong : weak;
        brightColor[1] = weak;
        brightColor[2] = b > 0 ? weak : strong;
        brightColor[3] = (byte) 255;
    }

    private static byte mix(byte from, byte to, float t) {
        return (byte) ((from & 0xFF) + t * ((to & 0xFF) - (from & 0xFF)));
    }

    private static int vertexCount(PfssLoader.Data data, int detail) {
        int points = data.points();
        int lines = data.lineX().length / points;
        int selectedLines = 0;
        for (int line = 0; line < lines; line++) {
            if (included(line, detail))
                selectedLines++;
        }
        return selectedLines * (points + 2);
    }

    private static boolean included(int line, int detail) {
        return line % (MAX_DETAIL + 1) <= detail;
    }

    public static BufVertex build(PfssLoader.Data data, int detail, boolean fixedColor, double radius, boolean whiteBackground) {
        BufVertex vexBuf = new BufVertex(vertexCount(data, detail));
        float[] lineX = data.lineX();
        float[] lineY = data.lineY();
        float[] lineZ = data.lineZ();
        float[] lineS = data.lineS();
        int points = data.points();
        int nlines = lineX.length / points;

        byte[] loopColor = whiteBackground ? Colors.Black.bytes() : Colors.White.bytes();
        byte[] oneColor = loopColor;
        byte[] brightColor = new byte[4];

        for (int j = 0; j < nlines; j++) {
            if (included(j, detail)) {
                for (int i = 0; i < points; i++) {
                    int idx = j * points + i;
                    float x = lineX[idx];
                    float y = lineY[idx];
                    float z = lineZ[idx];
                    double r = Math.sqrt(x * x + y * y + z * z);

                    float b = lineS[idx]; // this can be index in LUT
                    if (!fixedColor)
                        computeBrightColor(b, whiteBackground, brightColor);

                    if (i == 0) {
                        if (fixedColor) {
                            int idxLast = j * points + points - 1;
                            float xo = lineX[idxLast];
                            float yo = lineY[idxLast];
                            float zo = lineZ[idxLast];
                            double ro = Math.sqrt(xo * xo + yo * yo + zo * zo);

                            if (Math.abs(r - ro) < MAX_RADIUS - 1.0 - 0.2) {
                                oneColor = loopColor;
                            } else if (b < 0) {
                                oneColor = insideFieldColor;
                            } else {
                                oneColor = openFieldColor;
                            }
                        }
                    }

                    byte[] color = r > radius ? Colors.Null : (fixedColor ? oneColor : brightColor);
                    if (i == 0)
                        vexBuf.startLine(x, z, -y, 1, color);
                    else
                        vexBuf.putVertex(x, z, -y, 1, color);
                    if (i == points - 1)
                        vexBuf.endLine();
                }
            }
        }
        return vexBuf;
    }

}
