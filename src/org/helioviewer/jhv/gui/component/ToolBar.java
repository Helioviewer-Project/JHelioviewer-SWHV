package org.helioviewer.jhv.gui.component;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.util.EnumMap;
//import java.util.LinkedHashMap;
//import java.util.Map;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JPanel;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.plaf.basic.BasicBorders;

import org.helioviewer.jhv.annotation.AnnotationMode;
import org.helioviewer.jhv.annotation.Annotations;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.MapMode;
import org.helioviewer.jhv.display.interaction.Interaction;
import org.helioviewer.jhv.gui.Actions;
import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.input.InputController;
//import org.helioviewer.jhv.timelines.band.HapiReader;

import com.jidesoft.swing.JideButton;
import com.jidesoft.swing.JideToggleButton;

@SuppressWarnings("serial")
public final class ToolBar extends JToolBar implements ViewState.ModeListener {

    private static final int ZOOM_HOLD_REPEAT_MS = 33;
    private static final int POPUP_SLIDER_WIDTH = 120;
    private static final int SIDEBAR_GAP = 9;

    private static DisplayMode displayMode = DisplayMode.ICONANDTEXT;

    private enum DisplayMode {
        ICONANDTEXT, ICONONLY
    }

    private record ButtonText(String icon, String text, String tip) {
        @Override
        public String toString() {
            return displayMode == DisplayMode.ICONONLY ? icon : icon + "<br/>" + text;
        }
    }

    private final ButtonText ANNOTATION = new ButtonText(Buttons.annotate, "Annotation", "Annotation (Press Shift to draw)");
    private final ButtonText AXIS = new ButtonText(Buttons.axis, "Axis", "Rotate about an axis");
    private final ButtonText DIFFROTATION = new ButtonText(Buttons.diffRotation, "Differential", "Toggle differential rotation");
    private final ButtonText INSPECTOR = new ButtonText(Buttons.inspector, "Inspector", "Hide inspector");
    private final ButtonText MULTIVIEW = new ButtonText(Buttons.multiview, "Multiview", "Multiview");
    private final ButtonText OFFDISK = new ButtonText(Buttons.offDisk, "Corona", "Toggle off-disk corona");
    private final ButtonText PAN = new ButtonText(Buttons.pan, "Pan", "Pan");
    private final ButtonText PROJECTION = new ButtonText(Buttons.projection, "Projection", "Projection");
    private final ButtonText RESETCAMERA = new ButtonText(Buttons.resetCamera, "Reset", "Reset view to default");
    private final ButtonText RESETCAMERAAXIS = new ButtonText(Buttons.resetCameraAxis, "Reset Tilt", "Reset tilt");
    private final ButtonText ROTATE = new ButtonText(Buttons.rotate, "Rotate", "Rotate");
    private final ButtonText ROTATE90 = new ButtonText(Buttons.rotate90, "Rotate 90°", "Rotate view 90°");
    private final ButtonText SIDEBAR = new ButtonText(Buttons.sidebar, "Sidebar", "Hide sidebar");
    private final ButtonText TRACK = new ButtonText(Buttons.track, "Track", "Track solar rotation");
    private final ButtonText ZOOMFIT = new ButtonText(Buttons.zoomFit, "Fit", "Zoom to fit");
    private final ButtonText ZOOMIN = new ButtonText(Buttons.zoomIn, "Zoom In", "Zoom in");
    private final ButtonText ZOOMONE = new ButtonText(Buttons.zoomOne, "1:1", "Zoom to native resolution");
    private final ButtonText ZOOMOUT = new ButtonText(Buttons.zoomOut, "Zoom Out", "Zoom out");

//  private final LinkedHashMap<ButtonText, ActionListener> pluginButtons = new LinkedHashMap<>();

    // Tighter than the FlatLaf toolbar margin of 3 on every side; labels one step smaller than the UI font.
    private static void compact(AbstractButton b) {
        b.setMargin(new Insets(2, 2, 2, 2));
        b.setFont(UIGlobals.uiFontSmall);
    }

    private static JideButton toolButton(ButtonText text) {
        JideButton b = new JideButton(text.toString());
        compact(b);
        b.setToolTipText(text.tip);
        return b;
    }

    private static JMenu toolMenu(ButtonText text) {
        JMenu menu = new JMenu(text.toString());
        compact(menu);
        menu.setBorder(new BasicBorders.MarginBorder());
        menu.setToolTipText(text.tip);
        menu.setFocusable(true);
        menu.registerKeyboardAction(e -> menu.doClick(), KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), JComponent.WHEN_FOCUSED);
        menu.registerKeyboardAction(e -> menu.doClick(), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), JComponent.WHEN_FOCUSED);
        return menu;
    }

    private static JideToggleButton toolToggleButton(ButtonText text) {
        JideToggleButton b = new JideToggleButton(text.toString());
        compact(b);
        b.setToolTipText(text.tip);
        return b;
    }

    private final JComponent sidebar;
    private final JComponent inspector;
    // Centers the inspector toggle on the toolbar row, whose height comes from the separators.
    private final JPanel inspectorBar = new JPanel(new GridBagLayout());
    private final JToolBar centerBar = new JToolBar();
    private final JPanel centerHost = new JPanel(new BorderLayout()) {
        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            size.width += SIDEBAR_GAP;
            return size;
        }

        @Override
        public void doLayout() {
            int preferred = centerBar.getPreferredSize().width;
            // Center between the pane toggles, including the Inspector button's 1 px inset.
            // As space runs out, keep the leading gap and give the remaining width to the buttons.
            int x = Math.max(SIDEBAR_GAP, (getWidth() - preferred + 1) / 2);
            centerBar.setBounds(x, 0, Math.min(preferred, Math.max(0, getWidth() - x)), getHeight());
        }
    };

    public ToolBar(JComponent _sidebar, JComponent _inspector) {
        sidebar = _sidebar;
        inspector = _inspector;
        setLayout(new BoxLayout(this, BoxLayout.LINE_AXIS));
        // A blank pixel at the top as tall as the line at the bottom, so the buttons sit in the middle of the row.
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, getBackground().brighter()),
                BorderFactory.createEmptyBorder(1, 0, 0, 0)));
        inspectorBar.setBorder(getBorder());
        setRollover(true);
        centerHost.setOpaque(false);
        centerHost.add(centerBar, BorderLayout.CENTER);
        centerBar.setLayout(new FlowLayout(FlowLayout.LEADING, 1, 2));
        centerBar.setBorder(BorderFactory.createEmptyBorder());
        centerBar.setFloatable(false);
        centerBar.setRollover(true);

        try {
            displayMode = DisplayMode.valueOf(Settings.getProperty("display.toolbar").toUpperCase());
        } catch (Exception ignore) {}
        setDisplayMode(displayMode);
        setVisible(Boolean.parseBoolean(Settings.getProperty("display.toolbar.visible")));
        inspectorBar.setVisible(isVisible());
        ViewState.addModeListener(this);
    }

    private JideToggleButton coronaButton;
    private JideToggleButton sidebarButton;
    private JideToggleButton inspectorButton;
    private JideToggleButton diffRotationButton;
    private JideToggleButton multiviewButton;
    private final EnumMap<AnnotationMode, JRadioButtonMenuItem> annotationItems = new EnumMap<>(AnnotationMode.class);
    private final EnumMap<MapMode, JRadioButtonMenuItem> projectionItems = new EnumMap<>(MapMode.class);
    private JPanel warpLambdaPanel;
    private JHVSlider warpLambdaSlider;
    private JLabel warpLambdaValue;
    private JideToggleButton trackingButton;

    private void createNewToolBar() {
        annotationItems.clear();
        projectionItems.clear();
        sidebarButton = toolToggleButton(SIDEBAR);
        sidebarButton.setSelected(sidebar.isVisible());
        sidebarButton.setToolTipText(sidebar.isVisible() ? "Hide sidebar" : "Show sidebar");
        sidebarButton.addActionListener(e -> setSidebarVisible(sidebarButton.isSelected()));
        add(Box.createHorizontalStrut(1));
        sidebarButton.setFocusPainted(false);
        sidebarButton.setMaximumSize(sidebarButton.getPreferredSize());
        add(sidebarButton);
        add(centerHost);

        inspectorButton = toolToggleButton(INSPECTOR);
        inspectorButton.setSelected(inspector.isVisible());
        inspectorButton.setToolTipText(inspector.isVisible() ? "Hide inspector" : "Show inspector");
        inspectorButton.addActionListener(e -> setInspectorVisible(inspectorButton.isSelected()));
        inspectorButton.setFocusPainted(false);
        inspectorBar.removeAll();
        GridBagConstraints inspectorConstraints = new GridBagConstraints();
        inspectorConstraints.insets = new Insets(0, 1, 0, 1);
        inspectorBar.add(inspectorButton, inspectorConstraints);

        Interaction.Mode interactionMode = InputController.getMode();
        try {
            interactionMode = Interaction.Mode.valueOf(Settings.getProperty("display.interaction").toUpperCase());
        } catch (Exception ignore) {}

        // As tall as an icon-only button, so separators never set the row height.
        Dimension dim = new Dimension(4, 26);

        // Zoom
        JideButton zoomIn = toolButton(ZOOMIN);
        zoomIn.addActionListener(new Actions.ZoomIn());
        HoldRepeat.install(zoomIn, ZOOM_HOLD_REPEAT_MS);
        JideButton zoomOut = toolButton(ZOOMOUT);
        zoomOut.addActionListener(new Actions.ZoomOut());
        HoldRepeat.install(zoomOut, ZOOM_HOLD_REPEAT_MS);
        JideButton zoomFit = toolButton(ZOOMFIT);
        zoomFit.addActionListener(new Actions.ZoomFit());
        JideButton zoomOne = toolButton(ZOOMONE);
        zoomOne.addActionListener(new Actions.ZoomOneToOne());
        JideButton resetCamera = toolButton(RESETCAMERA);
        resetCamera.addActionListener(new Actions.ResetCamera());
        JideButton resetCameraAxis = toolButton(RESETCAMERAAXIS);
        resetCameraAxis.addActionListener(new Actions.ResetCameraAxis());

        JMenu rotate90Menu = toolMenu(ROTATE90);
        rotate90Menu.add(new Actions.Rotate90Camera("X Axis", "X"));
        rotate90Menu.add(new Actions.Rotate90Camera("Y Axis", "Y"));
        rotate90Menu.add(new Actions.Rotate90Camera("Z Axis", "Z"));

        addButton(zoomIn);
        addButton(zoomOut);
        addButton(zoomFit);
        addButton(zoomOne);
        centerBar.addSeparator(dim);
        addButton(resetCamera);
        addButton(resetCameraAxis);
        addMenu(rotate90Menu);
        centerBar.addSeparator(dim);

        // Interaction
        ButtonGroup group = new ButtonGroup();

        JideToggleButton pan = toolToggleButton(PAN);
        pan.addActionListener(e -> InputController.setMode(Interaction.Mode.PAN));
        JideToggleButton rotate = toolToggleButton(ROTATE);
        rotate.addActionListener(e -> InputController.setMode(Interaction.Mode.ROTATE));
        JideToggleButton axis = toolToggleButton(AXIS);
        axis.addActionListener(e -> InputController.setMode(Interaction.Mode.AXIS));

        group.add(pan);
        group.add(rotate);
        group.add(axis);

        addButton(pan);
        addButton(rotate);
        addButton(axis);
        centerBar.addSeparator(dim);

        switch (interactionMode) {
            case PAN -> pan.setSelected(true);
            case AXIS -> axis.setSelected(true);
            case ROTATE -> rotate.setSelected(true);
        }
        InputController.setMode(interactionMode);

        trackingButton = toolToggleButton(TRACK);
        trackingButton.setSelected(ViewState.isTracking());
        trackingButton.addItemListener(e -> ViewState.setTracking(trackingButton.isSelected()));

        diffRotationButton = toolToggleButton(DIFFROTATION);
        diffRotationButton.setSelected(ViewState.isDifferentialRotation());
        diffRotationButton.addItemListener(e -> ViewState.setDifferentialRotation(diffRotationButton.isSelected()));

        coronaButton = toolToggleButton(OFFDISK);
        coronaButton.setSelected(ViewState.isShowCorona());
        coronaButton.addItemListener(e -> ViewState.setShowCorona(coronaButton.isSelected()));

        multiviewButton = toolToggleButton(MULTIVIEW);
        multiviewButton.setSelected(ViewState.isMultiview());
        multiviewButton.addItemListener(e -> ViewState.setMultiview(multiviewButton.isSelected()));

        addButton(trackingButton);
        addButton(diffRotationButton);
        addButton(coronaButton);
        addButton(multiviewButton);
        centerBar.addSeparator(dim);

        JMenu projectionMenu = toolMenu(PROJECTION);
        ButtonGroup projectionGroup = new ButtonGroup();
        for (MapMode el : MapMode.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(el.toString());
            if (el == ViewState.getProjection())
                item.setSelected(true);
            item.addActionListener(e -> ViewState.setProjection(el));
            projectionGroup.add(item);
            projectionMenu.add(item);
            projectionItems.put(el, item);
        }
        projectionMenu.addSeparator();
        warpLambdaPanel = createWarpLambdaPanel();
        ComponentUtils.setEnabled(warpLambdaPanel, ViewState.getProjection().usesWarpLambda());
        projectionMenu.add(warpLambdaPanel);
        addMenu(projectionMenu);

        JMenu annotationMenu = toolMenu(ANNOTATION);
        JCheckBoxMenuItem showAnnotations = new JCheckBoxMenuItem("Show Annotations", Annotations.isVisible());
        showAnnotations.addActionListener(e -> {
            Annotations.setVisible(showAnnotations.isSelected());
            DisplayController.display();
        });
        annotationMenu.add(showAnnotations);
        annotationMenu.add(new Actions.ClearAnnotations());
        annotationMenu.addSeparator();
        ButtonGroup annotationGroup = new ButtonGroup();
        for (AnnotationMode mode : AnnotationMode.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(mode.toString());
            if (mode == ViewState.getAnnotationMode())
                item.setSelected(true);
            item.addActionListener(e -> ViewState.setAnnotationMode(mode));
            annotationGroup.add(item);
            annotationMenu.add(item);
            annotationItems.put(mode, item);
        }
        annotationMenu.addSeparator();
        addAnnotationColorItems(annotationMenu);
        annotationMenu.add(createAnnotationThicknessPanel());
        annotationMenu.addSeparator();
        annotationMenu.add(new Actions.ZoomFOVAnnotation());
        addMenu(annotationMenu);

/*
        ButtonText hText = new ButtonText("HAPI", "HAPI", "HAPI");
        JideButton hButton = toolButton(hText);
        hButton.addActionListener(e -> HapiReader.requestCatalog());
        addButton(hButton);
*/
/*
        for (Map.Entry<ButtonText, ActionListener> entry : pluginButtons.entrySet()) {
            JideButton b = toolButton(entry.getKey());
            b.addActionListener(entry.getValue());
            addButton(b);
        }
*/
    }

    private void addButton(AbstractButton b) {
        b.setFocusPainted(false);
        centerBar.add(b);
    }

    private void addMenu(JMenu menu) {
        // A menu bar gives each dropdown Swing's top-level menu behavior.
        JMenuBar host = new JMenuBar();
        host.setBorder(null);
        host.setOpaque(false);
        host.add(menu);
        centerBar.add(host);
    }

    private static void addAnnotationColorItems(JMenu menu) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        panel.setBorder(BorderFactory.createEmptyBorder(0, 8, 3, 8));
        ButtonGroup colorGroup = new ButtonGroup();
        for (Colors color : Annotations.BASE_COLORS) {
            JToggleButton button = new JToggleButton(new ColorIcon(color.awtColor()));
            button.setSelected(color == Annotations.getBaseColor());
            button.setToolTipText(color.toString());
            button.setFocusPainted(false);
            button.setPreferredSize(new Dimension(22, 22));
            button.addActionListener(e -> Annotations.setBaseColor(color));
            colorGroup.add(button);
            panel.add(button);
        }
        menu.add(panel);
    }

    private JPanel createWarpLambdaPanel() {
        warpLambdaSlider = new JHVSlider(-1, 1, ViewState.getWarpLambda(), 1000);
        warpLambdaSlider.setToolTipText("Box-Cox lambda for warp projections");
        warpLambdaSlider.setPreferredSize(new Dimension(POPUP_SLIDER_WIDTH, warpLambdaSlider.getPreferredSize().height));
        JLabel label = new JLabel("λ");
        warpLambdaValue = new SliderValueLabel(String.format("%.3f", ViewState.getWarpLambda()), warpLambdaSlider, step -> String.format("%.3f", step / 1000.));
        warpLambdaSlider.addChangeListener(e -> ViewState.setWarpLambda(warpLambdaSlider.getDoubleValue()));
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        panel.add(label, BorderLayout.LINE_START);
        panel.add(warpLambdaSlider, BorderLayout.CENTER);
        panel.add(warpLambdaValue, BorderLayout.LINE_END);
        return panel;
    }

    private static JPanel createAnnotationThicknessPanel() {
        int thickness = Annotations.getThicknessValue();
        JHVSlider slider = new JHVSlider(Annotations.MIN_THICKNESS, Annotations.MAX_THICKNESS, Annotations.DEFAULT_THICKNESS);
        slider.setValue(thickness);
        slider.setMajorTickSpacing(1);
        slider.setSnapToTicks(true);
        slider.setToolTipText("Annotation thickness");
        slider.setPreferredSize(new Dimension(POPUP_SLIDER_WIDTH, slider.getPreferredSize().height));
        SliderValueLabel value = new SliderValueLabel(Integer.toString(thickness), slider, Integer::toString);
        slider.addChangeListener(e -> {
            Annotations.setThicknessValue(slider.getValue());
            value.setText(Integer.toString(slider.getValue()));
        });

        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        panel.add(new JLabel("Width"), BorderLayout.LINE_START);
        panel.add(slider, BorderLayout.CENTER);
        panel.add(value, BorderLayout.LINE_END);
        return panel;
    }

    private static final class ColorIcon implements Icon {

        private static final int SIZE = 12;

        private final Color color;

        private ColorIcon(Color _color) {
            color = _color;
        }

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
            g.setColor(color);
            g.fillRect(x, y, SIZE, SIZE);
            g.setColor(Color.DARK_GRAY);
            g.drawRect(x, y, SIZE - 1, SIZE - 1);
        }
    }

    public boolean isTextVisible() {
        return displayMode == DisplayMode.ICONANDTEXT;
    }

    public boolean isSidebarVisible() {
        return sidebar.isVisible();
    }

    public void setSidebarVisible(boolean visible) {
        boolean previous = sidebar.isVisible();
        sidebar.setVisible(visible);
        sidebarButton.setSelected(visible);
        sidebarButton.setToolTipText(visible ? "Hide sidebar" : "Show sidebar");
        sidebar.getParent().revalidate();
        sidebar.getParent().repaint();
        firePropertyChange("sidebarVisible", previous, visible);
    }

    public JComponent getInspectorBar() {
        return inspectorBar;
    }

    public boolean isInspectorVisible() {
        return inspector.isVisible();
    }

    public void setInspectorVisible(boolean visible) {
        boolean previous = inspector.isVisible();
        inspector.setVisible(visible);
        inspectorButton.setSelected(visible);
        inspectorButton.setToolTipText(visible ? "Hide inspector" : "Show inspector");
        inspector.getParent().revalidate();
        inspector.getParent().repaint();
        firePropertyChange("inspectorVisible", previous, visible);
    }

    public void setTextVisible(boolean visible) {
        setDisplayMode(visible ? DisplayMode.ICONANDTEXT : DisplayMode.ICONONLY);
    }

    public void setToolbarVisible(boolean visible) {
        Settings.setProperty("display.toolbar.visible", Boolean.toString(visible));
        setVisible(visible);
        inspectorBar.setVisible(visible);
    }

    private void setDisplayMode(DisplayMode mode) {
        displayMode = mode;
        Settings.setProperty("display.toolbar", mode.toString().toLowerCase());
        recreate();
    }

    private void recreate() {
        removeAll();
        centerBar.removeAll();
        createNewToolBar();
        revalidate();
        repaint();
        inspectorBar.revalidate();
        inspectorBar.repaint();
    }

    /*
        public void addPluginButton(ButtonText text, ActionListener a) {
            pluginButtons.put(text, a);
            recreate();
        }

        public void removePluginButton(ButtonText text) {
            pluginButtons.remove(text);
            recreate();
        }
    */
    @Override
    public void modeStateChanged() {
        trackingButton.setSelected(ViewState.isTracking());
        diffRotationButton.setSelected(ViewState.isDifferentialRotation());
        coronaButton.setSelected(ViewState.isShowCorona());
        multiviewButton.setSelected(ViewState.isMultiview());
        projectionItems.get(ViewState.getProjection()).setSelected(true);
        ComponentUtils.setEnabled(warpLambdaPanel, ViewState.getProjection().usesWarpLambda());
        warpLambdaSlider.setDoubleValue(ViewState.getWarpLambda());
        warpLambdaValue.setText(String.format("%.3f", ViewState.getWarpLambda()));
        annotationItems.get(ViewState.getAnnotationMode()).setSelected(true);
    }

}
