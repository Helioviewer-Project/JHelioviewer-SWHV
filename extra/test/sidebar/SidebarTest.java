package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
import javax.swing.JFormattedTextField;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.astronomy.UpdateViewpoint;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.gui.MoviePanel;
import org.helioviewer.jhv.gui.PlotControls;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.time.TimeSelectorPanel;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.io.DataSources;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.layers.TimestampLayer;
import org.helioviewer.jhv.layers.ViewpointLayer;
import org.helioviewer.jhv.layers.swek.swing.SWEKLayerOptions;
import org.helioviewer.jhv.layers.viewpoint.SpaceObjectElement;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptions;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptionsExpert;
import org.helioviewer.jhv.movie.ExportFormat;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.source.FITSSource;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.EventTimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.band.BandType;
import org.helioviewer.jhv.timelines.gui.TimelinesGUI;
import org.helioviewer.jhv.timelines.radio.RadioData;

import org.json.JSONArray;
import org.json.JSONObject;

import nom.tam.fits.Fits;

public final class SidebarTest {

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        System.setProperty("java.io.tmpdir", System.getProperty("user.home"));
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        DataSources.initSources();
        try {
            UiThread.postAndWait(SidebarTest::checkSidebar);
            checkTypedTime();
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
        Layers.restore(Map.of());
        LayersPanel panel = new LayersPanel();
        JComponent inspector = panel.getInspector();
        ViewpointLayerOptionsPanel viewpoint = find(panel, ViewpointLayerOptionsPanel.class);
        TimeSelectorPanel timeSelector = find(panel, TimeSelectorPanel.class);
        List<JTable> tables = new ArrayList<>();
        collect(panel, JTable.class, tables);
        tables.removeIf(table -> SwingUtilities.getAncestorOfClass(TimeViewpointPanel.class, table) != null);
        JTable images = tables.get(0);
        JTable overlays = tables.get(1);
        JTable models = tables.get(2);
        InspectorPanel card = find(inspector, InspectorPanel.class);
        check(card.isVisible() && overlays.getSelectedRow() == 0, "Inspector does not open on the first overlay");
        check(images.getRowCount() == 0 && models.getRowCount() == 2 && models.getValueAt(0, 0) == Layers.getConnectionLayer()
                && overlays.getRowCount() == 5 && !hasRow(overlays, Layers.getConnectionLayer()), "Default category filtering");
        check(find(viewpoint, JComboBox.class).getSelectedItem() == ViewpointLayerOptions.CameraMode.Observer, "Default mode control");
        checkTimeCard(timeSelector);
        check(visibleIn(label(panel, "Images"), panel) && visibleIn(label(panel, "Overlays"), panel) && visibleIn(label(panel, "Models"), panel)
                && !visibleIn(label(panel, "Timelines"), panel), "Sections before Timelines is mounted");
        RadioData radio = new RadioData(null);
        TimelineLayers.add(radio);
        PlotControls plot = new PlotControls();
        TimelinesGUI timelinesGUI = new TimelinesGUI(panel, plot);
        JComponent timelineList = timelinesSection(timelinesGUI).getList();
        plot.layout(640, 480);
        check(!visibleIn(timelineList, panel) && !plot.isVisible(), "Timelines is visible before Show");
        timelinesGUI.setVisible(true);
        check(visibleIn(label(panel, "Timelines"), panel) && visibleIn(timelineList, panel) && plot.isVisible(),
                "Show did not reveal Timelines");
        JTable timelines = find(timelineList, JTable.class);
        tables.add(timelines);
        layout(panel);

        click(overlays, rowNamed(overlays, "FOV"), LayersTableModel.REMOVE_COL);
        check(overlays.getValueAt(overlays.getSelectedRow(), 0) == Layers.getLayers().stream().filter(layer -> layer.getName().equals("FOV")).findFirst().orElseThrow(),
                "A click on the right edge of a row without a remove button did not select it");
        int gridRow = rowNamed(overlays, "Grid");
        overlays.setRowSelectionInterval(gridRow, gridRow);
        Layer grid = (Layer) overlays.getValueAt(gridRow, 0);
        check(highlighted(tables) == 1 && hasCardTitle(card, "Grid"), "Overlay row did not take the single selection");
        ImageLayer first = ImageLayer.create();
        ImageLayer second = ImageLayer.create();
        check(images.getRowCount() == 2 && models.getRowCount() == 2 && overlays.getRowCount() == 5, "Image insertion changed model or overlay rows");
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
        checkInspectorHeader(inspector, images, overlays, card, first, second, grid);
        overlays.setRowSelectionInterval(gridRow, gridRow);
        check(images.getSelectedRow() == -1 && highlighted(tables) == 1, "Selecting an overlay kept the image highlighted");
        GridLayerOptions gridOptions = find(inspector, GridLayerOptions.class);
        check(hasCardTitle(card, "Grid") && findOrNull(inspector, ImageLayerOptions.class) == null, "Inspector did not show the selected overlay");
        grid.setEnabled(false);
        fireLayerUpdated(grid);
        check(!gridOptions.isEnabled() && !find(gridOptions, JSlider.class).isEnabled() && !headerCheckBox(card).isSelected(),
                "Hidden overlay settings enabled");
        click(overlays, rowNamed(overlays, "Grid"), LayersTableModel.ENABLED_COL);
        check(grid.isEnabled() && headerCheckBox(card).isSelected(), "Filtered visibility checkbox targeted the wrong layer");
        check(gridOptions.isEnabled() && find(gridOptions, JSlider.class).isEnabled(), "Visible overlay settings disabled");
        check(Layers.getActiveImageLayer() == first, "Overlay checkbox changed active image");
        click(overlays, rowNamed(overlays, "Grid"), LayersTableModel.ENABLED_COL);
        check(overlays.getValueAt(overlays.getSelectedRow(), 0) == grid && !gridOptions.isEnabled() && !headerCheckBox(card).isSelected(),
                "Visibility checkbox changed the selection or kept the card enabled");
        headerCheckBox(card).doClick();
        check(grid.isEnabled() && gridOptions.isEnabled() && headerCheckBox(card).isSelected(),
                "Inspector header checkbox did not enable the selected overlay");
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
                        && highlighted(tables) == 1,
                "Selecting Callisto did not replace the image card with the timeline card");
        selectLayer(images, first);
        ((LayersTableModel) images.getModel()).reorder(0, 2);
        check(images.getValueAt(0, 0) == second && images.getValueAt(1, 0) == first, "Filtered image reorder");
        images.setRowSelectionInterval(1, 1);
        check(Layers.getActiveImageLayer() == first, "Removal check needs the master selected");
        check(images.getColumnCount() == LayersTableModel.NAME_COL + 2 && models.getColumnCount() == images.getColumnCount()
                && overlays.getColumnCount() == images.getColumnCount(), "Layer name does not fill the space up to the remove column");
        Rectangle actions = images.getCellRect(1, LayersTableModel.REMOVE_COL, false);
        MouseEvent hover = new MouseEvent(images, MouseEvent.MOUSE_MOVED, 0, 0,
                actions.x + actions.width / 2, actions.y + 3 * actions.height / 4, 0, false);
        check("Local".equals(images.getToolTipText(hover)), "Local icon is missing below the remove glyph");
        clickLine(images, 1, LayersTableModel.REMOVE_COL, 1);
        check(images.getRowCount() == 2, "Clicking below the remove glyph removed an image");
        clickLine(images, 1, LayersTableModel.REMOVE_COL, 0);
        check(images.getRowCount() == 1 && images.getValueAt(0, 0) == second, "Filtered image deletion");
        check(Layers.getActiveImageLayer() == second && isMasterRow(images, second), "Removing the master did not promote the remaining layer in its row");
        check(images.getValueAt(images.getSelectedRow(), 0) == second && overlays.getSelectedRow() == -1 && highlighted(tables) == 1,
                "Removing the selected image did not select its neighbor alone");
        check(find(inspector, ImageLayerOptions.class) == secondOptions && hasCardTitle(card, second.getName())
                        && headerMenu(card) == null,
                "Removing the selected image did not move the card or switch back to a plain header label");

        int pfssRow = rowNamed(models, "PFSS");
        check(pfssRow == 1, "PFSS row not in Models");
        models.setRowSelectionInterval(pfssRow, pfssRow);
        JMenu modelsMenu = headerMenu(card);
        check(card.isVisible() && hasCardTitle(card, "PFSS") && modelsMenu != null, "PFSS card not shown");
        modelsMenu.doClick();
        check(MenuSelectionManager.defaultManager().getSelectedPath().length > 0
                        && modelsMenu.getItemCount() == 2 && menuItem(modelsMenu, "PFSS").isSelected(),
                "Models dropdown did not open or list both model rows");
        JMenuItem connectionItem = menuItem(modelsMenu, "Connection");
        MenuSelectionManager.defaultManager().clearSelectedPath();
        connectionItem.doClick(0);
        check(models.getValueAt(models.getSelectedRow(), 0) == Layers.getConnectionLayer() && hasCardTitle(card, "Connection")
                        && modelsMenu.getItemCount() == 0,
                "Models dropdown did not switch to Connection or clear its menu items");
        models.setRowSelectionInterval(pfssRow, pfssRow);
        models.clearSelection();
        check(!card.isVisible(), "Clearing the PFSS selection left its card");
        checkEventsEditor(panel, overlays);

        ViewpointLayer restored = new ViewpointLayer(new JSONObject().put("mode", "ObserverAt1au"));
        Layers.restore(Map.of(restored, true));
        viewpoint = find(panel, ViewpointLayerOptionsPanel.class);
        JComboBox<?> modeBox = find(viewpoint, JComboBox.class);
        check(modeBox.getSelectedItem() == ViewpointLayerOptions.CameraMode.ObserverAt1au, "Restored viewpoint editor is stale");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Observer);
        check(!restored.isEnabled() && DisplayController.getViewpointUpdate() == DisplayController.observer, "Observer selection did not turn off custom viewpoint");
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
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Location);
        check(camera.similar(DisplayController.cameraToJson()) && update == DisplayController.getViewpointUpdate(), "Reselecting Location changed camera state");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Observer);
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Location);
        check(locationTarget(restored).equals("Venus"), "Observer round trip lost its target");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Heliosphere);
        ViewpointLayerOptionsExpertPanel equatorialEditor = visibleViewpointOptions(viewpoint);
        check(equatorialEditor != null && equatorialEditor != locationEditor, "Mode selection did not show its own controls");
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
        check(visibleViewpointOptions(viewpoint) == null, "Observer shows options");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Location);
        check(visibleViewpointOptions(viewpoint) == locationEditor && locationTarget(restored).equals("Venus"), "Mode switch rebuilt Location options or lost its target");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Heliosphere);
        check(visibleViewpointOptions(viewpoint) == equatorialEditor, "Mode switch rebuilt Heliosphere options");
        modeBox.setSelectedItem(ViewpointLayerOptions.CameraMode.Observer);
        check(images.getRowCount() == 0 && models.getRowCount() == 2 && rowNamed(models, "PFSS") == 1 && overlays.getRowCount() == 5, "Restoration did not refresh category lists");

        checkTimelines(panel, tables, inspector);
        click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
        Container listParent = timelineList.getParent();
        plot.moveDivider(160);
        check(plot.sceneHeight() == 160, "Divider did not move");
        plot.doAccessibleAction(1);
        check(plot.sceneHeight() == 0 && !plot.sceneVisible(), "Maximized chart did not occupy the surface");
        plot.doAccessibleAction(1);
        check(plot.sceneHeight() == 160, "Restore lost divider position");
        plot.doAccessibleAction(0);
        check(plot.sceneHeight() == 460, "Collapsed chart did not leave the button row");
        plot.doAccessibleAction(0);
        check(plot.sceneHeight() == 160, "Expansion lost divider position");
        timelinesGUI.setVisible(false);
        check(!visibleIn(label(panel, "Timelines"), panel) && !plot.isVisible()
                && timelineList.getParent() == listParent && plot.sceneHeight() == 480 && !card.isVisible(),
                "Hide did not retain both components, collapse the split, and clear the Inspector");
        timelinesGUI.setVisible(true);
        check(visibleIn(timelineList, panel) && plot.isVisible() && plot.sceneHeight() == 160
                && hasCardTitle(card, radio.getName()), "Show did not restore the divider and timeline selection");

        timelinesGUI.setVisible(false);
        overlays.setRowSelectionInterval(0, 0);
        timelines.clearSelection();
        timelines.setRowSelectionInterval(rowOf(timelines, radio), rowOf(timelines, radio));
        check(overlays.getSelectedRow() == 0, "A hidden timeline selection displaced the overlay selection");
        timelinesGUI.setVisible(true);
        check(overlays.getSelectedRow() == 0 && timelines.getSelectedRow() == -1, "Show did not preserve the overlay selection");
        timelinesGUI.setVisible(false);
        TimelineLayers.remove(radio);
        checkRestoredViewpoint(panel);
        checkEventsRestore(overlays, inspector);
        checkMovieOptions();
    }

    private static LayersSection timelinesSection(TimelinesGUI timelinesGUI) {
        try {
            Field panel = TimelinesGUI.class.getDeclaredField("panel");
            panel.setAccessible(true);
            return (LayersSection) panel.get(timelinesGUI);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void checkTimelines(LayersPanel panel, List<JTable> tables, JComponent inspector) {
        JTable timelines = tables.getLast();
        JComponent list = (JComponent) timelines.getParent();
        int enabledColumn = 0;
        int removeColumn = timelines.getColumnCount() - 1;
        InspectorPanel card = find(inspector, InspectorPanel.class);
        layout(panel);
        AbstractButton stack = findButton(list, "Stack");
        check(visibleIn(stack, panel) && visibleIn(findButton(list, "Lock movie"), panel), "Plot options missing under the predefined plots");
        JComboBox<?> presets = find(list, JComboBox.class);
        EventTimelineLayer events = EventTimelineLayer.INSTANCE;
        RadioData radio = (RadioData) timelines.getValueAt(0, 0);
        Band outsidePreset = savedBand("Outside preset");
        Band presetBand = savedBand("Preset band");
        try {
            check(!hasRow(timelines, events) && highlighted(tables) == 0,
                    "Startup Events row took the selection before the window opened");
            clickHeader(panel, "Timelines");
            check(highlighted(tables) == 0, "Clicking the Timelines heading selected a row");
            click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
            check(hasCardTitle(card, radio.getName()) && highlighted(tables) == 1, "Selecting Callisto did not open its card");

            TimelineLayers.add(outsidePreset);
            TimelineLayers.add(presetBand);
            click(timelines, rowOf(timelines, presetBand), LayersTableModel.NAME_COL);
            find(cardContent(card), JFormattedTextField.class).setValue(1.5);
            check(presetBand.getObservationTime(0) == 1.5 * TimeUtils.DAY_IN_MILLIS, "Delay edit did not reach the band");
            setPredefinedGroups(list, Map.of("Test preset", List.of(presetBand.getBandType())));
            timelines.clearSelection();
            presets.setSelectedItem("Test preset");
            check(!hasRow(timelines, outsidePreset) && hasRow(timelines, presetBand) && ((LayersSection) list).getSelection().row() == presetBand
                            && hasRow(timelines, radio) && TimelineLayers.get().contains(events) && !hasRow(timelines, events),
                    "Choosing a preset in Layers must replace bands and select the first band while retaining non-band rows");
            check(find(cardContent(card), JFormattedTextField.class).getValue().equals(1.5),
                    "Rebuilt Inspector lost the retained band's delay");
        } finally {
            TimelineLayers.remove(outsidePreset);
            TimelineLayers.remove(presetBand);
            setPredefinedGroups(list, Map.of());
        }

        Band band = savedBand("Test band");
        try {
            list.addNotify();
            TimelineLayers.add(band);
            check(timelines.getValueAt(timelines.getSelectedRow(), 0) == band && card.isVisible() && hasCardTitle(card, "Test band") && highlighted(tables) == 1,
                    "Band card missing or untitled");
            selectLayer(tables.get(2), Layers.getConnectionLayer());
            check(timelines.getSelectedRow() == -1 && highlighted(tables) == 1 && hasCardTitle(card, "Connection"),
                    "Selecting a model kept the timeline row");
            click(timelines, rowOf(timelines, band), enabledColumn);
            click(timelines, rowOf(timelines, band), enabledColumn);
            check(timelines.getSelectedRow() == -1 && hasCardTitle(card, "Connection"), "A timeline checkbox moved the selection");
            click(timelines, rowOf(timelines, radio), removeColumn);
            check(timelines.getValueAt(timelines.getSelectedRow(), 0) == radio, "A click on the right edge of Callisto did not select it");
            selectLayer(tables.get(2), Layers.getConnectionLayer());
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
            click(timelines, rowOf(timelines, levels), removeColumn - 1);
            check(levels.isMulticolor() != multicolor && timelines.getValueAt(timelines.getSelectedRow(), 0) == band, "Swatch click did not toggle multicolor or changed the selection");
            TimelineLayers.remove(levels);
            Component bandOptions = cardContent(card);
            click(timelines, rowOf(timelines, radio), LayersTableModel.NAME_COL);
            check(card.isVisible() && hasCardTitle(card, radio.getName()) && !cardContent(card).isEnabled()
                            && stack.isEnabled(),
                    "Unchecked radio card missing or plot controls disabled");

            int bandRow = rowOf(timelines, band);
            timelines.setRowSelectionInterval(bandRow, bandRow);
            check(cardContent(card) == bandOptions && bandOptions.isEnabled(), "Band card not restored on reselection");
            click(timelines, bandRow, enabledColumn);
            check(!band.isEnabled() && !bandOptions.isEnabled() && !headerCheckBox(card).isSelected() && timelines.getValueAt(timelines.getSelectedRow(), 0) == band,
                    "Timeline checkbox changed the selection or kept the card enabled");
            headerCheckBox(card).doClick();
            check(band.isEnabled() && bandOptions.isEnabled() && headerCheckBox(card).isSelected(),
                    "Inspector header checkbox did not enable the timeline card again");

            JMenu timelineMenu = headerMenu(card);
            check(timelineMenu != null, "Timeline header menu missing with two timeline layers");
            timelineMenu.doClick();
            check(MenuSelectionManager.defaultManager().getSelectedPath().length > 0 && timelineMenu.getItemCount() == 2,
                    "Timeline header dropdown did not list both timeline layers");
            JMenuItem radioItem = menuItem(timelineMenu, radio.getName());
            MenuSelectionManager.defaultManager().clearSelectedPath();
            radioItem.doClick(0);
            check(timelines.getValueAt(timelines.getSelectedRow(), 0) == radio && hasCardTitle(card, radio.getName())
                            && timelineMenu.getItemCount() == 0,
                    "Timeline header dropdown did not switch the selected timeline layer or clear on close");

            // Removing an unselected timeline row while the menu is open dismisses it and collapses back to a plain label.
            timelineMenu.doClick();
            check(MenuSelectionManager.defaultManager().getSelectedPath().length > 0, "Timeline menu did not open before row removal");
            click(timelines, rowOf(timelines, band), removeColumn);
            check(!TimelineLayers.get().contains(band) && timelines.getValueAt(timelines.getSelectedRow(), 0) == radio
                            && hasCardTitle(card, radio.getName()) && headerMenu(card) == null
                            && MenuSelectionManager.defaultManager().getSelectedPath().length == 0 && timelineMenu.getItemCount() == 0,
                    "Removing an unselected timeline row did not dismiss the open menu and switch back to a plain label");

            // Verify immediate title fitting (middle ellipsis) when shrinking and growing the Inspector.
            Band longBand = savedBand("GOES-18 XRS-B Long Wavelength 1-Minute Averages");
            try {
                TimelineLayers.add(longBand);
                timelines.setRowSelectionInterval(rowOf(timelines, longBand), rowOf(timelines, longBand));
                JMenu longMenu = headerMenu(card);
                check(longMenu != null, "Long timeline header menu missing");
                layoutInspectorWidth(card, 200);
                String narrow = longMenu.getText();
                check(narrow.contains("…") && !narrow.equals(longBand.getName()), "Long timeline title was not middle-ellipsized on first narrow layout");
                layoutInspectorWidth(card, 380);
                String wide = longMenu.getText();
                check(wide.length() > narrow.length(), "Growing the Inspector left the timeline title clipped to the old width");
                layoutInspectorWidth(card, 200);
                check(longMenu.getText().equals(narrow), "Shrinking the Inspector did not re-clip the timeline title immediately");
            } finally {
                TimelineLayers.remove(longBand);
            }

            TimelineLayers.add(band);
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

    private static Component cardContent(InspectorPanel card) {
        Container body = (Container) card.getComponent(1);
        return body.getComponentCount() == 0 ? null : body.getComponent(0);
    }

    private static JCheckBox headerCheckBox(InspectorPanel card) {
        return find(card.getComponent(0), JCheckBox.class);
    }

    private static JMenu headerMenu(InspectorPanel card) {
        return findOrNull(card.getComponent(0), JMenu.class);
    }

    private static boolean hasCardTitle(InspectorPanel card, String title) {
        JMenu menu = headerMenu(card);
        if (menu != null)
            return title.equals(menu.getText());
        JLabel label = findOrNull(card.getComponent(0), JLabel.class);
        return label != null && title.equals(label.getText());
    }

    private static JMenuItem menuItem(JMenu menu, String text) {
        for (int index = 0; index < menu.getItemCount(); index++) {
            JMenuItem item = menu.getItem(index);
            if (item != null && text.equals(item.getText()))
                return item;
        }
        throw new AssertionError("Missing menu item: " + text);
    }

    private static SWEKLayer swekLayer() {
        return (SWEKLayer) Layers.getLayers().stream().filter(layer -> layer instanceof SWEKLayer).findFirst().orElseThrow();
    }

    private static void checkEventsEditor(LayersPanel panel, JTable overlays) {
        TimelineLayers.add(EventTimelineLayer.INSTANCE);
        JComponent inspector = panel.getInspector();
        SWEKLayer swek = swekLayer();
        int row = rowNamed(overlays, "Events");
        check(label(panel, "Events") == null && overlays.getValueAt(row, 0) == swek, "Events is not an overlay");
        click(overlays, row, LayersTableModel.NAME_COL);
        SWEKLayerOptions card = find(inspector, SWEKLayerOptions.class);
        AbstractButton images = findButton(card, "Images");
        AbstractButton timelines = findButton(card, "Timelines");
        JTree tree = find(card, JTree.class);
        timelines.doClick();
        check(EventTimelineLayer.INSTANCE.isEnabled() == timelines.isSelected(), "Timelines checkbox does not target the event timeline");
        images.doClick();
        check(!swek.isImages() && swek.isEnabled(), "Images checkbox does not turn off drawing on images alone");
        click(overlays, row, LayersTableModel.ENABLED_COL);
        check(!swek.isEnabled() && !images.isEnabled() && !tree.isEnabled(), "Disabled Events overlay left its card enabled");
        click(overlays, row, LayersTableModel.ENABLED_COL);
        check(swek.isEnabled() && images.isEnabled() && tree.isEnabled(), "Enabled Events overlay left its card disabled");
    }

    private static void checkEventsRestore(JTable overlays, JComponent inspector) {
        SWEKLayer restored = new SWEKLayer(new JSONObject().put("icons", false));
        Layers.restore(Map.of(restored, true));
        click(overlays, rowOf(overlays, restored), LayersTableModel.NAME_COL);
        AbstractButton icons = findButton(find(inspector, SWEKLayerOptions.class), "Icons");
        check(!icons.isSelected(), "Restored Events card lost its Icons setting");
        icons.doClick();
        check(restored.isIcons(), "Restored Events card targets the old layer");
    }

    private static void checkRestoredViewpoint(JComponent panel) {
        for (ViewpointLayerOptions.CameraMode mode : ViewpointLayerOptions.CameraMode.values()) {
            JSONObject empty = new JSONObject().put("objects", new JSONArray());
            ViewpointLayer restored = new ViewpointLayer(new JSONObject().put("mode", mode.name())
                    .put("location", empty).put("equatorial", empty));
            Layers.restore(Map.of(restored, true));
            ViewpointLayerOptionsPanel viewpoint = find(panel, ViewpointLayerOptionsPanel.class);
            JComboBox<?> modeBox = find(viewpoint, JComboBox.class);
            boolean hasOptions = mode == ViewpointLayerOptions.CameraMode.Location || mode == ViewpointLayerOptions.CameraMode.Heliosphere;
            check(modeBox.getSelectedItem() == mode, "Restored Viewpoint mode: " + mode);
            check((visibleViewpointOptions(viewpoint) != null) == hasOptions, "Restored options visibility: " + mode);
            if (hasOptions) {
                ViewpointLayerOptions.CameraMode other = mode == ViewpointLayerOptions.CameraMode.Location
                        ? ViewpointLayerOptions.CameraMode.Heliosphere : ViewpointLayerOptions.CameraMode.Location;
                restored.setCameraMode(other);
                check(modeBox.getSelectedItem() == other, "Model mode change missed the mode box");
                restored.setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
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

    // The master changes only through the row clock.
    private static void checkMaster(JTable images, InspectorPanel card, ImageLayer selected, ImageLayer other) {
        ImageLayer master = Layers.getActiveImageLayer();
        check(master != selected, "Master check needs a selected non-master layer");
        clickLine(images, rowOf(images, other), LayersTableModel.NAME_COL, 0);
        check(images.getValueAt(images.getSelectedRow(), 0) == other && Layers.getActiveImageLayer() == master && hasCardTitle(card, other.getName()),
                "Row click did not show the other card or changed the master");
        clickLine(images, rowOf(images, selected), LayersTableModel.NAME_COL, 0);
        check(images.getValueAt(images.getSelectedRow(), 0) == selected && Layers.getActiveImageLayer() == master, "Row click changed the master");
        check(!isMasterRow(images, selected) && !isMasterRow(images, other), "Non-hovered non-master row showed clock");
        Rectangle hoverCell = images.getCellRect(rowOf(images, selected), LayersTableModel.ENABLED_COL, false);
        images.dispatchEvent(new MouseEvent(images, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0,
                hoverCell.x + hoverCell.width / 2, hoverCell.y + 3 * hoverCell.height / 4, 0, false));
        check(isMasterRow(images, selected), "Hovering a non-master row did not reveal the clock");
        images.dispatchEvent(new MouseEvent(images, MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0, -1, -1, 0, false));
        check(!isMasterRow(images, selected), "Exiting the image table left the hover clock visible");
        clickLine(images, rowOf(images, selected), LayersTableModel.ENABLED_COL, 1);
        check(Layers.getActiveImageLayer() == selected && isMasterRow(images, selected) && !isMasterRow(images, other), "Master clock did not set the master");
        check(images.getValueAt(images.getSelectedRow(), 0) == selected && hasCardTitle(card, selected.getName()), "Master clock changed the selection or the card");
        clickLine(images, rowOf(images, other), LayersTableModel.ENABLED_COL, 1);
        check(Layers.getActiveImageLayer() == other && isMasterRow(images, other) && !isMasterRow(images, selected)
                && images.getValueAt(images.getSelectedRow(), 0) == selected, "Clock of an unselected row did not set the master or changed the selection");
        // Verify hovering a non-master row does not taint the unselected master clock foreground.
        images.dispatchEvent(new MouseEvent(images, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0,
                hoverCell.x + hoverCell.width / 2, hoverCell.y + 3 * hoverCell.height / 4, 0, false));
        isMasterRow(images, selected);
        Component masterCell = images.prepareRenderer(images.getCellRenderer(rowOf(images, other), LayersTableModel.ENABLED_COL),
                rowOf(images, other), LayersTableModel.ENABLED_COL);
        check(images.getForeground().equals(find(masterCell, JLabel.class).getForeground()),
                "Hovering a non-master row dimmed the unselected master clock");
        images.dispatchEvent(new MouseEvent(images, MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0, -1, -1, 0, false));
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
        return Buttons.clock.equals(find(enabled, JLabel.class).getText());
    }

    private static void clickLine(JTable table, int row, int column, int line) {
        Rectangle cell = table.getCellRect(row, column, false);
        int lineHeight = cell.height / 2;
        clickAt(table, cell.x + cell.width / 2, cell.y + line * lineHeight + lineHeight / 2);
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

    private static boolean visibleIn(Component component, Component root) {
        for (Component c = component; c != null; c = c.getParent()) {
            if (!c.isVisible())
                return false;
            if (c == root)
                return true;
        }
        return false;
    }

    private static void checkTypedTime() throws Exception {
        long day = TimeUtils.DAY_IN_MILLIS;
        JFrame frame = new JFrame();
        TimeSelectorPanel selector = new TimeSelectorPanel();
        List<JComponent> components = new ArrayList<>();
        UiThread.postAndWait(() -> {
            frame.add(selector);
            frame.pack();
            frame.setVisible(true);
            frame.toFront();
            selector.setTime(20_000 * day, 20_010 * day);
            collect(selector, JComponent.class, components);
        });
        JTextField start = (JTextField) components.stream().filter(c -> "Start".equals(c.getToolTipText())).findFirst().orElseThrow();
        JComponent shift = components.stream().filter(c -> "Shift forward one day".equals(c.getToolTipText())).findFirst().orElseThrow();
        for (int i = 0; i < 50 && !start.isFocusOwner(); i++) {
            UiThread.postAndWait(() -> start.requestFocus());
            Thread.sleep(100);
        }
        check(start.isFocusOwner(), "The test window did not get the keyboard focus");
        UiThread.postAndWait(() -> start.setText(TimeUtils.formatShort(19_990 * day)));
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
            UiThread.postAndWait(() -> shift.dispatchEvent(new MouseEvent(shift, id, 0, InputEvent.BUTTON1_DOWN_MASK, 6, 6, 1, false, MouseEvent.BUTTON1)));
            Thread.sleep(300);
        }
        UiThread.postAndWait(frame::dispose);
        check(selector.getStartTime() == 19_991 * day, "Shift lost the typed time");
    }

    private static void checkMovieOptions() {
        Settings.setProperty("video.format", ExportFormat.H265HQ.name());
        ViewState.setRecordingMode(ViewState.RecordingMode.SHOT);
        MoviePanel movie = new MoviePanel();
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

    private static void checkInspectorHeader(JComponent inspector, JTable images, JTable overlays, InspectorPanel card,
                                             ImageLayer first, ImageLayer second, Layer grid) {
        second.setEnabled(true);
        fireLayerUpdated(second);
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

        JCheckBox headerBox = headerCheckBox(card);
        check(headerBox.isSelected() && first.isEnabled()
                        && ("Show " + first.getName()).equals(headerBox.getAccessibleContext().getAccessibleName()),
                "Inspector header checkbox out of sync with enabled image");
        headerBox.doClick();
        check(!first.isEnabled() && !headerBox.isSelected() && !firstEditor.isEnabled(),
                "Inspector header checkbox did not disable the selected image");
        headerBox.doClick();
        check(first.isEnabled() && headerBox.isSelected() && firstEditor.isEnabled(),
                "Inspector header checkbox did not re-enable the selected image");

        JMenu imageMenu = headerMenu(card);
        check(imageMenu != null, "Multi-image section missing header switcher menu");
        imageMenu.doClick();
        check(imageMenu.getItemCount() == 2 && imageMenu.getItem(0).isSelected() && !imageMenu.getItem(1).isSelected(),
                "Image switcher menu did not match the current section and selection");
        JMenuItem secondItem = imageMenu.getItem(1);
        MenuSelectionManager.defaultManager().clearSelectedPath();
        secondItem.doClick(0);
        check(images.getValueAt(images.getSelectedRow(), 0) == second && find(inspector, ImageLayerOptions.class) == secondEditor
                        && imageMenu.getItemCount() == 0,
                "Image switcher menu did not move selection and Inspector to the chosen image or clear its items");

        // Verify non-timeline end ellipsis in JMenu mode fits before the chevron on narrow widths.
        String longTitle = "solo_L2_eui-fsi174-image_20261122T120009_very_long_name";
        layoutInspectorWidth(card, 200);
        card.showSelection(new LayersSection() {
            @Override
            public JComponent getList() { return images; }
            @Override
            public Selection getSelection() { return new Selection(second, longTitle, secondEditor, true); }
            @Override
            public List<Item> getItems() { return List.of(new Item(first, first.getName()), new Item(second, longTitle)); }
            @Override
            public void selectRow(Object row) {}
            @Override
            public void setRowEnabled(Object row, boolean enabled) {}
            @Override
            public void clearSelection() {}
            @Override
            public void setChangeListener(Runnable listener) {}
        }, new LayersSection.Selection(second, longTitle, secondEditor, true));
        layoutInspectorWidth(card, 200);
        String clippedImage = headerMenu(card).getText();
        check(clippedImage.endsWith("…") && !clippedImage.equals(longTitle),
                "Long non-timeline title was not end-ellipsized in menu mode");

        selectLayer(overlays, grid);
        JMenu overlayMenu = headerMenu(card);
        check(overlayMenu != null, "Overlays section missing header switcher menu");
        overlayMenu.doClick();
        check(overlayMenu.getItemCount() == overlays.getRowCount() && menuItem(overlayMenu, "Grid").isSelected(),
                "Switching to Overlays did not update the Inspector dropdown to Overlays");
        JMenuItem timestampItem = menuItem(overlayMenu, "Timestamp");
        MenuSelectionManager.defaultManager().clearSelectedPath();
        timestampItem.doClick(0);
        check(overlays.getValueAt(overlays.getSelectedRow(), 0) instanceof TimestampLayer
                        && hasCardTitle(card, "Timestamp"),
                "Overlay switcher menu did not switch selection to Timestamp");

        selectLayer(images, first);
        second.setEnabled(false);
        fireLayerUpdated(second);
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
            UiThread.postAndWait(() -> check(label(editor, "Loading…") != null && label(editor, "1 frame") == null,
                    "Image Options showed the placeholder as a loaded time range"));
            CompletableFuture<Boolean> finished = UiThread.postAndWait(() -> {
                layer.load(List.of(cube.toUri()));
                return layer.whenLoadFinished();
            });
            check(finished.get(30, TimeUnit.SECONDS), "Cube fixture failed to load");
            UiThread.postAndWait(() -> {
                check(label(editor, "1 frame") != null && label(editor, "Loading…") == null
                                && label(editor, TimeUtils.format(layer.getStartTime())) != null,
                        "Image Options did not refresh the time range and frame count after loading");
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

    private static void layoutInspectorWidth(InspectorPanel card, int width) {
        card.setSize(width, card.getPreferredSize().height);
        layoutTree(card);
    }

    private static void layoutTree(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents())
                layoutTree(child);
        }
    }

    private static void click(JTable table, int row, int column) {
        Rectangle cell = table.getCellRect(row, column, false);
        clickAt(table, cell.x + cell.width / 2, cell.y + cell.height / 2);
    }

    // Press, release and click, as a mouse does, so the table decides the selection itself.
    private static void clickAt(JTable table, int x, int y) {
        long when = System.currentTimeMillis();
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_PRESSED, when, MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_RELEASED, when, 0, x, y, 1, false, MouseEvent.BUTTON1));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, when, 0, x, y, 1, false, MouseEvent.BUTTON1));
    }

    private static int rowNamed(JTable table, String name) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (((Layer) table.getValueAt(row, 0)).getName().equals(name))
                return row;
        }
        throw new AssertionError("Missing layer: " + name);
    }

    private static void setPredefinedGroups(JComponent list, Map<String, List<BandType>> groups) {
        try {
            Method method = list.getClass().getDeclaredMethod("setPredefinedGroups", Map.class);
            method.setAccessible(true);
            method.invoke(list, groups);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void fireLayerUpdated(Layer layer) {
        try {
            Method method = Layers.class.getDeclaredMethod("fireLayerUpdated", Layer.class);
            method.setAccessible(true);
            method.invoke(null, layer);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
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
