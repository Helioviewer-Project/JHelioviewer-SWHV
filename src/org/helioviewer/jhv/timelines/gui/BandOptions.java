package org.helioviewer.jhv.timelines.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JColorChooser;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.gui.CompletionNotifications;
import org.helioviewer.jhv.gui.MainFrame;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.TerminatedFormatterFactory;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.band.Band;

import org.json.JSONObject;

import com.jidesoft.swing.JideButton;

@SuppressWarnings("serial")
class BandOptions extends JPanel {

    BandOptions(Band band) {
        super(new BorderLayout(0, 4));
        setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));

        JButton pickColor = new JButton("Line color", new Icon() {
            private static final int SIZE = 12;

            @Override
            public int getIconWidth() {
                return SIZE;
            }

            @Override
            public int getIconHeight() {
                return SIZE;
            }

            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                g.setColor(band.getDataColor());
                g.fillRect(x, y, SIZE, SIZE);
                g.setColor(Color.DARK_GRAY);
                g.drawRect(x, y, SIZE - 1, SIZE - 1);
            }
        });
        pickColor.setToolTipText("Change line color");
        pickColor.addActionListener(e -> {
            Color newColor = JColorChooser.showDialog(MainFrame.get(), "Choose Line Color", band.getDataColor());
            if (newColor != null) {
                band.setDataColor(newColor);
                pickColor.repaint();
            }
        });

        JFormattedTextField propagationField = new JFormattedTextField(new TerminatedFormatterFactory("%.3f", " days", 0, 28));
        propagationField.setValue(band.getPropagationDelay());
        propagationField.setColumns(10);
        propagationField.addPropertyChangeListener("value", e -> {
            double value = (Double) propagationField.getValue();
            band.setPropagationDelay(value);
        });

        JPanel delayPanel = new JPanel(new BorderLayout(6, 0));
        delayPanel.add(new JLabel("Delay"), BorderLayout.LINE_START);
        delayPanel.add(propagationField, BorderLayout.CENTER);

        // The buttons on one line, the delay below at full width.
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.add(pickColor, BorderLayout.LINE_START);
        buttons.add(getDownloadButton(band), BorderLayout.LINE_END);
        add(buttons, BorderLayout.PAGE_START);
        add(delayPanel, BorderLayout.CENTER);
    }

    private static JideButton getDownloadButton(Band band) {
        JideButton downloadButton = new JideButton(Buttons.download);
        downloadButton.setToolTipText("Download selected layer");
        downloadButton.addActionListener(e -> {
            Path path = Path.of(Directories.DOWNLOADS.getPath(),
                    band.getBandType().getName().replace(' ', '_') + "__" + TimeUtils.formatFilename(System.currentTimeMillis()) + ".json");
            JSONObject jo = band.toJson();

            Task.submitBackground(() -> {
                try (BufferedWriter writer = Files.newBufferedWriter(path)) {
                    jo.write(writer);
                }
                return path.toString();
            }, CompletionNotifications::fileReady, ex -> Log.error("Failed to write JSON", ex));
        });
        return downloadButton;
    }

}
