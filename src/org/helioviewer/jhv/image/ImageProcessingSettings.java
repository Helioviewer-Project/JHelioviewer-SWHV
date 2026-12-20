package org.helioviewer.jhv.image;

import java.util.ArrayList;

import javax.annotation.Nullable;

import org.json.JSONObject;

public final class ImageProcessingSettings {

    public interface FITSListener {
        void fitsParametersChanged();
    }

    // HDU and plane indices are zero-based, including the primary HDU.
    public record FITSSelection(int hdu, int plane) {}

    public enum ClippingMode {
        Percentile001(0.00001),
        Percentile05(0.005),
        Range(0);

        private final double percentile;

        ClippingMode(double _percentile) {
            percentile = _percentile;
        }

        public double percentile() {
            return percentile;
        }
    }

    public enum ScalingMode {
        Gamma(10, 40), Beta(1, 12), Alpha(1, 5);

        private final int minStep;
        private final int maxStep;

        ScalingMode(int _minStep, int _maxStep) {
            minStep = _minStep;
            maxStep = _maxStep;
        }

        public int minStep() {
            return minStep;
        }

        public int maxStep() {
            return maxStep;
        }

        public int clampStep(int step) {
            return Math.clamp(step, minStep, maxStep);
        }

        public int stepOf(double value) {
            int raw = switch (this) {
                case Gamma -> (int) Math.round(10. / value);
                case Beta -> (int) Math.round(Math.log(1 / value) / Math.log(2));
                case Alpha -> (int) Math.round(Math.log10(value));
            };
            return clampStep(raw);
        }

        public int stepOf(FITSParameters parameters) {
            return switch (this) {
                case Gamma -> stepOf(parameters.gamma());
                case Beta -> stepOf(parameters.beta());
                case Alpha -> stepOf(parameters.alpha());
            };
        }

        public double valueOf(int step) {
            int clamped = clampStep(step);
            return switch (this) {
                case Gamma -> 10. / clamped;
                case Beta -> 1. / (1 << clamped);
                case Alpha -> Math.pow(10, clamped);
            };
        }

        public String formatStep(int step) {
            return this == Gamma ? String.valueOf(step / 10.) : String.valueOf(step);
        }
    }

    public static final double CLIP_LIMIT = 1e20;
    private static final double GAMMA_MIN = 0.25;
    private static final double GAMMA_MAX = 1;
    private static final double BETA_MIN = 1. / 4096;
    private static final double BETA_MAX = 0.5;
    private static final double ALPHA_MIN = 10;
    private static final double ALPHA_MAX = 100000;

    public record FITSParameters(
            ClippingMode clippingMode,
            double clippingMin,
            double clippingMax,
            ScalingMode scalingMode,
            double gamma,
            double beta,
            double alpha) {

        @Nullable
        public ClipSet.Range clipRange(@Nullable ClipSet clipSet) {
            return switch (clippingMode) {
                case Percentile001 -> clipSet == null ? null : clipSet.percentile001();
                case Percentile05 -> clipSet == null ? null : clipSet.percentile05();
                case Range -> new ClipSet.Range((float) clippingMin, (float) clippingMax);
            };
        }

    }

    private ImageFilter.Type filter = ImageFilter.Type.None;

    private double clippingMin = -500;
    private double clippingMax = 500;
    private ClippingMode clippingMode = ClippingMode.Percentile001;

    private ScalingMode scalingMode = ScalingMode.Gamma;
    private double gamma = 1. / 2.2;
    private double beta = 1. / (1 << 6);
    private double alpha = Math.pow(10, 3);
    private final ArrayList<FITSListener> listeners = new ArrayList<>();
    private volatile FITSParameters fitsParameters = createFITSParameters();
    private final Runnable onChange;

    public ImageFilter.Type getFilter() {
        return filter;
    }

    public void setFilter(ImageFilter.Type type) {
        if (filter == type)
            return;
        filter = type;
        onChange.run();
    }

    public FITSParameters fitsParameters() {
        return fitsParameters;
    }

    private FITSParameters createFITSParameters() {
        return new FITSParameters(clippingMode, clippingMin, clippingMax, scalingMode, gamma, beta, alpha);
    }

    public void serialize(JSONObject jo) {
        FITSParameters current = fitsParameters();
        jo.put("clippingMode", current.clippingMode().name());
        jo.put("clippingMin", current.clippingMin());
        jo.put("clippingMax", current.clippingMax());
        jo.put("scalingMode", current.scalingMode().name());
        jo.put("gamma", current.gamma());
        jo.put("beta", current.beta());
        jo.put("alpha", current.alpha());
    }

    public void fromJson(JSONObject jo) {
        FITSParameters old = fitsParameters();
        clippingMin = Math.clamp(jo.optDouble("clippingMin", clippingMin), -CLIP_LIMIT, CLIP_LIMIT);
        clippingMax = Math.clamp(jo.optDouble("clippingMax", clippingMax), -CLIP_LIMIT, CLIP_LIMIT);
        clippingMode = readEnum(ClippingMode.class, jo.optString("clippingMode", clippingMode.name()), clippingMode);
        scalingMode = readEnum(ScalingMode.class, jo.optString("scalingMode", scalingMode.name()), scalingMode);
        gamma = Math.clamp(jo.optDouble("gamma", gamma), GAMMA_MIN, GAMMA_MAX);
        beta = Math.clamp(jo.optDouble("beta", beta), BETA_MIN, BETA_MAX);
        alpha = Math.clamp(jo.optDouble("alpha", alpha), ALPHA_MIN, ALPHA_MAX);

        if (!old.equals(createFITSParameters())) {
            notifyFITSListeners();
            onChange.run();
        }
    }

    public void setClippingMin(double value) {
        double newClippingMin = Math.clamp(value, -CLIP_LIMIT, CLIP_LIMIT);
        if (clippingMin == newClippingMin)
            return;
        clippingMin = newClippingMin;
        notifyFITSListeners();
        if (clippingMode == ClippingMode.Range)
            onChange.run();
    }

    public void setClippingMax(double value) {
        double newClippingMax = Math.clamp(value, -CLIP_LIMIT, CLIP_LIMIT);
        if (clippingMax == newClippingMax)
            return;
        clippingMax = newClippingMax;
        notifyFITSListeners();
        if (clippingMode == ClippingMode.Range)
            onChange.run();
    }

    public void setClippingMode(ClippingMode newClippingMode) {
        if (clippingMode == newClippingMode)
            return;
        clippingMode = newClippingMode;
        notifyFITSListeners();
        onChange.run();
    }

    public void setScalingMode(ScalingMode newScalingMode) {
        if (scalingMode == newScalingMode)
            return;
        scalingMode = newScalingMode;
        notifyFITSListeners();
        onChange.run();
    }

    public void setGamma(double value) {
        double newGamma = Math.clamp(value, GAMMA_MIN, GAMMA_MAX);
        if (gamma == newGamma)
            return;
        gamma = newGamma;
        scalingMode = ScalingMode.Gamma;
        notifyFITSListeners();
        onChange.run();
    }

    public void setBeta(double value) {
        double newBeta = Math.clamp(value, BETA_MIN, BETA_MAX);
        if (beta == newBeta)
            return;
        beta = newBeta;
        scalingMode = ScalingMode.Beta;
        notifyFITSListeners();
        onChange.run();
    }

    public void setAlpha(double value) {
        double newAlpha = Math.clamp(value, ALPHA_MIN, ALPHA_MAX);
        if (alpha == newAlpha)
            return;
        alpha = newAlpha;
        scalingMode = ScalingMode.Alpha;
        notifyFITSListeners();
        onChange.run();
    }

    public void addFITSListener(FITSListener listener) {
        listeners.add(listener);
    }

    public void removeFITSListener(FITSListener listener) {
        listeners.remove(listener);
    }

    private void notifyFITSListeners() {
        fitsParameters = createFITSParameters();
        listeners.forEach(FITSListener::fitsParametersChanged);
    }

    private static <E extends Enum<E>> E readEnum(Class<E> type, String name, E fallback) {
        try {
            return Enum.valueOf(type, name);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    public ImageProcessingSettings(Runnable _onChange) {
        onChange = _onChange;
    }
}
