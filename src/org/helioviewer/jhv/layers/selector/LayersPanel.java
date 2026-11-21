package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;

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

import com.jidesoft.swing.JideButton;

@SuppressWarnings("serial")
public final class LayersPanel extends JPanel {

    // Each pane is at least this wide; the Inspector grows to its widest card.
    public static final int PANE_WIDTH = 200;

    private final ImageDialog imageDialog = new ImageDialog();
    private final LayerOptions options = new LayerOptions();
    private final LayerListPanel images = new LayerListPanel(Layer.Section.Images, options, imageDialog::changeDataset);
    private final LayerListPanel overlays = new LayerListPanel(Layer.Section.Overlays, options, _ -> {});
    private final LayerListPanel models = new LayerListPanel(Layer.Section.Models, options, _ -> {});
    private final InspectorPanel inspector = new InspectorPanel();
    private final JScrollPane inspectorPane;
    private final JPanel timelines;
    private final JPanel events = pluginSlot("Events", null);
    @Nullable
    private TimelinesSection timelinesSection;
    @Nullable
    private LayersSection.Events eventsSection;

    public LayersPanel() {
        super(new BorderLayout());
        images.setChangeListener(() -> sectionChanged(images));
        overlays.setChangeListener(() -> sectionChanged(overlays));
        models.setChangeListener(() -> sectionChanged(models));

        JideButton addImage = new JideButton(Buttons.add);
        addImage.setToolTipText("New image layer");
        addImage.addActionListener(e -> imageDialog.showNewLayerSelector());
        JideButton addModel = new JideButton(Buttons.add);
        addModel.setToolTipText("New model layer");
        addModel.addActionListener(new Actions.OpenModel());
        JideButton addTimeline = new JideButton(Buttons.add);
        addTimeline.setToolTipText("New timeline layer");
        addTimeline.addActionListener(e -> {
            if (timelinesSection != null)
                timelinesSection.newLayer();
        });
        timelines = pluginSlot("Timelines", addTimeline);

        JPanel sections = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridx = 0;
        c.weightx = 1;
        c.gridy = 0;
        sections.add(sectionHeader(sectionTitle("Images"), addImage, false), c);
        c.gridy++;
        sections.add(images, c);
        c.gridy++;
        sections.add(sectionHeader(sectionTitle("Overlays"), null, true), c);
        c.gridy++;
        sections.add(overlays, c);
        c.gridy++;
        sections.add(sectionHeader(sectionTitle("Models"), addModel, true), c);
        c.gridy++;
        sections.add(models, c);
        c.gridy++;
        sections.add(timelines, c);
        c.gridy++;
        sections.add(events, c);

        inspectorPane = scrollPane(new InspectorPane(), inspector);
        add(scrollPane(new SectionsPane(), sections), BorderLayout.CENTER);
    }

    private static JPanel pluginSlot(String title, @Nullable JideButton action) {
        JPanel slot = new JPanel(new BorderLayout());
        slot.add(sectionHeader(sectionTitle(title), action, true), BorderLayout.PAGE_START);
        slot.setVisible(false);
        return slot;
    }

    private static JLabel sectionTitle(String title) {
        JLabel label = new JLabel(title);
        label.setFont(UIGlobals.uiFontBold);
        label.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        return label;
    }

    private static JPanel sectionHeader(JLabel title, @Nullable JideButton action, boolean separator) {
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
        // The first header has no line above it, but the same height as the others.
        header.setBorder(separator ? BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")) : BorderFactory.createEmptyBorder(1, 0, 0, 0));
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

    public void setTimelines(@Nullable TimelinesSection section) {
        if (timelinesSection == section)
            return;
        TimelinesSection previous = timelinesSection;
        timelinesSection = section;
        timelines.setVisible(section != null);
        mount(timelines, previous, section);
        if (eventsSection != null)
            eventsSection.setTimelinesAvailable(section != null);
        refreshSelection();
    }

    public void setEvents(@Nullable LayersSection.Events section) {
        if (eventsSection == section)
            return;
        LayersSection.Events previous = eventsSection;
        eventsSection = section;
        if (section != null)
            section.setTimelinesAvailable(timelinesSection != null);
        mount(events, previous, section);
        refreshEventsVisibility();
        refreshSelection();
    }

    private void mount(JPanel host, @Nullable LayersSection previous, @Nullable LayersSection section) {
        if (previous != null) {
            previous.setChangeListener(() -> {});
            host.remove(previous.getList());
        }
        if (section != null) {
            if (selectionOutside(section) != null)
                section.clearSelection();
            host.add(section.getList(), BorderLayout.CENTER);
            section.setChangeListener(() -> sectionChanged(section));
        }
        host.revalidate();
        host.repaint();
    }

    private void refreshEventsVisibility() {
        events.setVisible(eventsSection != null && eventsSection.hasRows());
    }

    public JComponent getInspector() {
        return inspectorPane;
    }

    private LayersSection[] sections() {
        return new LayersSection[]{images, overlays, models, timelinesSection, eventsSection};
    }

    private void sectionChanged(LayersSection section) {
        if (section == eventsSection)
            refreshEventsVisibility();
        LayersSection.Selection selection = section.getSelection();
        if (selection == null) {
            refreshSelection();
        } else {
            for (LayersSection other : sections())
                if (other != null && other != section)
                    other.clearSelection();
            inspector.showSelection(selection);
        }
    }

    @Nullable
    private LayersSection.Selection selectionOutside(@Nullable LayersSection excluded) {
        for (LayersSection section : sections()) {
            if (section == null || section == excluded)
                continue;
            LayersSection.Selection selection = section.getSelection();
            if (selection != null)
                return selection;
        }
        return null;
    }

    private void refreshSelection() {
        inspector.showSelection(selectionOutside(null));
    }

}
