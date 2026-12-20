package org.helioviewer.jhv.base;

import org.helioviewer.jhv.app.DisplaySettings;

// Packed 0xAARRGGBB colors (0 means no color).
public enum Colors {

    Red("Red", rgb(255, 0, 0)),
    Green("Green", rgb(0, 255, 0)),
    ReducedGreen("Reduced Green", rgb(100, 175, 100)),
    Blue("Blue", rgb(0, 0, 255)),
    Yellow("Yellow", rgb(255, 255, 0)),
    Orange("Orange", rgb(255, 200, 0)),
    Cyan("Cyan", rgb(0, 255, 255)),
    Magenta("Magenta", rgb(255, 0, 255)),
    Pink("Pink", rgb(255, 175, 175)),
    White("White", rgb(255, 255, 255)),
    Black("Black", rgb(0, 0, 0)),
    Gray("Gray", rgb(128, 128, 128)),
    DarkGray("Dark Gray", rgb(64, 64, 64)),
    LightGray("Light Gray", rgb(192, 192, 192));

    private final String displayName;
    private final int argb;
    private final byte[] bytes;

    Colors(String _displayName, int _argb) {
        displayName = _displayName;
        argb = _argb;
        bytes = bytes(_argb);
    }

    public int argb() {
        return argb;
    }

    public byte[] bytes() {
        return bytes;
    }

    public byte[] bytes(double alpha) {
        return alpha == 1 ? bytes : bytes(argb, alpha);
    }

    @Override
    public String toString() {
        return displayName;
    }

    public static int rgb(int r, int g, int b) {
        return 0xFF000000 | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    public static int red(int argb) {
        return (argb >>> 16) & 0xFF;
    }

    public static int green(int argb) {
        return (argb >>> 8) & 0xFF;
    }

    public static int blue(int argb) {
        return argb & 0xFF;
    }

    public static int alpha(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    public static Colors parse(String serializedName) {
        return parse(serializedName, Blue);
    }

    public static Colors parse(String serializedName, Colors fallback) {
        String normalized = "grey".equalsIgnoreCase(serializedName) ? "gray" : serializedName;
        for (Colors color : values()) {
            if (color.name().equalsIgnoreCase(normalized))
                return color;
        }
        return fallback;
    }

    public static byte[] bytes(int argb) {
        return bytes(red(argb), green(argb), blue(argb));
    }

    public static byte[] bytes(int argb, double alpha) {
        return new byte[]{(byte) (red(argb) * alpha), (byte) (green(argb) * alpha), (byte) (blue(argb) * alpha), (byte) (255 * alpha)};
    }

    public static byte[] bytes(int r, int g, int b) {
        return bytes(r, g, b, 255);
    }

    public static byte[] bytes(int r, int g, int b, int a) {
        return new byte[]{(byte) (r * a / 255f), (byte) (g * a / 255f), (byte) (b * a / 255f), (byte) a};
    }

    public static float[] floats(int argb, double alpha) {
        return new float[]{(float) (red(argb) * alpha / 255), (float) (green(argb) * alpha / 255), (float) (blue(argb) * alpha / 255), (float) alpha};
    }

    public static float[] fade(float[] color, double alpha) {
        if (alpha == 1)
            return color;
        return new float[]{(float) (color[0] * alpha), (float) (color[1] * alpha), (float) (color[2] * alpha), (float) (color[3] * alpha)};
    }

    public static int parseColor(String value) {
        return value.startsWith("#") ? 0xFF000000 | Integer.decode(value) : parse(value).argb;
    }

    public static final byte[] Null = {0, 0, 0, 0};

    public static final float[] WhiteFloat = {1, 1, 1, 1};
    public static final float[] LightGrayFloat = {.75f, .75f, .75f, 1};
    public static final float[] MiddleGrayFloat = {.5f, .5f, .5f, 1};

    private static final int[] brightColors = {
            rgb(78, 121, 167),   // steel blue
            rgb(242, 142, 43),   // orange
            rgb(89, 161, 79),    // green
            rgb(196, 58, 250),   // purple
            rgb(237, 77, 78),    // red
            rgb(118, 183, 178),  // teal
            rgb(255, 209, 102),  // gold
            rgb(175, 122, 161),  // mauve
            rgb(190, 190, 190),  // gray
            rgb(142, 186, 229),  // light blue
            rgb(196, 156, 148),  // tan
            rgb(247, 182, 210),  // pink
            rgb(158, 218, 160),  // light green
            rgb(255, 187, 120),  // peach
            rgb(219, 219, 141),  // olive
            rgb(140, 158, 162),  // slate
            rgb(255, 124, 168),  // salmon
            rgb(100, 181, 246),  // sky blue
            rgb(192, 137, 54),   // brown
            rgb(200, 200, 100),  // lime
            rgb(232, 135, 192),  // orchid
            rgb(148, 216, 232),  // cyan
    };

    private static final int[] darkColors = {
            rgb(55, 90, 127),    // darker steel blue
            rgb(192, 104, 21),   // darker orange
            rgb(57, 130, 49),    // darker green
            rgb(152, 36, 200),   // darker purple
            rgb(192, 48, 49),    // darker red
            rgb(76, 143, 138),   // darker teal
            rgb(200, 160, 52),   // darker gold
            rgb(131, 82, 121),   // darker mauve
            rgb(140, 140, 140),  // darker gray
            rgb(98, 146, 199),   // darker light blue
            rgb(156, 116, 108),  // darker tan
            rgb(197, 132, 160),  // darker pink
            rgb(108, 168, 110),  // darker light green
            rgb(205, 137, 70),   // darker peach
            rgb(169, 169, 91),   // darker olive
            rgb(98, 118, 122),   // darker slate
            rgb(195, 74, 118),   // darker salmon
            rgb(50, 131, 206),   // darker sky blue
            rgb(142, 97, 24),    // darker brown
            rgb(150, 150, 50),   // darker lime
            rgb(182, 85, 142),   // darker orchid
            rgb(98, 168, 182),   // darker cyan
    };

    public static class Data {

        private final int[] colors;
        private int next;

        public Data() {
            colors = switch (DisplaySettings.getUITheme()) {
                case Dark -> brightColors;
                case Light -> darkColors;
            };
        }

        public int getNextColor() {
            int color = colors[next++];
            if (next == colors.length)
                next = 0;
            return color;
        }
    }

}
