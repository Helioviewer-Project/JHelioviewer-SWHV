package org.helioviewer.jhv.gui.component;

import java.awt.Font;

import org.helioviewer.jhv.gui.UIGlobals;

public class Buttons {

    public static Font getMaterialFont(float size) {
        return UIGlobals.uiFontMDI.deriveFont(size);
    }

    public static final String clock = MaterialDesign.CLOCK.toString();
    public static final String close = MaterialDesign.CLOSE.toString();
    public static final String play = MaterialDesign.PLAY.toString();
    public static final String pause = MaterialDesign.PAUSE.toString();
    public static final String stepBackward = MaterialDesign.STEP_BACKWARD.toString();
    public static final String stepForward = MaterialDesign.STEP_FORWARD.toString();
    public static final String record = MaterialDesign.RECORD.toString();
    public static final String settings = MaterialDesign.TUNE.toString();
    public static final String fileOutline = MaterialDesign.FILE_OUTLINE.toString();
    public static final String downloadGlyph = MaterialDesign.DOWNLOAD.toString();
    public static final String chevronDownGlyph = MaterialDesign.CHEVRON_DOWN.toString();
    public static final String chevronRightGlyph = MaterialDesign.CHEVRON_RIGHT.toString();
    public static final String chevronUpGlyph = MaterialDesign.CHEVRON_UP.toString();

    public static final String chevronRight = "<html><font face='Material Design Icons' size=3>" +
            MaterialDesign.CHEVRON_RIGHT + "</font>&nbsp;";
    public static final String chevronDown = "<html><font face='Material Design Icons' size=3>" +
            MaterialDesign.CHEVRON_DOWN + "</font>&nbsp;";

    public static final String fitsRight = chevronRight + "FITS&nbsp;Settings";
    public static final String fitsDown = chevronDown + "FITS&nbsp;Settings";

    public static final String adjustmentsRight = chevronRight + "More&nbsp;Adjustments";
    public static final String adjustmentsDown = chevronDown + "More&nbsp;Adjustments";

    public static final String syncLayers = "<html>&nbsp;<font face='Material Design Icons' size=4>" +
            MaterialDesign.SYNC + "</font>&nbsp;Reload&nbsp;All&nbsp;Layers";

    public static final String sync = button(MaterialDesign.SYNC);
    public static final String info = button(MaterialDesign.INFORMATION_VARIANT);
    public static final String download = button(MaterialDesign.DOWNLOAD);
    // No padding, so the glyph lines up with the remove column of the rows below.
    public static final String add = "<html><span style='font-size:12px;font-weight:bold'><font face='Material Design Icons'>" + MaterialDesign.PLUS + "</font>";
    public static final String sectionInfo = "<html><span style='font-size:12px'><font face='Material Design Icons'>" + MaterialDesign.INFORMATION_VARIANT + "</font>";

    public static final String invert = button(MaterialDesign.INVERT_COLORS);
    public static final String corona = button(MaterialDesign.WHITE_BALANCE_SUNNY);

    public static final String calendar = button(MaterialDesign.CALENDAR);
    public static final String earlier = button(MaterialDesign.ARROW_LEFT);
    public static final String later = button(MaterialDesign.ARROW_RIGHT);

    private static String button(MaterialDesign uc) {
        return "<html><span style='font-size:12px'>&nbsp;<font face='Material Design Icons'>" + uc + "</font>&nbsp;";
    }

    // toolbar

    private static String toolBar(MaterialDesign uc) {
        return "<html><center><font face='Material Design Icons' size=5>" + uc + "</font>";
    }

    private static String toolBarMenu(MaterialDesign uc) {
        return toolBar(uc) + "&nbsp;<font face='Material Design Icons' size=3>" + MaterialDesign.CHEVRON_DOWN + "</font>";
    }

    public static final String annotate = toolBarMenu(MaterialDesign.SHAPE_POLYGON_PLUS);
    public static final String axis = toolBar(MaterialDesign.BACKUP_RESTORE);
    public static final String diffRotation = toolBar(MaterialDesign.CHART_GANTT);
    public static final String inspector = toolBar(MaterialDesign.INSPECTOR);
    public static final String multiview = toolBar(MaterialDesign.BORDER_ALL);
    public static final String offDisk = toolBar(MaterialDesign.WEATHER_SUNNY);
    public static final String pan = toolBar(MaterialDesign.CURSOR_MOVE);
    public static final String projection = toolBarMenu(MaterialDesign.CUBE_OUTLINE);
    public static final String resetCamera = toolBar(MaterialDesign.IMAGE_FILTER_CENTER_FOCUS);
    public static final String resetCameraAxis = toolBar(MaterialDesign.DEBUG_STEP_OUT);
    public static final String rotate = toolBar(MaterialDesign.ROTATE_3D);
    public static final String rotate90 = toolBarMenu(MaterialDesign.ROTATE_90);
    public static final String sidebar = toolBar(MaterialDesign.SIDEBAR);
    public static final String track = toolBar(MaterialDesign.CROSSHAIRS_GPS);
    public static final String zoomFit = toolBar(MaterialDesign.CROP_LANDSCAPE);
    public static final String zoomIn = toolBar(MaterialDesign.MAGNIFY_PLUS);
    public static final String zoomOne = toolBar(MaterialDesign.NUMERIC_1_BOX_OUTLINE);
    public static final String zoomOut = toolBar(MaterialDesign.MAGNIFY_MINUS);

}
