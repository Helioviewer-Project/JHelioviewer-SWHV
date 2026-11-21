package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;

import org.helioviewer.jhv.layers.ViewpointLayer;
import org.helioviewer.jhv.layers.viewpoint.SpaceObjectElement;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptions;

@SuppressWarnings("serial")
final class ViewpointLayerOptionsPanel extends JPanel {

    private final ViewpointLayer layer;
    private final ViewpointLayerOptionsExpertPanel locationPanel;
    private final ViewpointLayerOptionsExpertPanel equatorialPanel;
    private final JComboBox<ViewpointLayerOptions.CameraMode> modeBox = new JComboBox<>(ViewpointLayerOptions.CameraMode.values());

    ViewpointLayerOptionsPanel(ViewpointLayer _layer) {
        layer = _layer;
        locationPanel = new ViewpointLayerOptionsExpertPanel(layer.getOptions().getLocationOptions(), modeBox::repaint);
        equatorialPanel = new ViewpointLayerOptionsExpertPanel(layer.getOptions().getEquatorialOptions(), modeBox::repaint);
        setLayout(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));

        modeBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focused) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, selected, focused);
                if (index == -1 && value instanceof ViewpointLayerOptions.CameraMode mode)
                    label.setText(modeText(mode));
                return label;
            }
        });
        modeBox.setSelectedItem(layer.getCameraMode());
        modeBox.addActionListener(e -> {
            if (modeBox.getSelectedItem() instanceof ViewpointLayerOptions.CameraMode mode)
                layer.setCameraMode(mode);
        });

        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        JLabel modeLabel = new JLabel("Viewpoint");
        modeLabel.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        modeLabel.setLabelFor(modeBox);
        add(modeLabel, c);
        c.gridy++;
        add(modeBox, c);
        c.gridy++;
        add(locationPanel, c);
        add(equatorialPanel, c);
        refreshMode();
    }

    private String modeText(ViewpointLayerOptions.CameraMode mode) {
        if (mode == ViewpointLayerOptions.CameraMode.Location) {
            for (SpaceObjectElement element : layer.getOptions().getLocationOptions().getContainer().getElements()) {
                if (element.isSelected())
                    return "Location: " + element;
            }
        }
        return mode.toString();
    }

    void refreshMode() {
        ViewpointLayerOptions.CameraMode mode = layer.getCameraMode();
        modeBox.setSelectedItem(mode);
        locationPanel.setVisible(mode == ViewpointLayerOptions.CameraMode.Location);
        equatorialPanel.setVisible(mode == ViewpointLayerOptions.CameraMode.Heliosphere);
        revalidate();
        repaint();
    }

}
