package org.helioviewer.jhv.io.samp;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.logging.Level;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.AppInfo;
import org.helioviewer.jhv.app.Completion;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.io.APIRequest;
import org.helioviewer.jhv.layers.ImageData;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.math.Region;
import org.helioviewer.jhv.metadata.FitsMetaData;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.thread.AppThread;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.wcs.ImageBounds;

import org.astrogrid.samp.Message;
import org.astrogrid.samp.Metadata;
import org.astrogrid.samp.SampUtils;
import org.astrogrid.samp.client.ClientProfile;
import org.astrogrid.samp.client.DefaultClientProfile;
import org.astrogrid.samp.client.HubConnection;
import org.astrogrid.samp.client.HubConnector;
import org.astrogrid.samp.client.SampException;
import org.astrogrid.samp.httpd.HttpServer;
import org.astrogrid.samp.hub.BasicHubService;
import org.astrogrid.samp.hub.Hub;
import org.astrogrid.samp.hub.HubProfile;
import org.astrogrid.samp.hub.KeyGenerator;
import org.astrogrid.samp.web.AuthResourceBundle;
import org.astrogrid.samp.web.CredentialPresenter;
import org.astrogrid.samp.web.ListMessageRestriction;
import org.astrogrid.samp.web.WebCredentialPresenter;
import org.astrogrid.samp.web.WebHubProfile;
import org.astrogrid.samp.xmlrpc.StandardHubProfile;

public final class SampClient extends HubConnector {

    static {
        Log.setLoggerLevel("org.astrogrid.samp", Level.WARNING); // shut-up SAMP info logs
    }

    private static final Executor executor = AppThread.createIdleExecutor("SAMP", 1);
    private static final SampClient instance = new SampClient(DefaultClientProfile.getProfile());

    public static void init() {
        executor.execute(() -> {
            if (Boolean.parseBoolean(Settings.getProperty("startup.sampHub"))) {
                try {
                    if (Hub.getRunningHubs().length == 0) {
                        Hub.runHub(new BasicHubService(KeyGenerator.createRandom()), hubProfiles());
                    }
                } catch (Exception e) {
                    Log.warn(e);
                }
            }
            instance.setAutoconnect(10);
        });
    }

    private static HubProfile[] hubProfiles() throws IOException, SampException {
        return new HubProfile[]{
                new StandardHubProfile(),
                new WebHubProfile(new WebHubProfile.ServerFactory(),
                        SampClient::authorizeWeb,
                        ListMessageRestriction.DEFAULT, WebHubProfile.createKeyGenerator(), true)
        };
    }

    private static void authorizeWeb(HttpServer.Request request, Map<?, ?> securityMap) throws SampException {
        AuthResourceBundle.Content content = AuthResourceBundle.getAuthContent();
        CredentialPresenter.Presentation presentation = WebCredentialPresenter.INSTANCE.createPresentation(request, securityMap, content);
        StringBuilder text = new StringBuilder();
        text.append(content.appIntroductionLines()).append('\n');
        for (Object item : presentation.getAuthEntries().entrySet()) {
            Map.Entry<?, ?> entry = (Map.Entry<?, ?>) item;
            Object val = entry.getValue();
            String display;
            if (val == null) {
                display = content.undeclaredWord();
            } else {
                display = val.toString().replaceAll("[\\p{Cc}\\p{Cf}]+", " ");
                if (display.length() > 256)
                    display = display.substring(0, 256) + '…';
            }
            text.append('\n').append(entry.getKey()).append(": ").append(display);
        }
        for (Object line : presentation.getAuthLines())
            text.append('\n').append(line);
        text.append("\n\n").append(content.privilegeWarningLines())
                .append('\n').append(content.adviceLines())
                .append("\n\n").append(content.questionLine());
        if (!org.helioviewer.jhv.app.Message.confirm(content.windowTitle(), text.toString(), content.yesWord(), content.noWord()))
            throw new SampException("User denied authorization");
    }

    private SampClient(ClientProfile _profile) {
        super(_profile);

        Map<String, String> meta = new HashMap<>();
        meta.put("samp.name", "JHelioviewer");
        meta.put("samp.description.text", AppInfo.userAgent);
        meta.put("samp.icon.url", "https://swhv.oma.be/user_manual/hvImage_160x160.png");
        meta.put("samp.documentation.url", AppInfo.documentationURL);
        meta.put("author.mail", AppInfo.emailAddress);
        meta.put("author.name", "ESA JHelioviewer Team");
        declareMetadata(Metadata.asMetadata(meta));

        LoadHandlers.register(this);
        PlaybackHandlers.register(this);
        RecordHandlers.register(this);
        ViewHandlers.register(this);
        CameraHandlers.register(this);

        declareSubscriptions(computeSubscriptions());
    }

    // The autoconnect timer and the SAMP executor both connect on demand; register only once.
    @Override
    public synchronized HubConnection getConnection() throws SampException {
        return super.getConnection();
    }

    static Completion completion(String senderId, Message msg, String mtype, String completionMType) {
        String requestId = SampHandlers.optionalString(msg, "requestId");
        return (success, message, output) -> executor.execute(() ->
                notifyCompletion(senderId, requestId, mtype, completionMType, success, message, output));
    }

    private static void notifyCompletion(String clientId, @Nullable String requestId, String mtype, String completionMType,
                                         boolean success, String message, @Nullable String output) {
        Message msg = new Message(completionMType);
        if (clientId != null)
            msg.addParam("clientId", clientId);
        if (requestId != null)
            msg.addParam("requestId", requestId);
        if (mtype != null)
            msg.addParam("mtype", mtype);
        msg.addParam("status", success ? "success" : "failure");
        msg.addParam("message", message);
        if (output != null)
            msg.addParam("output", output);
        try {
            HubConnection c = instance.getConnection();
            if (c != null && clientId != null)
                c.notify(clientId, msg);
        } catch (Exception e) {
            Log.warn(e);
        }
    }

    // The active layer's request and region and every enabled layer's metadata.
    private static Message vsoLoadMessage() {
        Message msg = new Message("jhv.vso.load");
        ImageLayer activeLayer = Layers.getActiveImageLayer();
        APIRequest req = activeLayer.getAPIRequest();
        ImageData id = activeLayer.getImageData();
        if (req == null || id == null)
            return msg;

        msg.addParam("timestamp", Player.getTime().toString());
        msg.addParam("start", TimeUtils.format(Player.getStartTime()));
        msg.addParam("end", TimeUtils.format(Player.getEndTime()));
        msg.addParam("cadence", SampUtils.encodeLong(req.cadence() * 1000L));
        msg.addParam("cutout.set", SampUtils.encodeBoolean(true));

        Region region = Region.scale(ImageBounds.hpc(id.image().geometry().original, id.metaData().getViewpoint().distance), 3600);
        msg.addParam("cutout.x0", SampUtils.encodeFloat(region.llx + region.width / 2.));
        msg.addParam("cutout.y0", SampUtils.encodeFloat(region.lly + region.height / 2.));
        msg.addParam("cutout.w", SampUtils.encodeFloat(region.width));
        msg.addParam("cutout.h", SampUtils.encodeFloat(region.height));

        ArrayList<HashMap<String, String>> layersData = new ArrayList<>();
        for (ImageLayer layer : Layers.getImageLayers()) {
            if (!layer.isEnabled() || (id = layer.getImageData()) == null)
                continue;

            if (id.metaData() instanceof FitsMetaData fm) {
                HashMap<String, String> layerMsg = new HashMap<>();
                layerMsg.put("observatory", fm.getObservatory());
                layerMsg.put("instrument", fm.getInstrument());
                layerMsg.put("detector", fm.getDetector());
                layerMsg.put("measurement", fm.getMeasurement());
                layerMsg.put("timestamp", fm.getViewpoint().time.toString());
                layersData.add(layerMsg);
            }
        }
        msg.addParam("layers", layersData);
        return msg;
    }

    public static void notifyRequestData() {
        Message msg = vsoLoadMessage();
        executor.execute(() -> {
            try {
                HubConnection c = instance.getConnection();
                if (c != null)
                    c.notifyAll(msg);
                else
                    Log.warn("No SAMP hub available");
            } catch (Exception e) {
                Log.warn(e);
            }
        });
    }

}
