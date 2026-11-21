package org.helioviewer.jhv.gui.component;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.Objects;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.DefaultCaret;

import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.gui.Actions;
import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.Interfaces;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.UITimer;
import org.helioviewer.jhv.movie.ExportFormat;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.opengl.GLRenderer;
import org.helioviewer.jhv.time.JHVTime;

import com.jidesoft.popup.JidePopup;
import com.jidesoft.swing.JideButton;
import com.jidesoft.swing.JideToggleButton;
import com.jidesoft.utils.PortingUtils;

@SuppressWarnings("serial")
public class MoviePanel extends JPanel implements Player.StatusListener, ExportMovie.StatusListener, ViewState.PlaybackConfigListener, ViewState.RecordingConfigListener, Interfaces.LazyComponent {

    private static final int FRAME_HOLD_REPEAT_MS = 125;

    private static final class TimestampField extends JTextField {

        private boolean dirty;

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            // Keep one extra pixel beyond Swing's caret margin to prevent horizontal scrolling.
            size.width++;
            return size;
        }

        // Timestamps have constant width, updates need no relayout.
        @Override
        public void revalidate() {}

        // Swing's scroll model can request another repaint during painting.
        @Override
        public void repaint(long delay, int x, int y, int width, int height) {
            if (isFocusOwner())
                super.repaint(delay, x, y, width, height);
            else
                dirty = true;
        }

        private void flushRepaint() {
            if (dirty) {
                dirty = false;
                super.repaint(0L, 0, 0, getWidth(), getHeight());
            }
        }
    }

    private final TimestampField programTime = new TimestampField();
    private long displayedTime = Long.MIN_VALUE;

    private final JideButton playButton;

    private final JideToggleButton recordButton;

    private final JHVSpinner speedSpinner;
    private final JComboBox<ViewState.PlaybackSpeedUnit> speedUnitComboBox;
    private final JComboBox<Player.AdvanceMode> advanceModeComboBox;
    private final JRadioButton loopButton;
    private final JRadioButton shotButton;
    private final JRadioButton freeButton;
    private final JComboBox<ViewState.RecordingSize> recordSizeComboBox;
    private final JComboBox<ExportFormat> formatComboBox;

    private final FormPanel optionsPanel = new FormPanel();

    private static MoviePanel instance;

    public static MoviePanel getInstance() {
        return instance == null ? instance = new MoviePanel() : instance;
    }

    private MoviePanel() {
        setLayout(new BorderLayout(8, 0));
        setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        programTime.setFont(UIGlobals.uiFontMonoSmall);
        programTime.setEditable(false);
        programTime.setOpaque(false);
        programTime.setBorder(BorderFactory.createEmptyBorder());
        programTime.setHorizontalAlignment(JTextField.RIGHT);
        programTime.setToolTipText("Program time");
        // Timestamp updates must not move the caret.
        ((DefaultCaret) programTime.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        lazyRepaint();
        UITimer.register(this);

        // Time slider
        TimeSlider timeSlider = new TimeSlider(0, 0, 0);

        // Control buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        Font buttonFont = Buttons.getMaterialFont(18);
        Font stepFont = Buttons.getMaterialFont(14);

        JideButton prevFrameButton = new JideButton(Buttons.stepBackward);
        prevFrameButton.setFont(stepFont);
        prevFrameButton.setToolTipText("Step to previous frame");
        prevFrameButton.addActionListener(Actions.PREVIOUS_FRAME);
        HoldRepeat.install(prevFrameButton, FRAME_HOLD_REPEAT_MS);
        buttonPanel.add(prevFrameButton);

        playButton = new JideButton(Buttons.play);
        playButton.setFont(buttonFont);
        playButton.setToolTipText("Play movie");
        playButton.addActionListener(Actions.PLAY_PAUSE);
        buttonPanel.add(playButton);

        JideButton nextFrameButton = new JideButton(Buttons.stepForward);
        nextFrameButton.setFont(stepFont);
        nextFrameButton.setToolTipText("Step to next frame");
        nextFrameButton.addActionListener(Actions.NEXT_FRAME);
        HoldRepeat.install(nextFrameButton, FRAME_HOLD_REPEAT_MS);
        buttonPanel.add(nextFrameButton);

        Dimension stepTargetSize = playButton.getPreferredSize();
        prevFrameButton.setPreferredSize(stepTargetSize);
        nextFrameButton.setPreferredSize(stepTargetSize);

        recordButton = new JideToggleButton(Buttons.record);
        recordButton.setFont(buttonFont);
        recordButton.setToolTipText("Record movie");
        recordButton.addActionListener(Actions.RECORD);
        buttonPanel.add(recordButton);

        JideToggleButton optionsButton = new JideToggleButton(Buttons.settings);
        optionsButton.setFont(buttonFont);
        optionsButton.setToolTipText("Playback and recording options");
        buttonPanel.add(optionsButton);

        // Current frame number
        JComponent frameNumberPanel = timeSlider.getFrameNumberPanel();
        JPanel positionPanel = new JPanel(new BorderLayout(4, 0));
        positionPanel.add(frameNumberPanel, BorderLayout.CENTER);
        positionPanel.add(programTime, BorderLayout.LINE_END);

        speedSpinner = new JHVSpinner(ViewState.playbackData().speed(), ViewState.PLAYBACK_SPEED_MIN, ViewState.PLAYBACK_SPEED_MAX, 1);
        speedSpinner.setToolTipText("Maximum " + ViewState.PLAYBACK_SPEED_MAX + " fps");
        speedSpinner.addChangeListener(e -> updatePlaybackConfig());

        speedUnitComboBox = new JComboBox<>(ViewState.PlaybackSpeedUnit.values());
        speedUnitComboBox.addActionListener(e -> updatePlaybackConfig());
        advanceModeComboBox = new JComboBox<>(new Player.AdvanceMode[]{Player.AdvanceMode.Loop, Player.AdvanceMode.Stop, Player.AdvanceMode.Swing});
        advanceModeComboBox.addActionListener(e -> ViewState.setPlaybackAdvanceMode((Player.AdvanceMode) advanceModeComboBox.getSelectedItem()));

        optionsPanel.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));

        loopButton = new JRadioButton(ViewState.RecordingMode.LOOP.toString());
        shotButton = new JRadioButton(ViewState.RecordingMode.SHOT.toString());
        freeButton = new JRadioButton(ViewState.RecordingMode.FREE.toString());

        ButtonGroup group = new ButtonGroup();
        group.add(loopButton);
        group.add(shotButton);
        group.add(freeButton);

        loopButton.addActionListener(e -> ViewState.setRecordingMode(ViewState.RecordingMode.LOOP));
        shotButton.addActionListener(e -> ViewState.setRecordingMode(ViewState.RecordingMode.SHOT));
        freeButton.addActionListener(e -> ViewState.setRecordingMode(ViewState.RecordingMode.FREE));

        recordSizeComboBox = new JComboBox<>(ViewState.RecordingSize.values());
        recordSizeComboBox.addActionListener(e -> ViewState.setRecordingSize((ViewState.RecordingSize) recordSizeComboBox.getSelectedItem()));

        formatComboBox = new JComboBox<>(ExportFormat.values());
        formatComboBox.setSelectedItem(ExportFormat.fromSettings());
        formatComboBox.addActionListener(e -> Settings.setProperty("video.format", ((ExportFormat) Objects.requireNonNull(formatComboBox.getSelectedItem())).name()));

        JLabel playbackHeading = new JLabel("Playback");
        playbackHeading.setFont(UIGlobals.uiFontBold);
        optionsPanel.addWideRow("", playbackHeading);
        optionsPanel.addRow("", speedSpinner, speedUnitComboBox, new JLabel("At end"), advanceModeComboBox);
        optionsPanel.addWideRow("", new JSeparator());
        JLabel recordingHeading = new JLabel("Recording");
        recordingHeading.setFont(UIGlobals.uiFontBold);
        optionsPanel.addWideRow("", recordingHeading);
        optionsPanel.addRow("", loopButton, shotButton, freeButton);
        optionsPanel.addRow("", new JLabel("Size"), recordSizeComboBox, new JLabel("Format"), formatComboBox);

        JidePopup optionsPopup = new JidePopup() {
            // Above the owner, kept on its screen.
            @Override
            protected Point getPopupLocation(Point point, Dimension size, Component owner) {
                return PortingUtils.containsInScreenBounds(owner, new Rectangle(point.x, point.y - size.height, size.width, size.height), true).getLocation();
            }
        };
        optionsPopup.setResizable(false);
        optionsPopup.setDefaultFocusComponent(((JHVSpinner.DefaultEditor) speedSpinner.getEditor()).getTextField());
        optionsPopup.addExcludedComponent(optionsButton);
        optionsPopup.add(optionsPanel);
        optionsPopup.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {}

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                optionsButton.setSelected(false);
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {}
        });
        // Hiding clears the popup owner.
        optionsButton.addActionListener(e -> {
            if (optionsButton.isSelected())
                optionsPopup.showPopup(optionsButton);
            else
                optionsPopup.hidePopup();
        });

        add(buttonPanel, BorderLayout.LINE_START);
        add(timeSlider, BorderLayout.CENTER);
        add(positionPanel, BorderLayout.LINE_END);

        Player.addStatusListener(this);
        ExportMovie.addStatusListener(this);
        ViewState.addPlaybackConfigListener(this);
        ViewState.addRecordingConfigListener(this);
    }

    @Override
    public void lazyRepaint() {
        JHVTime time = GLRenderer.getDisplayedViewpoint().time;
        if (displayedTime != time.milli) {
            displayedTime = time.milli;
            int selectionStart = programTime.getSelectionStart();
            int selectionEnd = programTime.getSelectionEnd();
            programTime.setText(time.toString());
            if (selectionStart != selectionEnd)
                programTime.select(selectionStart, selectionEnd);
        }
        programTime.flushRepaint();
    }

    private void updatePlaybackConfig() {
        int speed = ((Number) speedSpinner.getValue()).intValue();
        ViewState.PlaybackSpeedUnit unit = (ViewState.PlaybackSpeedUnit) speedUnitComboBox.getSelectedItem();
        if (unit == null)
            return;
        ViewState.setPlaybackSpeed(speed, unit);
    }

    @Override
    public void movieStatusChanged() {
        boolean playing = Player.isPlaying();

        if (playing) {
            playButton.setText(Buttons.pause);
            playButton.setToolTipText("Pause movie");
        } else {
            playButton.setText(Buttons.play);
            playButton.setToolTipText("Play movie");
        }
    }

    @Override
    public void recordingStatusChanged() {
        boolean recording = ExportMovie.isRecording();
        if (recordButton.isSelected() != recording)
            recordButton.setSelected(recording);
        recordButton.setForeground(recording ? Color.RED : new Color(0x800000));
        ComponentUtils.setEnabled(optionsPanel, !recording);
        updateFormatEnabled();
    }

    private void updateFormatEnabled() {
        boolean screenshot = ViewState.recordingData().mode() == ViewState.RecordingMode.SHOT;
        formatComboBox.setEnabled(!screenshot && !ExportMovie.isRecording());
        formatComboBox.setToolTipText(screenshot ? "Screenshots are saved as PNG" : null);
    }

    @Override
    public void playbackConfigChanged() {
        ViewState.PlaybackData playbackData = ViewState.playbackData();

        if (advanceModeComboBox.getSelectedItem() != playbackData.advanceMode())
            advanceModeComboBox.setSelectedItem(playbackData.advanceMode());

        int speed = playbackData.speed();
        // Do not call speedSpinner.getValue() here: JHVSpinner commits editor text on read,
        // and this passive UI sync must not force-commit an in-progress edit.
        Number spinnerSpeed = ((SpinnerNumberModel) speedSpinner.getModel()).getNumber();
        if (spinnerSpeed.intValue() != speed)
            speedSpinner.setValue(speed);

        if (speedUnitComboBox.getSelectedItem() != playbackData.speedUnit())
            speedUnitComboBox.setSelectedItem(playbackData.speedUnit());
    }

    @Override
    public void recordingConfigChanged() {
        ViewState.RecordingData recordingData = ViewState.recordingData();
        switch (recordingData.mode()) {
            case LOOP -> loopButton.setSelected(true);
            case SHOT -> shotButton.setSelected(true);
            case FREE -> freeButton.setSelected(true);
        }
        if (recordSizeComboBox.getSelectedItem() != recordingData.size())
            recordSizeComboBox.setSelectedItem(recordingData.size());
        updateFormatEnabled();
    }

}
