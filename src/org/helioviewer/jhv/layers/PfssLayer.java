package org.helioviewer.jhv.layers;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.layers.pfss.PfssCache;
import org.helioviewer.jhv.layers.pfss.PfssLine;
import org.helioviewer.jhv.layers.pfss.PfssLoader;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.opengl.DirectBufVertex;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.thread.LatestWorker;
import org.helioviewer.jhv.time.TimeListener;

import org.json.JSONObject;

public class PfssLayer extends AbstractLayer implements TimeListener.Range {

    private static final double LINEWIDTH = 2 * GLSLLine.LINEWIDTH_BASIC;

    // The shared cache outlives individual layers, including across state loads.
    private static final PfssCache cache = new PfssCache(() -> {
        for (Layer layer : Layers.getLayers())
            if (layer instanceof PfssLayer)
                Layers.fireDownloadChanged(layer);
    });
    private final GLSLLine glslLine = new GLSLLine(true);

    private int detail = 0;
    private boolean fixedColor = false;
    private double radius = PfssLine.MAX_RADIUS;

    public PfssLayer(JSONObject jo) {
        if (jo != null) {
            detail = Math.clamp(jo.optInt("detail", detail), 0, PfssLine.MAX_DETAIL);
            fixedColor = jo.optBoolean("fixedColor", fixedColor);
            radius = Math.clamp(jo.optDouble("radius", radius), PfssLine.MIN_RADIUS, PfssLine.MAX_RADIUS);
        }
    }

    @Override
    public void serialize(JSONObject jo) {
        jo.put("detail", detail);
        jo.put("fixedColor", fixedColor);
        jo.put("radius", radius);
    }

    private record Parameters(PfssLoader.Data data, int detail, boolean fixedColor, double radius, boolean whiteBackground) {
    }

    private record Line(Parameters parameters, DirectBufVertex vertices) {
    }

    private final LatestWorker<Line> lineWorker = new LatestWorker<>("PFSS-Line");
    private Parameters submittedParameters;
    private Parameters uploadedParameters;
    private Line readyLine;

    @Override
    public void render(MapView mv, Viewport vp) {
        if (!enabled)
            return;

        PfssLoader.Data data;
        if ((data = cache.getNearestData(mv.viewpoint().time.milli)) == null)
            return;

        Parameters parameters = new Parameters(data, detail, fixedColor, radius, Display.whiteBackground);
        uploadReadyLine(parameters);

        if (!parameters.equals(uploadedParameters) && !parameters.equals(submittedParameters))
            submitLine(parameters);

        if (uploadedParameters != null)
            glslLine.renderLine(vp, LINEWIDTH);
    }

    private void submitLine(Parameters parameters) {
        submittedParameters = parameters;
        lineWorker.submit(() -> new Line(parameters, new DirectBufVertex(PfssLine.build(parameters.data, parameters.detail, parameters.fixedColor,
                parameters.radius, parameters.whiteBackground))), new LatestWorker.Callback<>() {
            @Override
            public void onSuccess(Line line, boolean fresh) {
                if (!fresh)
                    return;
                submittedParameters = null;
                readyLine = line;
                DisplayController.display();
            }

            @Override
            public void onFailure(@Nonnull Throwable t, boolean fresh) {
                if (fresh)
                    submittedParameters = null;
                LatestWorker.Callback.super.onFailure(t, fresh);
            }
        });
    }

    private void uploadReadyLine(Parameters parameters) {
        if (readyLine == null)
            return;

        if (readyLine.parameters.equals(parameters)) {
            glslLine.upload(readyLine.vertices);
            uploadedParameters = readyLine.parameters;
            Layers.fireTimeUpdated(this);
        }
        readyLine = null;
    }

    @Override
    public Section section() {
        return Section.Models;
    }

    @Override
    public String getName() {
        return "PFSS";
    }

    @Nullable
    @Override
    public String getTimeString() {
        return uploadedParameters == null ? null : uploadedParameters.data.dateObs().toString();
    }

    @Override
    public void setEnabled(boolean _enabled) {
        super.setEnabled(_enabled);

        if (enabled) {
            Player.addTimeRangeListener(this);
        } else {
            Player.removeTimeRangeListener(this);
            clearLineWorker();
        }
    }

    @Override
    public void timeRangeChanged(long start, long end) {
        cache.submitList(start, end);
    }

    @Override
    public void detach() {
        super.detach();
        lineWorker.dispose();
    }

    @Override
    public void init() {
        glslLine.init();
    }

    @Override
    public void dispose() {
        clearLineWorker();
        glslLine.dispose();
    }

    private void clearLineWorker() {
        lineWorker.invalidate();
        submittedParameters = null;
        readyLine = null;
        uploadedParameters = null;
    }

    @Override
    public boolean isDownloading() {
        return cache.isDownloading();
    }

    public int getDetail() {
        return detail;
    }

    public void setDetail(int _detail) {
        detail = _detail;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public boolean getFixedColor() {
        return fixedColor;
    }

    public void setFixedColor(boolean _fixedColor) {
        fixedColor = _fixedColor;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public double getRadius() {
        return radius;
    }

    public void setRadius(double _radius) {
        radius = _radius;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }
}
