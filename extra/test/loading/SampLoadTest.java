package org.helioviewer.jhv.io.samp;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.TimelineLayers;

import org.astrogrid.samp.Client;
import org.astrogrid.samp.Message;
import org.astrogrid.samp.Metadata;
import org.astrogrid.samp.Response;
import org.astrogrid.samp.client.AbstractMessageHandler;
import org.astrogrid.samp.client.DefaultClientProfile;
import org.astrogrid.samp.client.HubConnection;
import org.astrogrid.samp.client.HubConnector;
import org.astrogrid.samp.hub.BasicHubService;
import org.astrogrid.samp.hub.Hub;
import org.astrogrid.samp.hub.HubProfile;
import org.astrogrid.samp.hub.KeyGenerator;
import org.astrogrid.samp.xmlrpc.StandardHubProfile;

// Files sent by other programs through a SAMP hub that belongs to this test. Arguments: a CDF and a FITS file.
public final class SampLoadTest {

    private static final LinkedBlockingQueue<Message> completions = new LinkedBlockingQueue<>();

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        String cdf = Path.of(args[0]).toUri().toString();
        String fits = Path.of(args[1]).toUri().toString();

        // The hub is found through a file in the home of this test, so that programs of the user do not see it.
        Hub hub = Hub.runHub(new BasicHubService(KeyGenerator.createRandom()), new HubProfile[]{new StandardHubProfile()});
        try {
            SampClient.init();
            HubConnector other = client("Other program"), soar = client("SolarOrbiterARchive");
            String jhv = await("JHelioviewer on the hub", () -> {
                for (Object entry : other.getClientMap().entrySet()) {
                    Map.Entry<?, ?> client = (Map.Entry<?, ?>) entry;
                    if (client.getValue() instanceof Client c && c.getMetadata() != null &&
                            "JHelioviewer".equals(c.getMetadata().getName()) && c.getSubscriptions() != null)
                        return c.getId();
                }
                return null;
            });

            send(other, jhv, new Message("jhv.load.cdf").addParam("url", List.of(cdf)));
            await("bands of a CDF list", () -> bands() == 4 ? true : null);
            UiThread.postAndWait(() -> List.copyOf(TimelineLayers.get()).forEach(TimelineLayers::remove));
            send(other, jhv, new Message("table.load.cdf").addParam("url", Path.of(args[0]).toAbsolutePath().toString()));
            await("bands of a CDF path", () -> bands() == 4 ? true : null);
            System.out.println("PASS: CDF by address list and by path");

            // Tables are taken from the archives that send images as tables, and from no others.
            send(other, jhv, new Message("table.load.fits").addParam("url", fits));
            check(images() == 0, "A FITS table of an unknown program was loaded");
            send(soar, jhv, new Message("table.load.fits").addParam("url", fits));
            check(images() == 1, "The FITS table of SOAR was not loaded");
            send(other, jhv, new Message("image.load.fits").addParam("url", fits));
            check(images() == 2, "The FITS image was not loaded");
            send(other, jhv, new Message("image.load.fits"));
            check(images() == 2, "A message without an address loaded something");
            System.out.println("PASS: FITS images, and FITS tables of known senders");

            // A script may leave the hub right after it has sent its command.
            for (int i = 0; i < 10; i++) {
                HubConnection script = DefaultClientProfile.getProfile().register();
                script.notify(jhv, new Message("image.load.fits").addParam("url", fits));
                script.unregister();
            }
            await("images of programs that have left", () -> images() == 12 ? true : null);
            System.out.println("PASS: commands of programs that have left the hub");

            send(other, jhv, new Message("jhv.load.state").addParam("requestId", "first"));
            checkCompletion("first", "failure", "Missing jhv.load.state url or value.");
            send(other, jhv, new Message("jhv.load.state").addParam("requestId", "second").addParam("url", "not a uri"));
            checkCompletion("second", "failure", null);
            send(other, jhv, new Message("jhv.load.state").addParam("requestId", "third").addParam("value", "{\"org.helioviewer.jhv.state\":{}}"));
            checkCompletion("third", "success", null);
            System.out.println("PASS: state loads report their result to the sender");
        } finally {
            hub.shutdown();
        }
        System.exit(0); // the connections and the event queue
    }

    private static HubConnector client(String name) throws Exception {
        HubConnector client = new HubConnector(DefaultClientProfile.getProfile());
        Metadata metadata = new Metadata();
        metadata.setName(name);
        client.declareMetadata(metadata);
        client.addMessageHandler(new AbstractMessageHandler("jhv.load.state.completed") {
            @Override
            public Map<?, ?> processCall(HubConnection connection, String sender, Message message) {
                completions.add(message);
                return null;
            }
        });
        client.declareSubscriptions(client.computeSubscriptions());
        client.setActive(true);
        check(client.isConnected(), name + " did not connect");
        return client;
    }

    // Returns once JHelioviewer has handled the message and queued its load.
    private static void send(HubConnector client, String jhv, Message message) throws Exception {
        Response response = client.callAndWait(jhv, message, 20);
        check(response.isOK(), message.getMType() + ": " + response);
    }

    private static void checkCompletion(String request, String status, String text) throws Exception {
        Message message = completions.poll(20, TimeUnit.SECONDS);
        check(message != null, "No completion of " + request);
        check(request.equals(message.getParam("requestId")) && "jhv.load.state".equals(message.getParam("mtype")) && status.equals(message.getParam("status")) &&
                (text == null || text.equals(message.getParam("message"))), "Completion of " + request + ": " + message);
    }

    private static int bands() throws Exception {
        return UiThread.postAndWait(() -> TimelineLayers.get().size());
    }

    // The handler queues the load, which queues the new layer.
    private static int images() throws Exception {
        UiThread.postAndWait(() -> {});
        return UiThread.postAndWait(() -> Layers.getImageLayers().size());
    }

    private static <T> T await(String what, Callable<T> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        for (T value; System.nanoTime() < end; Thread.sleep(10)) {
            if ((value = condition.call()) != null)
                return value;
        }
        throw new AssertionError("No " + what);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
