package org.helioviewer.jhv.timelines.image;

import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.layers.ImageData;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.opengl.Transform;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.YAxis;

import org.json.JSONObject;

// The timeline row of all enabled image layers, a column per frame as it is shown, on each layer's grid of bins:
// a sector over height or the central meridian over latitude.
public final class ImageSlice extends TimelineLayer {

    public enum Mode {
        Height("TimeHeight"), Latitude("TimeLatitude");

        private final String label;

        Mode(String _label) {
            label = _label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final ImageSlice instance = new ImageSlice();
    private static final int MARK_SIZE = 6;
    private static final Color MARK_COLOR = Color.YELLOW;
    private static final byte[] WEDGE_COLOR = Colors.Yellow.bytes();

    public static ImageSlice instance() {
        return instance;
    }

    private record Mark(long time, double height) {}

    private final YAxis heightAxis = new YAxis(1, 30, new YAxis.YAxisPositiveIdentityScale("Rsun"));
    private final YAxis latitudeAxis = new YAxis(-90, 90, new YAxis.YAxisIdentityScale("°"));
    private final IdentityHashMap<ImageLayer, Columns> columns = new IdentityHashMap<>(); // empty while disabled
    private double[] fitted; // the span the axis was last reset to
    private Mode mode = Mode.Height;

    private final GLSLLine wedgeLine = new GLSLLine(true);
    private final BufVertex wedgeBuf = new BufVertex();
    private double positionAngle = 90;
    private double width = 10;
    private final ArrayList<ArrayList<Mark>> tracks = new ArrayList<>(); // unconnected polylines, none empty
    private boolean open; // the last track takes new marks

    private final Layers.Listener layersListener = new Layers.Listener() {
        @Override
        public void imageLayersArranged() {
            columns.keySet().retainAll(Layers.getImageLayers());
            if (!enabled)
                return;
            fitAxis();
            DrawController.drawRequest();
        }
    };

    private ImageSlice() {
        enabled = false;
        Layers.addListener(layersListener);
    }

    public Mode getMode() {
        return mode;
    }

    // Another slice needs other grids: every layer starts again from its shown frame.
    public void setMode(Mode _mode) {
        if (mode == _mode)
            return;
        mode = _mode;
        tracks.clear();
        open = false;
        columns.clear();
        fitted = null;
        resample();
        DrawController.layoutChanged();
    }

    // What the row takes from a frame of the list over its interval, with the current settings.
    private Columns.Sampling sampling(Frames frames, Frames.Frame frame, Columns.Interval interval) {
        return mode == Mode.Height ? new Sector(positionAngle, width) : Meridian.of(frames, frame, interval);
    }

    // Heights are shown against their median, latitudes as they are.
    private boolean relative() {
        return mode == Mode.Height;
    }

    @Override
    public void setEnabled(boolean _enabled) {
        super.setEnabled(_enabled);
        fitted = null;
        resample();
    }

    // Every layer again from its shown frame, on the same grid; the other frames follow as they are shown.
    void resample() {
        if (enabled) {
            columns.replaceAll((layer, old) -> new Columns(old.origin, old.grid(), relative()));
            addShown();
        } else
            columns.clear();
        fitAxis();
        DrawController.drawRequest();
        DisplayController.render();
    }

    // The frames shown now, as when Timelines is shown again.
    public void addShown() {
        for (ImageLayer layer : Layers.getImageLayers()) {
            ImageData data = layer.getImageData();
            if (data != null)
                add(layer, data);
        }
    }

    // A frame shown by the layer, while Timelines is shown; new frames or processing give the layer new columns, new frames a new grid.
    public void add(ImageLayer layer, ImageData data) {
        if (!enabled || !Timelines.isShown())
            return;
        ImageProcessingSettings settings = layer.getProcessingSettings();
        Columns.Origin origin = new Columns.Origin(layer.frames(), settings.getFilter(), settings.fitsParameters());
        Columns old = columns.get(layer), current = old;
        if (old == null || !old.origin.equals(origin)) {
            current = new Columns(origin, old != null && old.origin.frames() == origin.frames() ? old.grid() : null, relative());
            columns.put(layer, current);
        }
        Frames.Frame frame = data.frame();
        Columns.Interval interval = Columns.Interval.of(origin.frames(), frame.time());
        if (!current.add(data, sampling(origin.frames(), frame, interval), interval) && current == old)
            return;
        fitAxis();
        DrawController.dataChanged();
    }

    @Nullable
    private Columns contributing(ImageLayer layer) {
        Columns c = columns.get(layer);
        return layer.isEnabled() && c != null && c.grid() != null ? c : null;
    }

    @Override
    public void prepare(Rectangle area, TimeAxis axis, Point pointer) {
        for (ImageLayer layer : Layers.getImageLayers()) {
            Columns c = contributing(layer);
            if (c != null)
                c.prepare();
        }
    }

    // Layers draw in image view order, each over the ones before it where it has data, at device resolution.
    @Override
    public void draw(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis) {
        int w = (int) (Math.round(g.scaleX() * (graphArea.x + graphArea.width)) - Math.round(g.scaleX() * graphArea.x));
        int h = (int) (Math.round(g.scaleY() * (graphArea.y + graphArea.height)) - Math.round(g.scaleY() * graphArea.y));
        if (w <= 0 || h <= 0)
            return;
        double[] valueOfRow = new double[h];
        YAxis.Mapper yMapper = getYAxis().mapper(0, h);
        for (int row = 0; row < h; row++)
            valueOfRow[row] = yMapper.pixelToScaled(row);
        TimeAxis.Mapper xMapper = timeAxis.mapper(0, w);

        for (ImageLayer layer : Layers.getImageLayers()) {
            Columns c = contributing(layer);
            if (c != null)
                c.draw(g, graphArea, w, valueOfRow, xMapper);
        }
    }

    @Override
    public boolean fillsArea() {
        return true;
    }

    @Override
    public YAxis getYAxis() {
        return mode == Mode.Height ? heightAxis : latitudeAxis;
    }

    @Override
    public void zoomToFitAxis() {
        resetAxis();
    }

    @Override
    public void resetAxis() {
        fitted = null;
        fitAxis();
    }

    // Keeps the user's zoom while the span of the contributing layers stays the same.
    private void fitAxis() {
        double[] span = span();
        if (span != null && !Arrays.equals(span, fitted)) {
            fitted = span;
            getYAxis().reset(span[0], span[1]);
        }
    }

    // The grids of all contributing layers; null without any.
    @Nullable
    double[] span() {
        double start = Double.POSITIVE_INFINITY, end = Double.NEGATIVE_INFINITY;
        for (ImageLayer layer : Layers.getImageLayers()) {
            Columns c = contributing(layer);
            if (c != null) {
                start = Math.min(start, c.grid().start());
                end = Math.max(end, c.grid().end());
            }
        }
        return start < end ? new double[] {start, end} : null;
    }

    @Nullable
    @Override
    public Color getDataColor() {
        return null;
    }

    @Override
    public boolean isDownloading() {
        return false;
    }

    @Override
    public boolean hasData() {
        for (ImageLayer layer : Layers.getImageLayers()) {
            Columns c = contributing(layer);
            if (c != null && !c.isEmpty())
                return true;
        }
        return false;
    }

    @Override
    public boolean isDeletable() {
        return false;
    }

    @Override
    public void fetchData(TimeAxis selectedAxis) {}

    @Override
    public void remove() {}

    // A lone point has no speed.
    @Override
    public void endMarks() {
        if (!open)
            return;
        if (tracks.getLast().size() < 2)
            tracks.removeLast();
        open = false;
        DrawController.drawRequest();
    }

    public double getPositionAngle() {
        return positionAngle;
    }

    public double getWidth() {
        return width;
    }

    // CME convention: position angle from solar north counterclockwise, full angular width.
    public void setSector(double _positionAngle, double _width) {
        double pa = Math.clamp(_positionAngle, 0, 360), w = Math.clamp(_width, 0, 360);
        if (pa == positionAngle && w == width)
            return;
        positionAngle = pa;
        width = w;
        clearMarks();
        resample();
    }

    // Black outline first, then the color, readable on any background.
    @Override
    public void drawOver(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis) {
        TimeAxis.Mapper xMapper = timeAxis.mapper(graphArea.x, graphArea.width);
        YAxis.Mapper yMapper = getYAxis().mapper(graphArea.y, graphArea.height);
        g.setColor(Color.BLACK);
        for (ArrayList<Mark> marks : tracks)
            drawTrack(g, graphArea, xMapper, yMapper, marks, true);
        g.setColor(MARK_COLOR);
        for (ArrayList<Mark> marks : tracks)
            drawTrack(g, graphArea, xMapper, yMapper, marks, false);
        g.setLineWidth(1);
    }

    // A polyline through the marks in time order, each segment labeled with its speed.
    private static void drawTrack(ChartGraphics g, Rectangle graphArea, TimeAxis.Mapper xMapper, YAxis.Mapper yMapper, ArrayList<Mark> marks, boolean outline) {
        FontMetrics metrics = g.getFontMetrics();
        g.setLineWidth(outline ? 3 : 1);
        int previousX = 0, previousY = 0;
        for (int i = 0; i < marks.size(); i++) {
            int x = xMapper.toPixel(marks.get(i).time), y = yMapper.scaledToPixel(marks.get(i).height);
            g.drawCircle(x, y, MARK_SIZE);
            if (i > 0) {
                g.drawLine(previousX, previousY, x, y);
                String label = Math.round(speed(marks.get(i - 1), marks.get(i))) + " km/s";
                int labelWidth = metrics.stringWidth(label), labelHeight = metrics.getAscent() + metrics.getDescent();
                // Beside the segment middle, clear of the line, on the side that fits, kept inside the plot.
                double midX = (previousX + x) / 2., midY = (previousY + y) / 2.;
                double length = Math.max(1, Math.hypot(x - previousX, y - previousY));
                double nx = (previousY - y) / length, ny = (x - previousX) / length;
                double offset = Math.abs(nx) * labelWidth / 2. + Math.abs(ny) * labelHeight / 2. + MARK_SIZE / 2.;
                int lx = (int) (midX + nx * offset - labelWidth / 2.), top = (int) (midY + ny * offset - labelHeight / 2.);
                if (!graphArea.contains(new Rectangle(lx, top, labelWidth, labelHeight))) {
                    lx = (int) (midX - nx * offset - labelWidth / 2.);
                    top = (int) (midY - ny * offset - labelHeight / 2.);
                }
                if (graphArea.contains(midX, midY)) {
                    lx = Math.clamp(lx, graphArea.x, Math.max(graphArea.x, graphArea.x + graphArea.width - labelWidth));
                    top = Math.clamp(top, graphArea.y, Math.max(graphArea.y, graphArea.y + graphArea.height - labelHeight));
                    if (outline)
                        g.outlinedLabel(label, lx, top + metrics.getAscent());
                    else
                        g.drawString(label, lx, top + metrics.getAscent());
                }
            }
            previousX = x;
            previousY = y;
        }
    }

    // Plane-of-sky speed between two marks in km/s.
    private static double speed(Mark from, Mark to) {
        return (to.height - from.height) * Sun.RadiusMeter / (to.time - from.time);
    }

    // Marks are heights: only the Height slice takes them.
    @Override
    public boolean markPoint(Point p, Rectangle area, TimeAxis.Mapper xMapper, boolean delete) {
        if (mode != Mode.Height)
            return false;
        YAxis.Mapper yMapper = heightAxis.mapper(area.y, area.height);
        boolean taken = false;
        if (delete) {
            int hitTrack = -1, hit = -1;
            long hitDistance = MARK_SIZE * MARK_SIZE + 1;
            for (int t = 0; t < tracks.size(); t++) {
                ArrayList<Mark> marks = tracks.get(t);
                for (int i = 0; i < marks.size(); i++) {
                    long dx = (long) xMapper.toPixel(marks.get(i).time) - p.x, dy = (long) yMapper.scaledToPixel(marks.get(i).height) - p.y;
                    if (dx * dx + dy * dy < hitDistance) {
                        hitTrack = t;
                        hit = i;
                        hitDistance = dx * dx + dy * dy;
                    }
                }
            }
            if (hitTrack >= 0) {
                ArrayList<Mark> marks = tracks.get(hitTrack);
                marks.remove(hit);
                boolean drawing = open && hitTrack == tracks.size() - 1;
                if (marks.size() < (drawing ? 1 : 2)) { // no lone points outside the line being drawn
                    tracks.remove(hitTrack);
                    open &= !drawing;
                }
                taken = true;
            }
        } else if (hasData()) {
            Mark mark = new Mark(xMapper.toValue(p.x), yMapper.pixelToScaled(p.y));
            if (open) {
                ArrayList<Mark> marks = tracks.getLast();
                int at = 0;
                while (at < marks.size() && marks.get(at).time < mark.time)
                    at++;
                if (at == marks.size() || marks.get(at).time != mark.time) // equal times have no speed
                    marks.add(at, mark);
            } else {
                tracks.add(new ArrayList<>(List.of(mark)));
                open = true;
            }
            taken = true;
        }
        if (taken)
            DrawController.drawRequest();
        return taken;
    }

    public void clearMarks() {
        tracks.clear();
        open = false;
        DrawController.drawRequest();
    }

    public void initWedge() {
        wedgeLine.init();
    }

    public void disposeWedge() {
        wedgeLine.dispose();
    }

    // The sampled sector in the plane of sky, over the sampled heights.
    public void renderWedge(MapView mv, Viewport vp) {
        if (!enabled || mode != Mode.Height || !Timelines.isShown() || !mv.isOrthographic())
            return;
        double[] heights = span();
        double r0 = heights == null ? heightAxis.start() : heights[0], r1 = heights == null ? heightAxis.end() : heights[1];
        double center = Math.toRadians(positionAngle), half = Math.toRadians(width) / 2;
        radial(center - half, r0, r1);
        radial(center + half, r0, r1);
        arc(r0, center, half);
        arc(r1, center, half);

        Transform.pushView();
        Transform.rotateViewInverse(mv.viewpoint().toQuat());
        wedgeLine.uploadAndClear(wedgeBuf);
        wedgeLine.renderLine(vp, GLSLLine.LINEWIDTH_BASIC);
        Transform.popView();
    }

    // Position angle from solar north counterclockwise, as sampled.
    private void radial(double theta, double r0, double r1) {
        float x = (float) -Math.sin(theta), y = (float) Math.cos(theta);
        wedgeBuf.startLine((float) r0 * x, (float) r0 * y, 0, 1, WEDGE_COLOR);
        wedgeBuf.putVertex((float) r1 * x, (float) r1 * y, 0, 1, WEDGE_COLOR);
        wedgeBuf.endLine();
    }

    private void arc(double r, double center, double half) {
        int steps = Math.max(1, (int) Math.ceil(Math.toDegrees(2 * half)));
        for (int i = 0; i <= steps; i++) {
            double theta = center - half + 2 * half * i / steps;
            float x = (float) (-r * Math.sin(theta)), y = (float) (r * Math.cos(theta));
            if (i == 0)
                wedgeBuf.startLine(x, y, 0, 1, WEDGE_COLOR);
            else
                wedgeBuf.putVertex(x, y, 0, 1, WEDGE_COLOR);
        }
        wedgeBuf.endLine();
    }

    @Override
    public String getName() {
        return "Image Slice";
    }

    @Override
    public void serialize(JSONObject jo) {
        jo.put("mode", mode.name());
        jo.put("positionAngle", positionAngle);
        jo.put("width", width);
    }

    // The saved slice, on the one row.
    public static ImageSlice restore(JSONObject jo) {
        instance.setMode(jo.optEnum(Mode.class, "mode", instance.mode));
        instance.setSector(jo.optDouble("positionAngle", instance.positionAngle), jo.optDouble("width", instance.width));
        return instance;
    }

}
