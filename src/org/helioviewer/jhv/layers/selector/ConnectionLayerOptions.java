package org.helioviewer.jhv.layers.selector;

import java.awt.FileDialog;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.File;
import java.net.URI;
import java.util.function.BiConsumer;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.MainFrame;
import org.helioviewer.jhv.layers.ConnectionLayer;
import org.helioviewer.jhv.layers.connect.LoadConnectivity;
import org.helioviewer.jhv.layers.connect.LoadFootpoint;
import org.helioviewer.jhv.layers.connect.LoadHCS;

@SuppressWarnings("serial")
final class ConnectionLayerOptions extends JPanel {

    ConnectionLayerOptions(ConnectionLayer layer) {
        super(new GridLayout(0, 2, 4, 4));
        setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        JButton connectivityBtn = new JButton("Connectivity");
        connectivityBtn.addActionListener(e -> load(layer, LoadConnectivity::submit));

        JButton hcsBtn = new JButton("HCS");
        hcsBtn.addActionListener(e -> load(layer, LoadHCS::submit));

        JButton footpointBtn = new JButton("Footpoint");
        footpointBtn.addActionListener(e -> load(layer, LoadFootpoint::submit));

        JButton clearBtn = new JButton("Clear all");
        clearBtn.addActionListener(e -> layer.clear());

        for (JButton button : new JButton[]{connectivityBtn, hcsBtn, footpointBtn, clearBtn}) {
            button.setMargin(new Insets(2, 4, 2, 4));
            button.setRequestFocusEnabled(false);
            add(button);
        }
    }

    private void load(ConnectionLayer layer, BiConsumer<URI, ConnectionLayer> consumer) {
        FileDialog fileDialog = new FileDialog(MainFrame.get(), "Choose a file", FileDialog.LOAD);
        File[] fileNames;
        try {
            fileDialog.setMultipleMode(false);
            fileDialog.setVisible(true);
            fileNames = fileDialog.getFiles();
        } finally {
            fileDialog.dispose();
        }
        if (fileNames.length > 0 && fileNames[0].isFile())
            consumer.accept(fileNames[0].toURI(), layer);
    }

}
