package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JRadioButton;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.astronomy.UpdateViewpoint;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.CollapsiblePane;
import org.helioviewer.jhv.gui.component.MoviePanel;
import org.helioviewer.jhv.gui.time.TimeSelectorPanel;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.io.DataSources;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.ViewpointLayer;
import org.helioviewer.jhv.layers.viewpoint.SpaceObjectElement;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptions;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptionsExpert;
import org.helioviewer.jhv.movie.ExportFormat;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.plugins.PluginManager;
import org.helioviewer.jhv.plugins.pfss.PfssPlugin;
import org.helioviewer.jhv.plugins.swek.SWEKLayer;
import org.helioviewer.jhv.plugins.swek.SWEKPlugin;
import org.helioviewer.jhv.source.FITSSource;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.gui.TimelinePanel;
import org.helioviewer.jhv.timelines.gui.TimelinesGUI;
import org.helioviewer.jhv.timelines.radio.RadioData;

import org.json.JSONArray;
import org.json.JSONObject;

import nom.tam.fits.Fits;

public final class SidebarTest {

    public static void main(String[] args) throws Exception {
        System.setProperty("java.io.tmpdir", System.getProperty("user.home"));
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        DataSources.initSources();
        try {
            UiThread.postAndWait(SidebarTest::checkSidebar);
            checkFitsOptions();
            checkFitsSettings();
        } finally {
            UiThread.postAndWait(() -> {
                Layers.getViewpointLayer().setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
                Player.pause();
                ViewState.setRefresh(false);
            });
        }
        System.out.println("SidebarTest passed");
    }

    private static void checkSidebar() {
        DisplayController.setRenderRequestHandler(_ -> {});
        UIGlobals.setLaf();
        Layers.restore(List.of());
        LayersPanel panel = new LayersPanel();
        JComponent inspector = panel.getInspector();
        CollapsiblePane viewpointCard = cardTitled(inspector, "Time & Viewpoint");
        ViewpointLayerOptionsPanel viewpoint = find(viewpointCard, ViewpointLayerOptionsPanel.class);
        TimeSelectorPanel timeSelector = find(viewpointCard, TimeSelectorPanel.class);
        List<JTable> tables = new ArrayList<>();
        collect(panel, JTable.class, tables);
        JTable images = tables.get(0);
        JTable overlays = tables.get(1);
        JTable models = tables.get(2);
        List<CollapsiblePane> cards = cardsOf(inspector);
        CollapsiblePane card = cards.getLast();
        check(cards.getFirst() == viewpointCard && viewpointCard.isExpanded(), "Inspector does not start with an open Time & Viewpoint card");
        check(!card.isVisible(), "Inspector shows a card with nothing selected");
        check(images.getRowCount() == 0 && models.getRowCount() == 1 && models.getValueAt(0, 0) == Layers.getConnectionLayer()
                && overlays.getRowCount() == 4 && !hasRow(overlays, Layers.getConnectionLayer()), "Default category filtering");
        check(find(viewpoint, JComboBox.class).getSelectedItem() == ViewpointLayerOptions.CameraMode.Observer, "Default mode control");
        checkTimeCard(timeSelector);
        check(visibleIn(label(panel, "Images"), panel) && visibleIn(label(panel, "Overlays"), panel) && visibleIn(label(panel, "Models"), panel)
                && !visibleIn(label(panel, "Timelines"), panel) && !visibleIn(label(panel, "Events"), panel), "Sections without the Timelines plugin");
        RadioData radio = new RadioData(null);
        TimelineLayers.add(radio);
        TimelinesSection timelinesSection = timelinesSection();
        panel.setTimelines(timelinesSection);
        check(visibleIn(label(panel, "Timelines"), panel) && SwingUtilities.isDescendingFrom(timelinesSection.getList(), panel), "Installed Timelines section missing");
        JTable timelines = find(timelinesSection.getList(), JTable.class);
        tables.add(timelines);
        layout(panel);

        int gridRow = rowNamed(overlays, "Grid");
        overlays.setRowSelectionInterval(gridRow, gridRow);
        Layer grid = (Layer) overlays.getValueAt(gridRow, 0);
        check(highlighted(tables) == 1 && hasCardTitle(card, "Grid"), "Overlay row did not take the single selection");
        ImageLayer first = ImageLayer.create();
        ImageLayer second = ImageLayer.create();
        check(images.getRowCount() == 2 && models.getRowCount() == 1 && overlays.getRowCount() == 4, "Image insertion changed model or overlay rows");
        check(images.getValueAt(images.getSelectedRow(), 0) == second && overlays.getSelectedRow() == -1 && highlighted(tables) == 1,
                "New image did not take the single selection");
        images.getActionMap().get("selectNextRow").actionPerformed(new ActionEvent(images, ActionEvent.ACTION_PERFORMED, ""));
        check(images.getSelectedRow() == images.getRowCount() - 1 && overlays.getSelectedRow() == -1, "Down arrow left the last image row or crossed sections");
        layout(panel);
        ImageLayerOptions secondOptions = find(inspector, ImageLayerOptions.class);
        check(card.isVisible() && hasCardTitle(card, second.getName()), "Inspector card does not show the selected image");
        first.setEnabled(true);
        clickLine(images, rowOf(images, first), LayersTableModel.NAME_COL, 0);
        check(images.getValueAt(images.getSelectedRow(), 0) == first && Layers.getActiveImageLayer() != first, "Clicking an image row changed the master");
        ImageLayerOptions firstOptions = find(inspector, ImageLayerOptions.class);
        check(firstOptions != secondOptions && hasCardTitle(card, first.getName()), "Selecting a non-master image did not show its adjustments");
        checkMaster(images, card, first, second);
        checkPerLayerCards(inspector, images, card, first, second);
        overlays.setRowSelectionInterval(gridRow, gridRow);
        check(images.getSelectedRow() == -1 && highlighted(tables) == 1, "Selecting an overlay kept the image highlighted");
        GridLayerOptions gridOptions = find(inspector, GridLayerOptions.class);
        check(hasCardTitle(card, "Grid") && findOrNull(inspector, ImageLayerOptions.class) == null, "Inspector did not show the selected overlay");
        grid.setEnabled(false);
        Layers.fireLayerUpdated(grid);
        check(!gridOptions.isEnabled() && !find(gridOptions, JSlider.class).isEnabled(), "Hidden overlay settings enabled");
        click(overlays, rowNamed(overlays, "Grid"), LayersTableModel.ENABLED_COL);
        check(grid.isEnabled(), "Filtered visibility checkbox targeted the wrong layer");
        check(gridOptions.isEnabled() && find(gridOptions, JSlider.class).isEnabled(), "Visible overlay settings disabled");
        check(Layers.getActiveImageLayer() == first, "Overlay checkbox changed active image");
        click(overlays, rowNamed(overlays, "Grid"), LayersTableModel.ENABLED_COL);
        check(overlays.getValueAt(overlays.getSelectedRow(), 0) == grid && !gridOptions.isEnabled(), "Visibility checkbox changed the selection or kept the card enabled");
        click(overlays, rowNamed(overlays, "Grid"), LayersTableModel.ENABLED_COL);
        click(overlays, rowNamed(overlays, "Miniview"), LayersTableModel.ENABLED_COL);
        click(overlays, rowNamed(overlays, "Miniview"), LayersTableModel.ENABLED_COL);
        check(overlays.getValueAt(overlays.getSelectedRow(), 0) == grid && find(inspector, GridLayerOptions.class) == gridOptions && gridOptions.isEnabled(),
                "Another row's visibility checkbox changed the Inspector");
        clickLine(images, rowOf(images, first), LayersTableModel.ENABLED_COL, 0);
        clickLine(images, rowOf(images, first), LayersTableModel.ENABLED_COL, 0);
        check(overlays.getValueAt(overlays.getSelectedRow(), 0) == grid && images.getSelectedRow() == -1 && find(inspector, GridLayerOptions.class) == gridOptions,
                "A checkbox in another section moved the selection or the Inspector");

        JSONObject camera = DisplayController.cameraToJson();
        UpdateViewpoint update = DisplayController.getViewpointUpdate();
        selectLayer(images, first);
        selectLayer(overlays, grid);
        click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
        selectLayer(images, first);
        check(DisplayController.getViewpointUpdate() == update && camera.similar(DisplayController.cameraToJson()), "Selection change changed camera");
        check(find(inspector, ImageLayerOptions.class) == firstOptions, "Reselection rebuilt image options");
        click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
        check(card.isVisible() && hasCardTitle(card, radio.getName()) && findOrNull(inspector, ImageLayerOptions.class) == null
                        && highlighted(tables) == 1 && cardTitled(inspector, "Timelines").isVisible(),
                "Selecting Callisto did not replace the image card with the timeline cards");
        selectLayer(images, first);
        ((LayersTableModel) images.getModel()).reorder(0, 2);
        check(images.getValueAt(0, 0) == second && images.getValueAt(1, 0) == first, "Filtered image reorder");
        images.setRowSelectionInterval(1, 1);
        check(Layers.getActiveImageLayer() == first, "Removal check needs the master selected");
        clickLine(images, 1, LayersTableModel.REMOVE_COL, 0);
        check(images.getRowCount() == 1 && images.getValueAt(0, 0) == second, "Filtered image deletion");
        check(Layers.getActiveImageLayer() == second && isMasterRow(images, second), "Removing the master did not promote the remaining layer in its row");
        check(images.getValueAt(images.getSelectedRow(), 0) == second && overlays.getSelectedRow() == -1 && highlighted(tables) == 1,
                "Removing the selected image did not select its neighbor alone");
        check(find(inspector, ImageLayerOptions.class) == secondOptions && hasCardTitle(card, second.getName()), "Removing the selected image did not move the card");

        PfssPlugin plugin = new PfssPlugin();
        Settings.setProperty("plugins.PfssPlugin.active", "false");
        PluginManager.setGUIEnabled(true);
        PluginManager.addPlugin(plugin);
        PluginManager.setActive(plugin, true);
        int pfssRow = rowNamed(models, "PFSS");
        check(models.getRowCount() == 2 && overlays.getRowCount() == 4, "PFSS row not in Models");
        models.setRowSelectionInterval(pfssRow, pfssRow);
        check(card.isVisible() && hasCardTitle(card, "PFSS"), "PFSS card not shown");
        PluginManager.setActive(plugin, false);
        check(!card.isVisible() && models.getRowCount() == 1 && models.getValueAt(0, 0) == Layers.getConnectionLayer(), "PFSS removal left its card or row");
        PluginManager.setActive(plugin, true);
        check(models.getRowCount() == 2 && rowNamed(models, "PFSS") == 1 && overlays.getRowCount() == 4, "PFSS re-add did not return to Models");
        checkEventsEditor(panel, timelinesSection, overlays);

        ViewpointLayer restored = new ViewpointLayer(new JSONObject().put("mode", "ObserverAt1au"));
        restored.setEnabled(true);
        Layers.restore(List.of(restored));
        viewpoint = find(inspector, ViewpointLayerOptionsPanel.class);
        JComboBox<?> modeBox = find(viewpoint, JComboBox.class);
        check(modeBox.getSelectedItem() == ViewpointLayerOptions.CameraMode.ObserverAt1au, "Restored viewpoint editor is stale");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Observer);
        check(!restored.isEnabled() && DisplayController.getViewpointUpdate() == UpdateViewpoint.observer, "Observer selection did not turn off custom viewpoint");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Location);
        check(restored.isEnabled(), "Location selection");
        ViewpointLayerOptionsExpertPanel locationEditor = visibleViewpointOptions(viewpoint);
        check(locationEditor != null, "Location options not visible");
        layout(inspector);
        JTable objects = find(locationEditor, JTable.class);
        click(objects, objectRow(objects, "Venus"), 1);
        check(locationTarget(restored).equals("Venus"), "Location name click did not select target");
        camera = DisplayController.cameraToJson();
        update = DisplayController.getViewpointUpdate();
        headerToggle(viewpointCard).doClick();
        Layers.fireLayerUpdated(restored);
        check(!viewpointCard.isExpanded() && !visibleIn(viewpoint, inspector) && !visibleIn(timeSelector, inspector), "Collapsed card kept its details visible");
        check(camera.similar(DisplayController.cameraToJson()) && update == DisplayController.getViewpointUpdate(), "Collapsing viewpoint changed camera");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Location);
        check(!viewpointCard.isExpanded() && camera.similar(DisplayController.cameraToJson()) && update == DisplayController.getViewpointUpdate(),
                "Reselecting Location changed disclosure or camera state");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Heliosphere);
        check(!viewpointCard.isExpanded(), "Changing viewpoint mode reopened collapsed options");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Observer);
        check(!viewpointCard.isExpanded(), "Observer changed collapsed preference");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Location);
        check(!viewpointCard.isExpanded() && locationTarget(restored).equals("Venus"), "Observer round trip reopened options or lost its target");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Heliosphere);
        headerToggle(viewpointCard).doClick();
        ViewpointLayerOptionsExpertPanel equatorialEditor = visibleViewpointOptions(viewpoint);
        check(viewpointCard.isExpanded() && equatorialEditor != null && equatorialEditor != locationEditor, "Mode selection did not expand its own controls");
        layout(inspector);
        ViewpointLayerOptionsExpert equatorial = restored.getOptions().getEquatorialOptions();
        JSlider spiralSlider = find(equatorialEditor, JSlider.class);
        AbstractButton spiralCheckBox = findButton(equatorialEditor, "Spiral");
        check(!spiralSlider.isEnabled(), "Unchecked Spiral controls are enabled");
        spiralCheckBox.doClick();
        check(spiralSlider.isEnabled() && equatorial.isSpiral(), "Checking Spiral did not enable controls");
        spiralSlider.setValue(1370);
        int savedSpeed = spiralSlider.getValue();
        spiralCheckBox.doClick();
        check(!spiralSlider.isEnabled() && !equatorial.isSpiral(), "Unchecking Spiral did not disable controls");
        spiralSlider.dispatchEvent(new MouseWheelEvent(spiralSlider, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0,
                10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1));
        spiralSlider.dispatchEvent(new MouseEvent(spiralSlider, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                10, 10, 2, false, MouseEvent.BUTTON1));
        check(spiralSlider.getValue() == savedSpeed && equatorial.getSpiralSpeedValue() == savedSpeed, "Disabling Spiral reset its speed");
        objects = find(equatorialEditor, JTable.class);
        SpaceObjectElement venus = (SpaceObjectElement) objects.getValueAt(objectRow(objects, "Venus"), 1);
        boolean wasSelected = venus.isSelected();
        click(objects, objectRow(objects, "Venus"), 1);
        check(venus.isSelected() == wasSelected && equatorial.getContainer().getHighlightedElement() == venus, "Heliosphere highlight changed checked objects");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Observer);
        check(visibleViewpointOptions(viewpoint) == null && viewpointCard.isExpanded(), "Observer shows options or changed expanded preference");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Location);
        check(visibleViewpointOptions(viewpoint) == locationEditor && locationTarget(restored).equals("Venus"), "Mode switch rebuilt Location options or lost its target");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Heliosphere);
        check(visibleViewpointOptions(viewpoint) == equatorialEditor, "Mode switch rebuilt Heliosphere options");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Observer);
        check(images.getRowCount() == 0 && models.getRowCount() == 1 && overlays.getRowCount() == 4, "Restoration did not refresh category lists");

        checkTimelines(panel, tables, inspector);
        CollapsiblePane plotCard = cardTitled(inspector, "Timelines");
        click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
        panel.setTimelines(null);
        check(!visibleIn(label(panel, "Timelines"), panel) && timelinesSection.getList().getParent() == null && !plotCard.isVisible(),
                "Timelines uninstall retained its section or plot card");
        panel.setTimelines(timelinesSection);
        click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
        check(plotCard.isVisible() && visibleIn(timelinesSection.getList(), panel), "Timelines reinstall did not restore the section and plot card");
        panel.setTimelines(null);
        PluginManager.setActive(plugin, false);
        TimelineLayers.remove(radio);
        checkRestoredViewpoint(inspector, viewpointCard);
        checkEventsRestore(panel, timelinesSection);
        checkMovieOptions();
    }

    private static TimelinesSection timelinesSection() {
        try {
            Field panel = TimelinesGUI.class.getDeclaredField("panel");
            panel.setAccessible(true);
            return (TimelinesSection) panel.get(new TimelinesGUI());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void checkTimelines(LayersPanel panel, List<JTable> tables, JComponent inspector) {
        JTable timelines = tables.getLast();
        TimelinePanel list = (TimelinePanel) timelines.getParent();
        int enabledColumn = 0;
        int removeColumn = timelines.getColumnCount() - 1;
        CollapsiblePane plotCard = cardTitled(inspector, "Timelines");
        CollapsiblePane card = cardsOf(inspector).getLast();
        layout(panel);
        JComboBox<?> presets = find(list, JComboBox.class);
        SWEKPlugin swek = PluginManager.getPlugin(SWEKPlugin.class);
        RadioData radio = (RadioData) timelines.getValueAt(0, 0);
        Band outsidePreset = savedBand("Outside preset");
        Band presetBand = savedBand("Preset band");
        PluginManager.setActive(swek, true);
        try {
            check(!hasRow(timelines, swek.getTimelineLayer()) && highlighted(tables) == 0 && !plotCard.isVisible(),
                    "Startup Events row took the selection before the window opened");
            clickHeader(panel, "Timelines");
            check(highlighted(tables) == 0 && !plotCard.isVisible(), "Clicking the Timelines heading opened plot options");
            click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
            check(plotCard.isVisible() && hasCardTitle(card, radio.getName()) && highlighted(tables) == 1,
                    "Selecting Callisto did not open the plot and layer cards");

            TimelineLayers.add(outsidePreset);
            TimelineLayers.add(presetBand);
            list.setPredefinedGroups(Map.of("Test preset", List.of(presetBand.getBandType())));
            timelines.clearSelection();
            presets.setSelectedItem("Test preset");
            check(!hasRow(timelines, outsidePreset) && hasRow(timelines, presetBand) && list.getSelection().row() == presetBand
                            && hasRow(timelines, radio) && TimelineLayers.get().contains(swek.getTimelineLayer()) && !hasRow(timelines, swek.getTimelineLayer()),
                    "Choosing a preset in Layers must replace bands and select the first band while retaining non-band rows");
        } finally {
            TimelineLayers.remove(outsidePreset);
            TimelineLayers.remove(presetBand);
            list.setPredefinedGroups(Map.of());
            PluginManager.setActive(swek, false);
        }

        Band band = savedBand("Test band");
        try {
            list.addNotify();
            TimelineLayers.add(band);
            check(timelines.getValueAt(timelines.getSelectedRow(), 0) == band && plotCard.isVisible() && card.isVisible() && hasCardTitle(card, "Test band") && highlighted(tables) == 1,
                    "Band card missing or untitled");
            selectLayer(tables.get(2), Layers.getConnectionLayer());
            check(timelines.getSelectedRow() == -1 && highlighted(tables) == 1 && hasCardTitle(card, "Connection") && !plotCard.isVisible(),
                    "Selecting a model kept the timeline row or plot card");
            click(timelines, rowOf(timelines, band), enabledColumn);
            click(timelines, rowOf(timelines, band), enabledColumn);
            check(timelines.getSelectedRow() == -1 && hasCardTitle(card, "Connection"), "A timeline checkbox moved the selection");
            Band levels;
            try {
                levels = Band.deserialize(new JSONObject().put("bandType", new JSONObject().put("name", "Levels").put("label", "Levels")
                        .put("levels", new JSONArray().put(new JSONObject().put("range", new JSONArray().put(0).put(1)).put("color", "red")))));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            TimelineLayers.add(levels);
            timelines.setRowSelectionInterval(rowOf(timelines, band), rowOf(timelines, band));
            boolean multicolor = levels.isMulticolor();
            click(timelines, rowOf(timelines, levels), LayersTableModel.STATUS_COL);
            check(levels.isMulticolor() != multicolor && timelines.getValueAt(timelines.getSelectedRow(), 0) == band, "Swatch click did not toggle multicolor or changed the selection");
            TimelineLayers.remove(levels);
            Component bandOptions = cardContent(card);
            click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
            check(card.isVisible() && hasCardTitle(card, radio.getName()) && !cardContent(card).isEnabled()
                            && plotCard.isVisible() && findButton(plotCard, "Stack").isEnabled(),
                    "Unchecked radio card missing or plot controls disabled");

            int bandRow = rowOf(timelines, band);
            timelines.setRowSelectionInterval(bandRow, bandRow);
            check(cardContent(card) == bandOptions && bandOptions.isEnabled(), "Band card not restored on reselection");
            click(timelines, bandRow, enabledColumn);
            check(!band.isEnabled() && !bandOptions.isEnabled() && timelines.getValueAt(timelines.getSelectedRow(), 0) == band,
                    "Timeline checkbox changed the selection or kept the card enabled");
            click(timelines, bandRow, enabledColumn);
            check(band.isEnabled() && bandOptions.isEnabled(), "Timeline checkbox did not enable the card again");

            headerToggle(card).doClick();
            timelines.setRowSelectionInterval(rowOf(timelines, radio), rowOf(timelines, radio));
            check(card.isExpanded(), "Collapsing one timeline card collapsed another's");
            timelines.setRowSelectionInterval(bandRow, bandRow);
            check(!card.isExpanded(), "Timeline card lost its collapsed state");
            headerToggle(card).doClick();

            PluginManager.setActive(swek, true);
            check(list.getSelection().row() == band && plotCard.isVisible() && cardContent(card) == bandOptions
                            && !hasRow(timelines, swek.getTimelineLayer()),
                    "Adding the Events timeline changed the selection in the regular timeline list");
            PluginManager.setActive(swek, false);

            timelines.setRowSelectionInterval(rowOf(timelines, band), rowOf(timelines, band));
            click(timelines, rowOf(timelines, band), removeColumn);
            check(!TimelineLayers.get().contains(band) && !hasCardTitle(card, "Test band") && card.isVisible() == (cardContent(card) != null),
                    "Removing the selected timeline layer kept its card");
        } finally {
            TimelineLayers.remove(band);
            list.removeNotify();
        }
    }

    private static Band savedBand(String name) {
        try {
            return Band.deserialize(new JSONObject().put("bandType", new JSONObject().put("name", name).put("label", name)));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static Component cardContent(CollapsiblePane card) {
        Container body = (Container) card.getComponent(1);
        return body.getComponentCount() == 0 ? null : body.getComponent(0);
    }

    private static boolean hasRow(JTable table, Object value) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (table.getValueAt(row, 0) == value)
                return true;
        }
        return false;
    }

    private static int rowOf(JTable table, Object value) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (table.getValueAt(row, 0) == value)
                return row;
        }
        throw new AssertionError("Missing row: " + value);
    }

    private static AbstractButton headerToggle(CollapsiblePane card) {
        return find(card.getComponent(0), AbstractButton.class);
    }

    private static boolean hasCardTitle(CollapsiblePane card, String title) {
        return headerToggle(card).getText().equals(title);
    }

    private static void checkEventsEditor(LayersPanel panel, TimelinesSection timelines, JTable overlays) {
        SWEKPlugin plugin = new SWEKPlugin(() -> panel);
        Settings.setProperty("plugins.SWEKPlugin.active", "false");
        PluginManager.addPlugin(plugin);
        JComponent inspector = panel.getInspector();
        CollapsiblePane plot = cardTitled(inspector, "Timelines");
        CollapsiblePane card = cardsOf(inspector).getLast();
        JTable timelineList = find(timelines.getList(), JTable.class);
        int overlayRows = overlays.getRowCount();
        int timelineRows = timelineList.getRowCount();
        PluginManager.setActive(plugin, true);
        JTable events = eventsTable(panel);
        check(overlays.getRowCount() == overlayRows && timelineList.getRowCount() == timelineRows,
                "Events appeared in Overlays or Timelines as well as its own section");
        layout(panel);
        JLabel heading = label(panel, "Events");
        check(visibleIn(heading, panel), "Events section missing");
        clickHeader(panel, "Events");
        check(events.getSelectedRow() < 0 && !card.isVisible(), "Clicking the Events heading opened options");
        check(events.getRowCount() == 2, "Events must list the canvas and timeline as separate views");

        click(events, 0, 1);
        AbstractButton icons = findButton(inspector, "Icons");
        JTree tree = find(inspector, JTree.class);
        check(hasCardTitle(card, "Events") && visibleIn(icons, inspector) && icons.isEnabled() && tree.isEnabled() && !plot.isVisible(),
                "Canvas selection lacks its Icons control or the shared event tree");
        int supplierRow = 0;
        while (!tree.getModel().isLeaf(tree.getPathForRow(supplierRow).getLastPathComponent()))
            supplierRow++;
        tree.startEditingAtPath(tree.getPathForRow(supplierRow));
        JCheckBox supplier = find(tree, JCheckBox.class);
        AbstractButton filter = findButton(tree, "Filter");
        check(supplier.isEnabled() && visibleIn(filter, tree) && filter.isEnabled(), "Enabled event supplier lacks controls");

        click(events, 0, 0);
        check(!icons.isEnabled() && tree.isEnabled(), "The enabled timeline must keep filters usable when the canvas is hidden");
        click(events, 1, 0);
        check(events.getSelectedRow() == 0 && !tree.isEnabled() && !supplier.isEnabled() && !filter.isEnabled(),
                "Timeline checkbox changed selection or left filters enabled with both views hidden");
        click(events, 0, 0);
        check(icons.isEnabled() && tree.isEnabled() && supplier.isEnabled() && filter.isEnabled(),
                "The enabled canvas must keep filters usable when the timeline is hidden");
        tree.cancelEditing();
        click(timelineList, 0, 1);
        check(plot.isVisible() && events.getSelectedRow() < 0, "Timeline selection did not clear the Events row");
        click(events, 1, 1);
        check(timelineList.getSelectedRow() < 0 && !plot.isVisible() && hasCardTitle(card, "Events")
                        && find(inspector, JTree.class) == tree && tree.isEnabled() && !visibleIn(icons, inspector),
                "Events timeline must show the same filters without Icons or the plot card");

        panel.setTimelines(null);
        check(events.getRowCount() == 1 && events.getSelectedRow() < 0 && !card.isVisible(), "Unmounting Timelines left its Events row selected");
        panel.setTimelines(timelines);
        check(events.getRowCount() == 2 && !((JCheckBox) events.prepareRenderer(events.getCellRenderer(1, 0), 1, 0)).isSelected(), "Remounting Timelines lost the Events timeline visibility");
        click(events, 1, 1);
        PluginManager.setActive(plugin, false);
        check(!visibleIn(heading, panel) && events.getParent() == null && !SwingUtilities.isDescendingFrom(tree, inspector),
                "Unloading SWEK kept its section or filters");
    }

    private static void checkEventsRestore(LayersPanel panel, TimelinesSection timelines) {
        SWEKPlugin plugin = PluginManager.getPlugin(SWEKPlugin.class);
        PluginManager.setActive(plugin, true);
        JTable events = eventsTable(panel);
        check(events.getRowCount() == 1 && visibleIn(label(panel, "Events"), panel), "SWEK must work before the Timelines section is mounted");
        panel.setTimelines(timelines);
        click(events, 1, 1);
        JComponent inspector = panel.getInspector();
        JTree tree = find(inspector, JTree.class);
        Layers.restore(List.of());
        check(events.getRowCount() == 1 && events.getSelectedRow() == 0 && find(inspector, JTree.class) == tree, "Timeline-only state lost the selected Events view");
        panel.setTimelines(null);
        check(!visibleIn(label(panel, "Events"), panel), "Empty Events section is visible");
        SWEKLayer restored = plugin.restoreLayer(new JSONObject().put("icons", false));
        restored.setEnabled(true);
        Layers.restore(List.of(restored));
        click(events, 0, 1);
        AbstractButton icons = findButton(inspector, "Icons");
        check(icons.isEnabled() && !icons.isSelected() && find(inspector, JTree.class) == tree, "Restored canvas lost its Icons setting or filter tree");
        icons.doClick();
        check(restored.isIcons(), "Restored Icons control still targets the old canvas layer");
        Layers.remove(restored);
        check(!visibleIn(label(panel, "Events"), panel) && !SwingUtilities.isDescendingFrom(tree, inspector), "Removing the canvas kept its section or options");
        PluginManager.setActive(plugin, false);
    }

    private static JTable eventsTable(LayersPanel panel) {
        List<JTable> tables = new ArrayList<>();
        collect(panel, JTable.class, tables);
        return tables.getLast();
    }

    private static void checkRestoredViewpoint(JComponent inspector, CollapsiblePane viewpointCard) {
        for (ViewpointLayerOptions.CameraMode mode : ViewpointLayerOptions.CameraMode.values()) {
            JSONObject empty = new JSONObject().put("objects", new JSONArray());
            ViewpointLayer restored = new ViewpointLayer(new JSONObject().put("mode", mode.name())
                    .put("location", empty).put("equatorial", empty));
            restored.setEnabled(true);
            Layers.restore(List.of(restored));
            ViewpointLayerOptionsPanel viewpoint = find(inspector, ViewpointLayerOptionsPanel.class);
            JComboBox<?> modeBox = find(viewpoint, JComboBox.class);
            boolean hasOptions = mode == ViewpointLayerOptions.CameraMode.Location || mode == ViewpointLayerOptions.CameraMode.Heliosphere;
            check(modeBox.getSelectedItem() == mode, "Restored Viewpoint mode: " + mode);
            check((visibleViewpointOptions(viewpoint) != null) == hasOptions, "Restored options visibility: " + mode);
            if (hasOptions) {
                headerToggle(viewpointCard).doClick();
                ViewpointLayerOptions.CameraMode other = mode == ViewpointLayerOptions.CameraMode.Location
                        ? ViewpointLayerOptions.CameraMode.Heliosphere : ViewpointLayerOptions.CameraMode.Location;
                restored.setCameraMode(other);
                check(!viewpointCard.isExpanded() && modeBox.getSelectedItem() == other, "Model mode change reopened collapsed options or missed the mode box");
                restored.setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
                headerToggle(viewpointCard).doClick();
            }
        }
        Layers.getViewpointLayer().setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
    }

    private static void checkTimeCard(TimeSelectorPanel selector) {
        ImageRequestSettings settings = ImageRequestSettings.instance();
        long start = settings.start();
        long end = settings.end();
        try {
            settings.setInterval(start - TimeUtils.DAY_IN_MILLIS, end - TimeUtils.DAY_IN_MILLIS);
            check(selector.getStartTime() == settings.start() && selector.getEndTime() == settings.end(), "Time card did not follow the request settings");
            selector.setTime(start - 2 * TimeUtils.DAY_IN_MILLIS, end - 2 * TimeUtils.DAY_IN_MILLIS);
            check(settings.start() == selector.getStartTime() && settings.end() == selector.getEndTime(), "Time card edit did not reach the request settings");
        } finally {
            settings.setInterval(start, end);
        }
    }

    private static CollapsiblePane cardTitled(Component inspector, String title) {
        for (CollapsiblePane card : cardsOf(inspector)) {
            if (hasCardTitle(card, title))
                return card;
        }
        throw new AssertionError("Missing card: " + title);
    }

    // The master changes only through the row radio.
    private static void checkMaster(JTable images, CollapsiblePane card, ImageLayer selected, ImageLayer other) {
        ImageLayer master = Layers.getActiveImageLayer();
        check(master != selected, "Master check needs a selected non-master layer");
        clickLine(images, rowOf(images, other), LayersTableModel.NAME_COL, 0);
        check(images.getValueAt(images.getSelectedRow(), 0) == other && Layers.getActiveImageLayer() == master && hasCardTitle(card, other.getName()),
                "Row click did not show the other card or changed the master");
        clickLine(images, rowOf(images, selected), LayersTableModel.NAME_COL, 0);
        check(images.getValueAt(images.getSelectedRow(), 0) == selected && Layers.getActiveImageLayer() == master, "Row click changed the master");
        clickLine(images, rowOf(images, selected), LayersTableModel.ENABLED_COL, 1);
        check(Layers.getActiveImageLayer() == selected && isMasterRow(images, selected) && !isMasterRow(images, other), "Master radio did not set the master");
        check(images.getValueAt(images.getSelectedRow(), 0) == selected && hasCardTitle(card, selected.getName()), "Master radio changed the selection or the card");
        clickLine(images, rowOf(images, other), LayersTableModel.ENABLED_COL, 1);
        check(Layers.getActiveImageLayer() == other && isMasterRow(images, other) && !isMasterRow(images, selected)
                && images.getValueAt(images.getSelectedRow(), 0) == selected, "Radio of an unselected row did not set the master or changed the selection");
        Layers.setActiveImageLayer(selected);
        check(isMasterRow(images, selected) && !isMasterRow(images, other), "A master set outside the list, as by a state restore, is not shown");
        boolean enabled = other.isEnabled();
        clickLine(images, rowOf(images, other), LayersTableModel.ENABLED_COL, 0);
        check(other.isEnabled() != enabled && Layers.getActiveImageLayer() == selected && images.getValueAt(images.getSelectedRow(), 0) == selected,
                "Image checkbox changed the master or the selection");
        clickLine(images, rowOf(images, other), LayersTableModel.ENABLED_COL, 0);
    }

    private static boolean isMasterRow(JTable images, ImageLayer layer) {
        int row = rowOf(images, layer);
        Component enabled = images.prepareRenderer(images.getCellRenderer(row, LayersTableModel.ENABLED_COL), row, LayersTableModel.ENABLED_COL);
        return find(enabled, JRadioButton.class).isSelected();
    }

    private static void clickLine(JTable table, int row, int column, int line) {
        table.changeSelection(row, column, false, false);
        Rectangle cell = table.getCellRect(row, column, false);
        int lineHeight = cell.height / 2;
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                cell.x + cell.width / 2, cell.y + line * lineHeight + lineHeight / 2, 1, false, MouseEvent.BUTTON1));
    }

    private static int highlighted(List<JTable> tables) {
        int count = 0;
        for (JTable table : tables)
            count += table.getSelectedRowCount();
        return count;
    }

    private static JLabel label(Component component, String text) {
        if (component instanceof JLabel label && text.equals(label.getText()))
            return label;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                JLabel found = label(child, text);
                if (found != null)
                    return found;
            }
        }
        return null;
    }

    private static void clickHeader(LayersPanel panel, String title) {
        Component header = label(panel, title).getParent();
        header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 5, 5, 1, false, MouseEvent.BUTTON1));
    }

    private static List<CollapsiblePane> cardsOf(Component inspector) {
        List<CollapsiblePane> cards = new ArrayList<>();
        collect(inspector, CollapsiblePane.class, cards);
        return cards;
    }

    private static boolean visibleIn(Component component, Component root) {
        for (Component c = component; c != null; c = c.getParent()) {
            if (!c.isVisible())
                return false;
            if (c == root)
                return true;
        }
        return false;
    }

    private static void checkMovieOptions() {
        Settings.setProperty("video.format", ExportFormat.H265HQ.name());
        ViewState.setRecordingMode(ViewState.RecordingMode.SHOT);
        MoviePanel movie = MoviePanel.getInstance();
        Container options;
        try {
            Field optionsPanel = MoviePanel.class.getDeclaredField("optionsPanel");
            optionsPanel.setAccessible(true);
            options = (Container) optionsPanel.get(movie);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
        List<Component> components = new ArrayList<>();
        collect(options, Component.class, components);
        JComboBox<?> formatBox = null;
        for (Component component : components) {
            if (component instanceof JComboBox<?> box && box.getItemAt(0) instanceof ExportFormat)
                formatBox = box;
        }
        check(formatBox != null && !formatBox.isEnabled() && formatBox.getSelectedItem() == ExportFormat.H265HQ,
                "Initial Screenshot format state or saved video format");
        for (ExportFormat format : ExportFormat.values()) {
            findButton(options, ViewState.RecordingMode.LOOP.toString()).doClick();
            check(formatBox.isEnabled(), "Loop format disabled");
            formatBox.setSelectedItem(format);
            check(Settings.getProperty("video.format").equals(format.name()), "Video format selection not saved");
            findButton(options, ViewState.RecordingMode.SHOT.toString()).doClick();
            movie.recordingStatusChanged();
            check(!formatBox.isEnabled(), "Screenshot format enabled");
            check(formatBox.getSelectedItem() == format && Settings.getProperty("video.format").equals(format.name()),
                    "Screenshot overwrote video format");
            findButton(options, ViewState.RecordingMode.FREE.toString()).doClick();
            check(formatBox.isEnabled() && formatBox.getSelectedItem() == format,
                    "Unlimited recording did not retain video format");
        }
        ViewState.setRecordingMode(ViewState.RecordingMode.LOOP);
    }

    private static ViewpointLayerOptionsExpertPanel visibleViewpointOptions(Container viewpoint) {
        for (Component child : viewpoint.getComponents()) {
            if (child instanceof ViewpointLayerOptionsExpertPanel editor && editor.isVisible())
                return editor;
        }
        return null;
    }

    private static String locationTarget(ViewpointLayer layer) {
        return layer.getOptions().getLocationOptions().getContainer().getSelectedElements().getFirst().toString();
    }

    private static void checkFitsOptions() throws Exception {
        ImageLayer layer = UiThread.postAndWait(ImageLayer::create);
        try {
            CompletableFuture<Boolean> finished = UiThread.postAndWait(() -> {
                layer.load(List.of(Path.of("extra/test/data/solo_L2_eui-fsi174-image_20251002T150055171_V00.fits").toUri()));
                return layer.whenLoadFinished();
            });
            check(finished.get(30, TimeUnit.SECONDS), "FITS fixture failed to load");
            UiThread.postAndWait(() -> {
                check(layer.frames().hasFITS(), "Fixture is not FITS");
                checkViewpointTimeSync();
            });
        } finally {
            UiThread.postAndWait(() -> Layers.remove(layer));
        }
    }

    private static void checkPerLayerCards(JComponent inspector, JTable images, CollapsiblePane card, ImageLayer first, ImageLayer second) {
        second.setEnabled(true);
        Layers.fireLayerUpdated(second);
        selectLayer(images, first);
        findButton(find(inspector, ImageLayerOptions.class), Buttons.adjustmentsRight).doClick();
        selectLayer(images, second);
        ImageLayerOptions secondEditor = find(inspector, ImageLayerOptions.class);
        check(findButton(secondEditor, Buttons.adjustmentsDown) != null && visibleIn(controlNamed(secondEditor, "Slit"), inspector),
                "More Adjustments opened on one layer is closed on the other");
        findButton(secondEditor, Buttons.adjustmentsDown).doClick();
        selectLayer(images, first);
        ImageLayerOptions firstEditor = find(inspector, ImageLayerOptions.class);
        check(findButton(firstEditor, Buttons.adjustmentsRight) != null && !visibleIn(controlNamed(firstEditor, "Slit"), inspector),
                "More Adjustments closed on one layer is open on the other");

        headerToggle(card).doClick();
        check(!card.isExpanded(), "Layer card did not collapse");
        selectLayer(images, second);
        check(card.isExpanded() && visibleIn(secondEditor, inspector), "Collapsing one layer's card collapsed another's");
        selectLayer(images, first);
        check(!card.isExpanded() && !visibleIn(firstEditor, inspector), "Layer card lost its collapsed state");
        headerToggle(card).doClick();
        check(card.isExpanded(), "Layer card did not expand");
        second.setEnabled(false);
        Layers.fireLayerUpdated(second);
    }

    private static void selectLayer(JTable table, Layer layer) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (table.getValueAt(row, 0) == layer) {
                table.setRowSelectionInterval(row, row);
                return;
            }
        }
        throw new AssertionError("Missing layer: " + layer.getName());
    }

    private static void checkViewpointTimeSync() {
        long movieStart = Player.getStartTime();
        long movieEnd = Player.getEndTime();
        check(movieStart % 1000 != 0, "FITS fixture must retain fractional seconds");
        JSONObject empty = new JSONObject().put("objects", new JSONArray());
        JSONObject spiralState = new JSONObject().put("objects", new JSONArray()).put("spiral", true).put("spiralSpeed", 1370);
        ViewpointLayer layer = new ViewpointLayer(new JSONObject().put("location", empty).put("equatorial", spiralState));
        for (ViewpointLayerOptionsExpert options : List.of(layer.getOptions().getLocationOptions(), layer.getOptions().getEquatorialOptions())) {
            ViewpointLayerOptionsExpertPanel editor = new ViewpointLayerOptionsExpertPanel(options, () -> {});
            if (options.hasFrameOptions()) {
                JSlider slider = find(editor, JSlider.class);
                check(slider.isEnabled() && slider.getValue() == 1370, "Restored Spiral controls are not enabled at the saved speed");
            }
            AbstractButton sync = findButton(editor, "Follow movie time");
            check(sync.isSelected() && findOrNull(editor, TimeSelectorPanel.class) == null, "Viewpoint options have their own interval editor");
            check(options.getStartTime() == movieStart && options.getEndTime() == movieEnd, "Creating editor changed synchronized timestamps");
            sync.doClick();
            ImageRequestSettings settings = ImageRequestSettings.instance();
            check(!options.isSyncInterval() && options.getStartTime() == settings.start() && options.getEndTime() == settings.end(),
                    "Unchecked box did not use the requested interval");
            sync.doClick();
            check(options.isSyncInterval() && options.getStartTime() == movieStart && options.getEndTime() == movieEnd, "Time sync lost fractional movie timestamps");
        }
    }

    // FITS Settings in the real Inspector: scaling and clipping reach the layer, HDU and plane changes reload it.
    private static void checkFitsSettings() throws Exception {
        Path cube = Files.createTempFile("jhv-fits-selector-", ".fits");
        try (Fits fixture = new Fits("extra/test/data/fits/rice-row.fits")) {
            // Two image HDUs expose both selectors without depending on external PUNCH files.
            fixture.addHDU(fixture.read()[1]);
            fixture.write(cube.toFile());
        }
        LayersPanel layers = UiThread.postAndWait(LayersPanel::new);
        JComponent inspector = layers.getInspector();
        ImageLayer layer = UiThread.postAndWait(ImageLayer::create);
        ImageLayerOptions editor = UiThread.postAndWait(() -> find(inspector, ImageLayerOptions.class));
        try {
            CompletableFuture<Boolean> finished = UiThread.postAndWait(() -> {
                layer.load(List.of(cube.toUri()));
                return layer.whenLoadFinished();
            });
            check(finished.get(30, TimeUnit.SECONDS), "Cube fixture failed to load");
            UiThread.postAndWait(() -> {
                editor.refresh(layer);
                findButton(editor, Buttons.fitsRight).doClick();
                FITSSettings fits = find(editor, FITSSettings.class);
                check(visibleIn(fits, inspector), "FITS Settings did not open");
                findButton(fits, "Asinh").doClick();
                findButton(fits, "Range").doClick();
                ImageProcessingSettings.FITSParameters parameters = layer.getProcessingSettings().fitsParameters();
                check(parameters.scalingMode() == ImageProcessingSettings.ScalingMode.Beta && parameters.clippingMode() == ImageProcessingSettings.ClippingMode.Range,
                        "FITS Settings did not change the layer's scaling and clipping");
            });
            for (int step = 0; step < 2; step++) {
                int choice = step;
                CompletableFuture<Boolean> reloaded = UiThread.postAndWait(() -> {
                    FITSSettings fits = find(editor, FITSSettings.class);
                    if (choice == 0)
                        find(fits, JComboBox.class).setSelectedIndex(1);
                    else
                        find(fits, JSpinner.class).setValue(2);
                    return layer.whenLoadFinished();
                });
                check(reloaded.get(30, TimeUnit.SECONDS), "FITS selection reload failed");
                UiThread.postAndWait(() -> {
                    editor.refresh(layer);
                    FITSSettings fits = find(editor, FITSSettings.class);
                    check(find(fits, JComboBox.class).getSelectedIndex() == 1 && find(fits, JSpinner.class).getValue().equals(choice == 0 ? 1 : 2),
                            "HDU or plane selection was not retained after reload");
                    FITSSource source = (FITSSource) layer.frames().valueAt(0).source();
                    check(source.selection().equals(new ImageProcessingSettings.FITSSelection(2, choice)),
                            "Selectors did not reload the selected HDU and plane");
                });
            }
            CompletableFuture<Boolean> failedSelection = UiThread.postAndWait(() -> {
                layer.selectFITS(new ImageProcessingSettings.FITSSelection(2, 99));
                return layer.whenLoadFinished();
            });
            check(failedSelection.get(30, TimeUnit.SECONDS), "Failed selection removed the loaded layer");
            UiThread.postAndWait(() -> {
                FITSSettings fits = find(editor, FITSSettings.class);
                check(find(fits, JComboBox.class).getSelectedIndex() == 1 && find(fits, JSpinner.class).getValue().equals(2),
                        "Failed selection did not restore the displayed selection");
                FITSSource source = (FITSSource) layer.frames().valueAt(0).source();
                check(source.selection().equals(new ImageProcessingSettings.FITSSelection(2, 1)),
                        "Failed selection replaced the installed source");
            });
        } finally {
            UiThread.postAndWait(() -> Layers.remove(layer));
            Files.deleteIfExists(cube);
        }
    }

    private static Component controlNamed(Container parent, String text) {
        Component[] children = parent.getComponents();
        for (int index = 0; index < children.length; index++) {
            Component child = children[index];
            if ((child instanceof JLabel label && label.getText().trim().equals(text))
                    || (child instanceof AbstractButton button && text.equals(button.getText())))
                return children[index + 1];
            if (child instanceof Container container) {
                Component control = controlNamed(container, text);
                if (control != null)
                    return control;
            }
        }
        return null;
    }

    private static <T> void collect(Component component, Class<T> type, List<T> matches) {
        if (type.isInstance(component))
            matches.add(type.cast(component));
        if (component instanceof Container container) {
            for (Component child : container.getComponents())
                collect(child, type, matches);
        }
    }

    private static AbstractButton findButton(Component component, String text) {
        if (component instanceof AbstractButton button && text.equals(button.getText()))
            return button;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                AbstractButton found = findButton(child, text);
                if (found != null)
                    return found;
            }
        }
        return null;
    }

    private static int objectRow(JTable table, String name) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (table.getValueAt(row, 1).toString().equals(name))
                return row;
        }
        throw new AssertionError("Missing object: " + name);
    }

    // Offscreen nothing lays out the tables, and clicks land by cell bounds.
    private static void layout(JComponent component) {
        component.setSize(LayersPanel.PANE_WIDTH, component.getPreferredSize().height);
        layoutTree(component);
    }

    private static void layoutTree(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents())
                layoutTree(child);
        }
    }

    private static void click(JTable table, int row, int column) {
        table.changeSelection(row, column, false, false);
        Rectangle cell = table.getCellRect(row, column, false);
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                cell.x + cell.width / 2, cell.y + cell.height / 2, 1, false, MouseEvent.BUTTON1));
    }

    private static int rowNamed(JTable table, String name) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (((Layer) table.getValueAt(row, 0)).getName().equals(name))
                return row;
        }
        throw new AssertionError("Missing layer: " + name);
    }

    private static <T extends Component> T find(Component component, Class<T> type) {
        T found = findOrNull(component, type);
        if (found == null)
            throw new AssertionError("Missing component: " + type.getName());
        return found;
    }

    private static <T extends Component> T findOrNull(Component component, Class<T> type) {
        if (type.isInstance(component))
            return type.cast(component);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                T found = findOrNull(child, type);
                if (found != null)
                    return found;
            }
        }
        return null;
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
