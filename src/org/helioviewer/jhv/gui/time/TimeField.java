package org.helioviewer.jhv.gui.time;

import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;

import javax.swing.JTextField;
import javax.swing.Popup;
import javax.swing.PopupFactory;

import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.io.TimeParser;
import org.helioviewer.jhv.io.TimeSelector;
import org.helioviewer.jhv.time.TimeUtils;

import com.jidesoft.swing.JideButton;

@SuppressWarnings("serial")
class TimeField extends JTextField {

    private final Runnable onChange;
    private long selectedTime = System.currentTimeMillis();

    private final CalendarPicker calendarPicker = new CalendarPicker(this::hidePopup);
    private final JideButton calendarButton = new JideButton(Buttons.calendar);
    private Popup calPopup = null;

    TimeField(String tip, Runnable _onChange) {
        onChange = _onChange;
        calendarButton.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                hidePopup();
            }
        });
        calendarButton.addActionListener(e -> {
            if (calPopup == null) {
                calendarButton.requestFocus();
                showPopup();
            } else {
                hidePopup();
            }
        });
        calendarButton.setMargin(new Insets(0, 0, 0, 0));
        calendarPicker.setPreferredSize(calendarPicker.getMinimumSize());
        calendarButton.setToolTipText(tip);

        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                setTimeFromText();
            }
        });
        addActionListener(e -> transferFocus()); // Enter commits the text via focus loss
        addMouseWheelListener(e -> {
            int rotation = e.getWheelRotation();
            if (!isEnabled() || calPopup != null || rotation == 0)
                return;
            // yyyy-MM-ddTHH:mm:ss: 0 for the year to 5 for the seconds, also past the end
            int part = Math.clamp((viewToModel2D(e.getPoint()) - 2) / 3, 0, 5);
            setTimeFromText(); // as a spinner, commits a changed draft before stepping
            commitTime(TimeSelector.step(getTime(), part, rotation < 0 ? 1 : -1));
        });
        putClientProperty("JTextField.trailingComponent", calendarButton); // FlatLaf 2 feature
        setToolTipText(tip);
    }

    // Opens a new popup window where the user can select a date
    private void showPopup() {
        // set up the popup content
        calendarPicker.setTime(getTime());

        // get position for popup
        int x = getLocationOnScreen().x;
        int y = getLocationOnScreen().y + getSize().height;

        // create popup
        PopupFactory factory = PopupFactory.getSharedInstance();
        calPopup = factory.getPopup(calendarButton, calendarPicker, x, y);
        calPopup.show();

        calendarPicker.resizeSelectionPanel();

        // correct position of popup when it does not fit into screen area
        Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
        Dimension pickerSize = calendarPicker.getSize();
        x = x + pickerSize.width > screenSize.width ? screenSize.width - pickerSize.width : x;
        x = Math.max(x, 0);
        y = y + pickerSize.height > screenSize.height ? getLocationOnScreen().y - pickerSize.height : y;
        y = Math.max(y, 0);

        calPopup.hide();

        // show popup
        calPopup = factory.getPopup(calendarButton, calendarPicker, x, y);
        calPopup.show();
    }

    private void hidePopup() {
        if (calPopup != null) {
            calPopup.hide();
            calPopup = null;
            commitTime(calendarPicker.getTime());
        }
    }

    private void setTimeFromText() {
        String text = getText();
        if (text != null) // satisfy coverity
            commitTime(TimeParser.optParse(text, getTime()));
    }

    private void commitTime(long time) {
        long old = selectedTime;
        setTime(time);
        if (selectedTime != old)
            onChange.run();
    }

    void setTime(long time) {
        if (time >= TimeUtils.MINIMAL_TIME.milli && time <= TimeUtils.MAXIMAL_TIME.milli)
            selectedTime = TimeUtils.floorSec(time);
        setText(TimeUtils.formatShort(getTime()));
    }

    long getTime() {
        return selectedTime;
    }

}
