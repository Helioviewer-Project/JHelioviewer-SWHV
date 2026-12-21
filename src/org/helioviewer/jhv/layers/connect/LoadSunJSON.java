package org.helioviewer.jhv.layers.connect;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Message;
import org.helioviewer.jhv.io.NetClient;
import org.helioviewer.jhv.thread.Task;

public class LoadSunJSON {

    public interface Receiver {
        void setGeometry(List<SunJSONTypes.GeometryCollection> g);
    }

    public static void submit(@Nullable Receiver receiver, @Nonnull List<URI> uriList) {
        if (receiver == null || uriList.isEmpty())
            return;
        Task.submitBackground("sunjson", new LoadSunJSONURI(uriList), receiver::setGeometry, LoadSunJSON::onFailure);
    }

    public static void submit(@Nullable Receiver receiver, @Nonnull String json) {
        if (receiver == null)
            return;
        Task.submitBackground("sunjson", new LoadSunJSONString(json), receiver::setGeometry, LoadSunJSON::onFailure);
    }

    private record LoadSunJSONURI(List<URI> uriList) implements Callable<List<SunJSONTypes.GeometryCollection>> {
        @Override
        public List<SunJSONTypes.GeometryCollection> call() {
            return uriList.parallelStream().map(uri -> {
                try (NetClient nc = NetClient.of(uri)) {
                    return SunJSON.process(nc.getStream());
                } catch (Exception e) {
                    Log.warn(uri.toString(), e);
                    return null;
                }
            }).filter(Objects::nonNull).toList();
        }
    }

    private record LoadSunJSONString(String json) implements Callable<List<SunJSONTypes.GeometryCollection>> {
        @Override
        public List<SunJSONTypes.GeometryCollection> call() {
            return List.of(SunJSON.process(json));
        }
    }

    private static void onFailure(String ignoredLogContext, Throwable t) {
        Log.errorStack(t);
        Message.err("Error getting the data", t.getMessage());
    }

}
