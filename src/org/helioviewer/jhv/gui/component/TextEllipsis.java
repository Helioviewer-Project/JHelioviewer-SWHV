package org.helioviewer.jhv.gui.component;

import java.awt.FontMetrics;
import java.text.BreakIterator;

public final class TextEllipsis {

    private TextEllipsis() {
    }

    public static String middle(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width)
            return text;
        String ellipsis = "…";
        if (metrics.stringWidth(ellipsis) > width)
            return "";

        BreakIterator characters = BreakIterator.getCharacterInstance();
        characters.setText(text);
        int left = characters.preceding((text.length() + 1) / 2);
        int right = characters.next();
        while (true) {
            String clipped = text.substring(0, left).stripTrailing() + ellipsis + text.substring(right).stripLeading();
            if (metrics.stringWidth(clipped) <= width)
                return clipped;
            if (left > 0)
                left = characters.preceding(left);
            if (right < text.length())
                right = characters.following(right);
        }
    }

    public static String end(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width)
            return text;
        String ellipsis = "…";
        if (metrics.stringWidth(ellipsis) > width)
            return "";

        BreakIterator characters = BreakIterator.getCharacterInstance();
        characters.setText(text);
        int end = characters.last();
        while (end > 0) {
            end = characters.previous();
            String clipped = text.substring(0, end).stripTrailing() + ellipsis;
            if (metrics.stringWidth(clipped) <= width)
                return clipped;
        }
        return ellipsis;
    }

}
