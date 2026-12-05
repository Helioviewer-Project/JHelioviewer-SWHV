package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionListener;

import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.UIManager;

import org.helioviewer.jhv.gui.Actions;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.dialog.ImageDialog;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;

import com.jidesoft.swing.JideButton;

@SuppressWarnings("serial")
public final class LayersPanel extends JPanel implements Layers.Listener {

    // Each pane is at least this wide; the Inspector grows to its widest card.
    public static final int PANE_WIDTH = 200;

    private final ImageDialog imageDialog = new ImageDialog();
    private final LayerOptions options = new LayerOptions();
    private final LayerListPanel images = new LayerListPanel(Layer.Section.Images, options, imageDialog::changeDataset);
    private final LayerListPanel overlays = new LayerListPanel(Layer.Section.Overlays, options, _ -> {});
    private final LayerListPanel models = new LayerListPanel(Layer.Section.Models, options, _ -> {});
    private final InspectorPanel inspector = new InspectorPanel();
    private final JScrollPane inspectorPane;
    private final JPanel timelines = new JPanel(new BorderLayout());
    // Set once, before the Timelines section is first shown.
    @Nullable
    private LayersSection timelinesSection;

    public LayersPanel() {
        super(new BorderLayout());
        Layers.addListener(this);
        Layers.setTimeListener(this::timeUpdated);
        images.setChangeListener(() -> sectionChanged(images));
        overlays.setChangeListener(() -> sectionChanged(overlays));
        models.setChangeListener(() -> sectionChanged(models));

        JideButton addImage = new JideButton(Buttons.add);
        addImage.setToolTipText("New image layer");
        addImage.addActionListener(e -> imageDialog.showNewLayerSelector());
        JideButton addModel = new JideButton(Buttons.add);
        addModel.setToolTipText("New model layer");
        addModel.addActionListener(new Actions.OpenModel());
        timelines.setVisible(false);

        JPanel sections = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridx = 0;
        c.weightx = 1;
        c.gridy = 0;
        sections.add(new TimeViewpointPanel(), c);
        c.gridy++;
        sections.add(sectionHeader(sectionTitle("Images"), addImage), c);
        c.gridy++;
        sections.add(images, c);
        c.gridy++;
        sections.add(sectionHeader(sectionTitle("Overlays"), null), c);
        c.gridy++;
        sections.add(overlays, c);
        c.gridy++;
        sections.add(sectionHeader(sectionTitle("Models"), addModel), c);
        c.gridy++;
        sections.add(models, c);
        c.gridy++;
        sections.add(timelines, c);

        inspectorPane = scrollPane(new InspectorPane(), inspector);
        add(scrollPane(new SectionsPane(), sections), BorderLayout.CENTER);
        // The Inspector opens with a card.
        overlays.selectFirstRow();
    }

    // The list of the layer's section; none for the viewpoint layer.
    @Nullable
    private LayerListPanel listOf(Layer layer) {
        Layer.Section section = layer.section();
        if (section == null)
            return null;
        return switch (section) {
            case Images -> images;
            case Overlays -> overlays;
            case Models -> models;
        };
    }

    @Override
    public void layerAdded(Layer layer) {
        LayerListPanel list = listOf(layer);
        if (list != null) {
            list.layerAdded(layer);
            inspector.refreshSwitchable(list);
        }
    }

    @Override
    public void layerRemoved(Layer layer) {
        options.layerRemoved(layer);
        LayerListPanel list = listOf(layer);
        if (list != null) {
            list.layerRemoved(layer);
            inspector.refreshSwitchable(list);
        }
    }

    @Override
    public void layersCleared() {
        options.layersCleared();
        images.layersCleared();
        overlays.layersCleared();
        models.layersCleared();
    }

    @Override
    public void nameUpdated(Layer layer) {
        LayerListPanel list = listOf(layer);
        if (list != null)
            list.nameUpdated(layer);
        inspector.nameUpdated(layer);
    }

    @Override
    public void layerUpdated(Layer layer) {
        options.layerUpdated(layer);
        LayerListPanel list = listOf(layer);
        if (list != null)
            list.layerUpdated(layer);
    }

    // Only image and model rows show a timestamp.
    private void timeUpdated(Layer layer) {
        Layer.Section section = layer.section();
        if (section == Layer.Section.Images)
            images.timeUpdated(layer);
        else if (section == Layer.Section.Models)
            models.timeUpdated(layer);
    }

    private static JLabel sectionTitle(String title) {
        JLabel label = new JLabel(title);
        label.setFont(UIGlobals.uiFontBold);
        label.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        return label;
    }

    private static JPanel sectionHeader(JLabel title, @Nullable JideButton action) {
        JPanel header = new JPanel(new BorderLayout()) {
            // The action button never makes one header taller than another.
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                Insets insets = getInsets();
                size.height = title.getPreferredSize().height + insets.top + insets.bottom;
                return size;
            }
        };
        header.add(title, BorderLayout.CENTER);
        if (action != null) {
            // The glyph over the remove column.
            action.setMargin(new Insets(3, 0, 3, 0));
            header.add(action, BorderLayout.LINE_END);
        }
        header.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")));
        return header;
    }

    private JScrollPane scrollPane(JScrollPane scrollPane, JComponent content) {
        scrollPane.setViewportView(new ScrollContent(content));
        scrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        scrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scrollPane.setFocusable(false);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(getGridRowHeight());
        return scrollPane;
    }

    // The sections have fixed widths, so this pane keeps one width.
    private static final class SectionsPane extends JScrollPane {

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            size.width = Math.max(PANE_WIDTH, size.width);
            return size;
        }

    }

    // At least PANE_WIDTH and as wide as the widest card shown so far, so the canvas moves once per wider card.
    private static final class InspectorPane extends JScrollPane {

        private int widest = PANE_WIDTH;

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            widest = Math.max(widest, size.width);
            size.width = widest;
            return size;
        }

        // Any change inside the Inspector lays it out from here, its validate root; a hidden Inspector is not laid out.
        @Override
        public void doLayout() {
            super.doLayout();
            if (getPreferredSize().width > getWidth() && getParent() != null)
                getParent().revalidate();
        }

    }

    private final class ScrollContent extends JPanel implements Scrollable {
        ScrollContent(JComponent content) {
            super(new BorderLayout());
            add(content, BorderLayout.NORTH);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return getGridRowHeight();
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(getGridRowHeight(), visibleRect.height - getGridRowHeight());
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private int getGridRowHeight() {
        return images.getGridRowHeight();
    }

    public ImageDialog getImageDialog() {
        return imageDialog;
    }

    public void setTimelines(LayersSection section, ActionListener newLayer) {
        timelinesSection = section;
        JideButton addTimeline = new JideButton(Buttons.add);
        addTimeline.setToolTipText("New timeline layer");
        addTimeline.addActionListener(newLayer);
        timelines.add(sectionHeader(sectionTitle("Timelines"), addTimeline), BorderLayout.PAGE_START);
        timelines.add(section.getList(), BorderLayout.CENTER);
        section.setChangeListener(() -> {
            if (timelines.isVisible())
                sectionChanged(section);
        });
    }

    public void setTimelinesVisible(boolean visible) {
        if (visible && hasSelectionOutside(timelinesSection))
            timelinesSection.clearSelection();
        timelines.setVisible(visible);
        timelines.getParent().revalidate();
        timelines.getParent().repaint();
        refreshSelection();
    }

    public JComponent getInspector() {
        return inspectorPane;
    }

    // The sections on screen; a hidden Timelines section keeps its selection but does not take part.
    private LayersSection[] sections() {
        return timelines.isVisible() ? new LayersSection[]{images, overlays, models, timelinesSection} : new LayersSection[]{images, overlays, models};
    }

    private void sectionChanged(LayersSection section) {
        LayersSection.Selection selection = section.getSelection();
        if (selection == null) {
            refreshSelection();
        } else {
            for (LayersSection other : sections())
                if (other != section)
                    other.clearSelection();
            inspector.showSelection(section, selection);
        }
    }

    private boolean hasSelectionOutside(LayersSection excluded) {
        for (LayersSection section : sections()) {
            if (section != excluded && section.getSelection() != null)
                return true;
        }
        return false;
    }

    private void refreshSelection() {
        for (LayersSection section : sections()) {
            LayersSection.Selection selection = section.getSelection();
            if (selection != null) {
                inspector.showSelection(section, selection);
                return;
            }
        }
        inspector.showSelection(null, null);
    }

}
