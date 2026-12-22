package org.helioviewer.jhv.app.state;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Completion;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.io.SoarClient;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.ModelLayer;
import org.helioviewer.jhv.layers.connect.LoadSunJSON;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.band.BandImporter;

import org.json.JSONObject;

// All data load entry points.
public final class Load {

    public static CompletableFuture<Boolean> image(@Nonnull URI uri) {
        return image(List.of(uri));
    }

    public static CompletableFuture<Boolean> image(@Nonnull List<URI> uris) {
        return image(uris, null);
    }

    // A new layer over the files, directories expanded by its loader. Completes once the load has finished,
    // with whether the layer is still registered; a load that found nothing removes it.
    public static CompletableFuture<Boolean> image(@Nonnull List<URI> uris, @Nullable JSONObject imageParams) {
        if (uris.isEmpty())
            return CompletableFuture.completedFuture(false);
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        UiThread.post(() -> { // layers belong to the UI thread; callers come from any thread
            ImageLayer layer = ImageLayer.create();
            layer.applyImageParams(imageParams);
            layer.load(uris);
            layer.whenLoadFinished().thenAccept(future::complete);
        });
        return future;
    }

    public static void state(@Nonnull URI uri) {
        LoadState.submit(Completion.NONE, uri);
    }

    public static void state(Completion completion, @Nonnull URI uri) {
        LoadState.submit(completion, uri);
    }

    public static void state(Completion completion, @Nonnull String json) {
        LoadState.submit(completion, json);
    }

    public static void request(@Nonnull URI uri) {
        LoadRequest.submit(uri);
    }

    public static void request(@Nonnull String json) {
        LoadRequest.submit(json);
    }

    public static void cdf(@Nonnull URI uri) {
        LoadRequest.submitCDF(List.of(uri));
    }

    public static void cdf(@Nonnull List<URI> uris) {
        LoadRequest.submitCDF(uris);
    }

    public static void sunJSON(@Nonnull URI uri) {
        LoadSunJSON.submit(Layers.getConnectionLayer(), List.of(uri));
    }

    public static void sunJSON(@Nonnull List<URI> uris) {
        LoadSunJSON.submit(Layers.getConnectionLayer(), uris);
    }

    public static void sunJSON(@Nonnull String json) {
        LoadSunJSON.submit(Layers.getConnectionLayer(), json);
    }

    public static void hapi(@Nonnull List<URI> uris) {
        uris.forEach(BandImporter::loadHapi);
    }

    public static void soar(@Nonnull List<SoarClient.DataItem> items) {
        List<URI> imageUris = new ArrayList<>(items.size());
        List<URI> cdfUris = new ArrayList<>(items.size());
        for (SoarClient.DataItem item : items) {
            try {
                URI uri = SoarClient.itemUri(item);
                switch (item.format()) {
                    case FITS, JP2 -> imageUris.add(uri);
                    case CDF -> cdfUris.add(uri);
                }
            } catch (Exception e) {
                Log.warn(e);
            }
        }
        cdf(cdfUris);
        image(imageUris);
    }

    public static void votable(@Nonnull URI uri) {
        SoarClient.submitTable(uri, Load::soar);
    }

    public static void model(@Nonnull URI uri) {
        model(uri, true);
    }

    static void model(@Nonnull URI uri, boolean enabled) {
        Task.submitBackground(uri.toString(), () -> new ModelLayer(uri), layer -> {
            Layers.add(layer);
            layer.setEnabled(enabled);
        }, "Error loading model");
    }

    private Load() {}
}
