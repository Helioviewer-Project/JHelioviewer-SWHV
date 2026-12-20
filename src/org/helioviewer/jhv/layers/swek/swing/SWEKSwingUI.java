package org.helioviewer.jhv.layers.swek.swing;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.function.Consumer;

import org.helioviewer.jhv.event.RelatedEvents;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.gui.AwtInputAdapter;
import org.helioviewer.jhv.gui.MainFrame;
import org.helioviewer.jhv.input.PointerEvent;
import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.timelines.EventTimelineLayer;

// Swing side of SWEK: event information windows and the canvas cursor.
public final class SWEKSwingUI implements SWEKLayer.CanvasUi, EventTimelineLayer.Ui {

    private static final Cursor handCursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
    private static final int xOffset = 12;
    private static final int yOffset = 12;

    private Cursor lastCursor;

    private SWEKSwingUI() {}

    public static void install() {
        SWEKSwingUI ui = new SWEKSwingUI();
        SWEKLayer.setUi(ui);
        EventTimelineLayer.INSTANCE.setUi(ui);
    }

    private void showInformation(RelatedEvents related, SolarEvent event, Consumer<SWEKEventInformationDialog> position) {
        SWEKEventInformationDialog dialog = new SWEKEventInformationDialog(this, related, event);
        dialog.pack();
        position.accept(dialog);
        dialog.setVisible(true);
    }

    void open(RelatedEvents related, SolarEvent event) {
        showInformation(related, event, _ -> {});
    }

    @Override
    public void open(RelatedEvents related, SolarEvent event, int screenX, int screenY) {
        showInformation(related, event, dialog -> dialog.setLocation(screenX, screenY));
    }

    @Override
    public void open(RelatedEvents related, SolarEvent event, PointerEvent e) {
        showInformation(related, event, dialog -> {
            Component canvas = MainFrame.getRenderComponent();
            dialog.setLocation(calcWindowPosition(new Rectangle(canvas.getLocationOnScreen(), canvas.getSize()), AwtInputAdapter.toAwtPoint(e), dialog.getWidth(), dialog.getHeight()));
        });
        MainFrame.getRenderComponent().setCursor(handCursor);
    }

    @Override
    public void setHand(boolean hand) {
        Component canvas = MainFrame.getRenderComponent();
        Cursor cursor = canvas.getCursor();
        if (handCursor != cursor)
            lastCursor = cursor;
        canvas.setCursor(hand ? handCursor : lastCursor != null ? lastCursor : Cursor.getDefaultCursor());
    }

    // The canvas bounds on screen; p is relative to the canvas.
    public static Point calcWindowPosition(Rectangle canvas, Point p, int hekWidth, int hekHeight) {
        int compWidth = canvas.width;
        int compHeight = canvas.height;
        int compLocX = canvas.x;
        int compLocY = canvas.y;

        boolean yCoordInMiddle = false;
        int yCoord;
        if (p.y + hekHeight + yOffset < compHeight) {
            yCoord = p.y + compLocY + yOffset;
        } else {
            yCoord = p.y + compLocY - hekHeight - yOffset;
            if (yCoord < compLocY) {
                yCoord = compLocY + compHeight - hekHeight;
                if (yCoord < compLocY) {
                    yCoord = compLocY;
                }
                yCoordInMiddle = true;
            }
        }

        int xCoord;
        if (p.x + hekWidth + xOffset < compWidth) {
            xCoord = p.x + compLocX + xOffset;
        } else {
            xCoord = p.x + compLocX - hekWidth - xOffset;
            if (xCoord < compLocX && !yCoordInMiddle) {
                xCoord = compLocX + compWidth - hekWidth;
            }
        }

        return new Point(xCoord, yCoord);
    }

}
