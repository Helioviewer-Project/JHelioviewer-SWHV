package org.helioviewer.jhv.app.state;

import java.net.URI;
import java.util.List;
import java.util.concurrent.Callable;

import javax.annotation.Nonnull;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.io.APIRequest;
import org.helioviewer.jhv.io.JSONUtils;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.band.BandImporter;

import org.json.JSONArray;
import org.json.JSONObject;

class LoadRequest {

    static void submit(@Nonnull URI uri) {
        Task.submitBackground(uri.toString(), new LoadRequestURI(uri), Task::doNothing, "Error getting the data");
    }

    static void submit(@Nonnull String json) {
        Task.submitBackground("request", new LoadRequestString(json), Task::doNothing, "Error getting the data");
    }

    static void submitCDF(@Nonnull List<URI> uriList) {
        for (URI uri : uriList) {
            Task.submitBackground(uri.toString(), () -> {
                BandImporter.loadCdf(uri);
                return null;
            }, Task::doNothing, Log::warn);
        }
    }

    private record LoadRequestURI(URI uri) implements Callable<Void> {
        @Override
        public Void call() throws Exception {
            if (uri.toString().toLowerCase().endsWith(".cdf")) {
                BandImporter.loadCdf(uri);
            } else
                parseRequest(JSONUtils.get(uri));
            return null;
        }
    }

    private record LoadRequestString(String json) implements Callable<Void> {
        @Override
        public Void call() throws Exception {
            parseRequest(new JSONObject(json));
            return null;
        }
    }

    private static void parseRequest(JSONObject jo) throws Exception {
        JSONArray ji = jo.optJSONArray("org.helioviewer.jhv.request.image");
        if (ji != null) {
            int len = ji.length();
            for (int i = 0; i < len; i++) {
                APIRequest req = APIRequest.fromRequestJson(ji.getJSONObject(i));
                UiThread.postAndWait(() -> ImageLayer.create().load(req));
            }
        }

        JSONArray jt = jo.optJSONArray("org.helioviewer.jhv.request.timeline");
        if (jt != null) {
            int len = jt.length();
            for (int i = 0; i < len; i++) {
                BandImporter.loadBand(jt.getJSONObject(i));
            }
        }
    }

}
