package org.helioviewer.jhv.app;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;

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
import org.json.JSONArray;
import org.json.JSONObject;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

// The program itself, in a process of its own: it starts with a saved state, requests the images of that state
// from an image server, and records a movie for another program. A second start also loads a file. Server and SAMP hub belong to this test.
public final class ApplicationTest {

    private static final int PIXELS = 128, SIZE = 1024; // of the images, and of the headless canvas
    private static final int BRIGHT = 220, DARK = 20;
    private static final List<String> LIVE_SERVERS = List.of("ROB", "IAS", "GSFC");

    private static final LinkedBlockingQueue<Message> completions = new LinkedBlockingQueue<>();
    private static final LinkedBlockingQueue<String> imageRequests = new LinkedBlockingQueue<>();
    private static final CountDownLatch stateRestored = new CountDownLatch(1); // its images were requested
    private static final Set<String> programs = new HashSet<>(); // on the hub

    private interface Check {
        void run(String jhv) throws Exception;
    }

    public static void main(String[] args) throws Exception {
        Path home = Path.of(System.getProperty("user.home"));
        byte[] archive = archive();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        String address = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        server.createContext("/getDataSources/", exchange -> answer(exchange, catalog().toString().getBytes(StandardCharsets.UTF_8)));
        // The state does not wait for a server that is slow to answer.
        server.createContext("/slow/", exchange -> {
            try {
                stateRestored.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            answer(exchange, catalog().toString().getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/getJPX/", exchange -> {
            imageRequests.add(exchange.getRequestURI().getQuery());
            stateRestored.countDown();
            answer(exchange, new JSONObject().put("uri", address + "images.zip").toString().getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/images.zip", exchange -> answer(exchange, archive));
        server.start();

        // The program finds the hub through a file in the home it shares with this test.
        Hub hub = Hub.runHub(new BasicHubService(KeyGenerator.createRandom()), new HubProfile[]{new StandardHubProfile()});
        try {
            configure(home, address);
            HubConnector client = client();
            Path state = Files.writeString(home.resolve("state.jhv"), state().toString());
            run(home, client, jhv -> {
                checkState(client, jhv);
                checkMovie(record(client, jhv, "LOOP"));
            }, "-state", state.toString());
            System.out.println("PASS: start with a saved state, image request, seek, screenshots, movie and exit");

            // The state has no images, and must leave those of the file.
            Path file = Files.write(home.resolve("images.zip"), archive);
            Path empty = Files.writeString(home.resolve("empty.jhv"), state(new JSONArray()).toString());
            run(home, client, jhv -> awaitImage(client, jhv, true), "-load", file.toString(), "-state", empty.toString());
            System.out.println("PASS: start with a file and a saved state");
        } finally {
            hub.shutdown();
            server.stop(0);
        }
        System.exit(0); // the connection
    }

    private static void run(Path home, HubConnector client, Check check, String... options) throws Exception {
        Path log = home.resolve("program.log");
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=true", "-Duser.home=" + home, "-Djava.io.tmpdir=" + home,
                "-Djdk.net.hosts.file=" + home.resolve("hosts"), "-cp", System.getProperty("java.class.path"), "org.helioviewer.jhv.JHelioviewer"));
        command.addAll(List.of(options));
        Process program = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        Runtime.getRuntime().addShutdownHook(new Thread(program::destroyForcibly)); // also when the runner stops this test
        try {
            check.run(programId(client, program));
            checkExit(program, log);
        } catch (Throwable t) {
            System.out.println(Files.readString(log));
            throw t;
        } finally {
            program.destroyForcibly().waitFor();
        }
    }

    private static void configure(Path home, String address) throws Exception {
        Path settings = Files.createDirectories(home.resolve("JHelioviewer-SWHV/Settings"));
        Files.writeString(settings.resolve("sources.json"), new JSONObject().put("org.helioviewer.jhv.source.image", new JSONArray()
                .put(new JSONObject().put("name", "TEST").put("label", "Test").put("api", address))
                .put(new JSONObject().put("name", "SLOW").put("label", "Slow").put("api", address + "slow/"))).toString());
        // Its own hub would use the fixed port of web clients, which a program of the user may have.
        Files.writeString(settings.resolve("user.properties"), "startup.sampHub=false\n");
        // Names missing from this file are unknown to the program, so it cannot reach the live servers.
        Files.writeString(home.resolve("hosts"), "127.0.0.1 localhost\n");
    }

    private static JSONObject catalog() {
        JSONObject dataset = new JSONObject().put("name", "Halves").put("description", "").put("sourceId", 7)
                .put("start", "2026-01-15 12:00:00").put("end", "2026-01-15 13:00:00");
        return new JSONObject().put("Test", new JSONObject().put("name", "Test").put("description", "")
                .put("children", new JSONObject().put("Halves", dataset)));
    }

    private static JSONObject state() {
        JSONObject request = new JSONObject().put("server", "TEST").put("sourceId", 7)
                .put("startTime", "2026-01-15T12:00:00").put("endTime", "2026-01-15T13:00:00").put("cadence", 1800);
        return state(new JSONArray().put(new JSONObject().put("type", "image").put("enabled", true).put("master", true)
                .put("data", new JSONObject().put("APIRequest", request))));
    }

    // The grid would be drawn over the pixels checked.
    private static JSONObject state(JSONArray images) {
        return new JSONObject().put("org.helioviewer.jhv.state", new JSONObject()
                .put("time", "2026-01-15T12:00:00").put("projection", "Orthographic")
                .put("layers", new JSONArray().put(new JSONObject().put("type", "grid").put("enabled", false).put("data", new JSONObject())))
                .put("imageLayers", images));
    }

    // Two images of the Sun from Earth: the first bright in the east, the second in the north.
    private static byte[] archive() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("east.fits"));
            zip.write(fits("2026-01-15T12:00:00", true));
            zip.putNextEntry(new ZipEntry("north.fits"));
            zip.write(fits("2026-01-15T13:00:00", false));
        }
        return bytes.toByteArray();
    }

    private static byte[] fits(String date, boolean east) {
        int block = 2880;
        String[] cards = {"SIMPLE  = T", "BITPIX  = 8", "NAXIS   = 2", "NAXIS1  = " + PIXELS, "NAXIS2  = " + PIXELS,
                "DATE-OBS= '" + date + "'", "CTYPE1  = 'HPLN-TAN'", "CTYPE2  = 'HPLT-TAN'", "CUNIT1  = 'arcsec'", "CUNIT2  = 'arcsec'",
                "CRPIX1  = 64.5", "CRPIX2  = 64.5", "CRVAL1  = 0.0", "CRVAL2  = 0.0", "CDELT1  = 30.0", "CDELT2  = 30.0", "END"};
        StringBuilder header = new StringBuilder();
        for (String card : cards)
            header.append(String.format("%-80s", card));
        byte[] file = new byte[block + (PIXELS * PIXELS + block - 1) / block * block];
        byte[] text = String.format("%-" + block + "s", header).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(text, 0, file, 0, block);
        for (int y = 0; y < PIXELS; y++) // from the south, and x from the east
            for (int x = 0; x < PIXELS; x++)
                file[block + y * PIXELS + x] = (byte) ((east ? x < PIXELS / 2 : y >= PIXELS / 2) ? BRIGHT : DARK);
        return file;
    }

    private static void answer(HttpExchange exchange, byte[] content) throws IOException {
        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream body = exchange.getResponseBody()) {
            body.write(content);
        }
    }

    private static HubConnector client() throws Exception {
        HubConnector client = new HubConnector(DefaultClientProfile.getProfile());
        Metadata metadata = new Metadata();
        metadata.setName("Test");
        client.declareMetadata(metadata);
        client.addMessageHandler(new AbstractMessageHandler("jhv.record.start.completed") {
            @Override
            public Map<?, ?> processCall(HubConnection connection, String sender, Message message) {
                completions.add(message);
                return null;
            }
        });
        client.declareSubscriptions(client.computeSubscriptions());
        client.setActive(true);
        check(client.isConnected(), "No connection to the hub");
        return client;
    }

    private static String programId(HubConnector client, Process program) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < end) {
            check(program.isAlive(), "The program ended");
            for (Object value : client.getClientMap().values()) {
                if (value instanceof Client c && c.getMetadata() != null && "JHelioviewer".equals(c.getMetadata().getName()) && c.getSubscriptions() != null
                        && programs.add(c.getId()))
                    return c.getId();
            }
            Thread.sleep(20);
        }
        throw new AssertionError("The program did not connect to the hub");
    }

    private static void send(HubConnector client, String jhv, Message message) throws Exception {
        Response response = client.callAndWait(jhv, message, 20);
        check(response.isOK(), message.getMType() + ": " + response);
    }

    // Returns the file that the program has written.
    private static Path record(HubConnector client, String jhv, String mode) throws Exception {
        send(client, jhv, new Message("jhv.record.start").addParam("mode", mode).addParam("size", "ORIGINAL"));
        Message completion = completions.poll(20, TimeUnit.SECONDS);
        check(completion != null && "success".equals(completion.getParam("status")), "Recording " + mode + ": " + completion);
        return Path.of(completion.getParam("output").toString());
    }

    // Seeks only once the image is there: the program sets the saved time when it has restored the state.
    private static void checkState(HubConnector client, String jhv) throws Exception {
        String request = imageRequests.poll(20, TimeUnit.SECONDS);
        check(request != null && request.contains("sourceId=7&startTime=2026-01-15T12:00:00Z&endTime=2026-01-15T13:00:00Z&cadence=1800"),
                "Image request: " + request);
        awaitImage(client, jhv, true);
        send(client, jhv, new Message("jhv.playback.seek-time").addParam("time", "2026-01-15T13:00:00"));
        awaitImage(client, jhv, false);
        check(imageRequests.isEmpty(), "The images were requested again");
    }

    // The program does not tell when it has restored a state or decoded an image, so take screenshots until one shows it.
    private static void awaitImage(HubConnector client, String jhv, boolean east) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        String difference;
        do {
            Path screenshot = record(client, jhv, "SHOT");
            BufferedImage image = ImageIO.read(Path.of(screenshot.toString().replace("%04d", "0001")).toFile());
            check(image.getWidth() == SIZE && image.getHeight() == SIZE, "Screenshot of " + image.getWidth() + "x" + image.getHeight());
            difference = difference(image, east);
        } while (difference != null && System.nanoTime() < end);
        check(difference == null, "Screenshot of the " + (east ? "first" : "second") + " image: " + difference);
    }

    private static void checkMovie(Path movie) throws Exception {
        check(movie.toString().endsWith(".mp4"), "Movie file: " + movie);
        Platform.init();
        Process decoder = new ProcessBuilder(Platform.nativeFile("ffmpeg").toString(), "-v", "error", "-i", movie.toString(),
                "-f", "image2pipe", "-c:v", "ppm", "-").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        decoder.getOutputStream().close();
        byte[] frames = decoder.getInputStream().readAllBytes();
        check(decoder.waitFor() == 0, "FFmpeg cannot read the movie");
        byte[] header = ("P6\n" + SIZE + " " + SIZE + "\n255\n").getBytes(StandardCharsets.US_ASCII);
        int length = header.length + SIZE * SIZE * 3;
        check(frames.length == 2 * length, "Not a movie of two frames: " + frames.length + " bytes");
        for (int i = 0; i < 2; i++) {
            ByteArrayInputStream in = new ByteArrayInputStream(frames, i * length, length);
            check(Arrays.equals(in.readNBytes(header.length), header), "Wrong size of frame " + i);
            byte[] rgb = in.readAllBytes();
            BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
            for (int p = 0; p < SIZE * SIZE; p++)
                image.setRGB(p % SIZE, p / SIZE, (rgb[3 * p] & 255) << 16 | (rgb[3 * p + 1] & 255) << 8 | rgb[3 * p + 2] & 255);
            String difference = difference(image, i == 0);
            check(difference == null, "Movie frame " + i + ": " + difference);
        }
    }

    // One pixel in each quadrant of the disk, near its center.
    @Nullable
    private static String difference(BufferedImage image, boolean east) {
        int d = SIZE / 16;
        for (int y = -d; y <= d; y += 2 * d) {
            for (int x = -d; x <= d; x += 2 * d) {
                int gray = image.getRGB(SIZE / 2 + x, SIZE / 2 + y) & 255;
                boolean bright = east ? x < 0 : y < 0;
                if (bright ? gray < 180 : gray > 80)
                    return "gray level " + gray + " at " + x + "," + y;
            }
        }
        return null;
    }

    private static void checkExit(Process program, Path log) throws Exception {
        program.destroy();
        check(program.waitFor(20, TimeUnit.SECONDS), "The program does not end");
        if (program.supportsNormalTermination())
            check(program.exitValue() == 128 + 15, "Exit status " + program.exitValue());
        for (String line : Files.readAllLines(log)) {
            boolean unreachable = line.contains("LoadSources") && LIVE_SERVERS.stream().anyMatch(line::contains);
            check(unreachable || !line.matches(".*(\\] WARNING |\\] SEVERE |Exception|Error).*"), "Logged: " + line);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
