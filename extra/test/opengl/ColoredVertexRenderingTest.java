package org.helioviewer.jhv.opengl;

import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.base.BufferUtils;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.display.MapMode;
import org.helioviewer.jhv.display.MapScale;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.event.EventBatch;
import org.helioviewer.jhv.event.EventGeometry;
import org.helioviewer.jhv.event.EventMetadata;
import org.helioviewer.jhv.event.EventParameter;
import org.helioviewer.jhv.event.SWEKCatalog;
import org.helioviewer.jhv.event.SWEKSession;
import org.helioviewer.jhv.event.SWEKSupplier;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;

import org.json.JSONObject;

public final class ColoredVertexRenderingTest {

    private static final int SIZE = 256;
    private static final float VIEW_WIDTH = 4;
    private static final float POINT_SIZE = 32;
    private static final float POINT_CORNER_OFFSET = 15 * VIEW_WIDTH / SIZE;

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        if (args.length > 1)
            throw new IllegalArgumentException("usage: ColoredVertexRenderingTest [output.png]");

        checkVertexData();
        initApplication();
        AngleRenderer renderer = AngleRenderer.pbuffer(SIZE, SIZE);
        GLSLLine line = new GLSLLine(true);
        GLSLPoint point = new GLSLPoint(true);
        GLSLShape shape = new GLSLShape(true);
        try {
            GLRenderer.reshape(SIZE, SIZE);
            line.init();
            point.init();
            shape.init();

            Viewport vp = Display.getViewport(0);
            GL.glViewport(vp.x, vp.yGL, vp.width, vp.height);
            GL.glClearColor(0, 0, 0, 0);
            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            Transform.ortho(vp.aspect, VIEW_WIDTH, 0, 0, Quat.ZERO);

            drawTriangles(shape);
            drawPoints(point, vp);
            drawLines(line, vp);
            checkNoErrors("ColoredVertexRenderingTest.render");

            ByteBuffer pixels = readPixels();
            checkColor(pixels, -1.4f, 1.05f, Colors.Red.bytes(), "first triangle");
            checkColor(pixels, 1.4f, 1.05f, Colors.Green.bytes(), "triangle after replacement upload");
            checkColor(pixels, -1.4f, -1.35f, Colors.Cyan.bytes(), "cyan point");
            checkColor(pixels, 1.4f, -1.35f, Colors.Magenta.bytes(), "magenta point");
            checkBlack(pixels, -1.4f + POINT_CORNER_OFFSET, -1.35f + POINT_CORNER_OFFSET, "point bounding-box corner");
            checkColor(pixels, -0.9f, -0.15f, Colors.Yellow.bytes(), "joined polyline");
            checkColor(pixels, 0.45f, 0, Colors.Blue.bytes(), "first disconnected segment");
            checkColor(pixels, 1.35f, 0, Colors.Blue.bytes(), "second disconnected segment");
            checkBlack(pixels, 0.9f, -0.25f, "gap between disconnected segments");

            drawTranslucentLines(line, vp);
            checkNoErrors("ColoredVertexRenderingTest.translucent");
            ByteBuffer translucentPixels = readPixels();
            checkBoundedCyan(translucentPixels, -1.0f, -0.9f, 110, 145, "translucent shallow join");
            checkBoundedCyan(translucentPixels, -0.4f, -0.8f, 110, 145, "translucent repeated vertex");
            checkBoundedCyan(translucentPixels, 0.2f, -0.6f, 110, 210, "translucent hard corner");
            checkBlack(translucentPixels, 0.6f, -0.9f, "gap between translucent disconnected segments");
            checkBoundedCyan(translucentPixels, 1.15f, -0.9f, 110, 145, "translucent second segment");

            drawTranslucentPoints(point, vp);
            checkNoErrors("ColoredVertexRenderingTest.translucentPoints");
            ByteBuffer translucentPointPixels = readPixels();
            checkBoundedCyan(translucentPointPixels, -1.0f, 0.0f, 110, 145, "translucent point");
            checkBlack(translucentPointPixels, 0.0f, 0.0f, "empty space between translucent points");
            checkBoundedCyan(translucentPointPixels, 1.0f, 0.0f, 110, 145, "second translucent point");

            checkInstancedPoints(point, shape, vp);
            checkNoErrors("ColoredVertexRenderingTest.instancedPoints");

            checkSwekIconTransparency(line, vp);
            checkNoErrors("ColoredVertexRenderingTest.swekIconTransparency");

            if (args.length == 1)
                writeImage(pixels, Path.of(args[0]));
        } finally {
            shape.dispose();
            point.dispose();
            line.dispose();
            renderer.destroy();
        }
        System.out.println("ColoredVertexRenderingTest passed");
    }

    private static void checkVertexData() {
        byte[] firstColor = {1, 2, 3, 4};
        byte[] secondColor = {5, 6, 7, 8};
        BufVertex vertices = new BufVertex();
        vertices.putVertex(1.25f, -2.5f, 3.75f, 1, firstColor);
        vertices.putVertex(1.25f, -2.5f, 3.75f, 1, secondColor);
        check(!vertices.hasOpaque(), "Translucent vertices must not report opaque");

        ByteBuffer buffer = vertices.toBuffer().duplicate().order(ByteOrder.nativeOrder());
        check(buffer.remaining() == 2 * BufVertex.BYTES_PER_VERTEX, "Incorrect interleaved buffer size");
        checkVertex(buffer, 0, 1.25f, -2.5f, 3.75f, 1, firstColor);
        checkVertex(buffer, 1, 1.25f, -2.5f, 3.75f, 1, secondColor);

        DirectBufVertex direct = new DirectBufVertex(vertices);
        check(direct.count() == vertices.getCount() && !direct.hasOpaque() && direct.buffer().equals(vertices.toBuffer()), "Incorrect retained vertex buffer");

        vertices.clear();
        check(!vertices.hasOpaque(), "Cleared buffer must reset opaque flag");
        vertices.startLine(1, 2, 3, 1, firstColor);
        vertices.putVertex(4, 5, 6, 1, Colors.Red.bytes());
        vertices.endLine();
        check(vertices.hasOpaque(), "Opaque vertex must set opaque flag");
        check(new DirectBufVertex(List.of(vertices)).hasOpaque(), "List DirectBufVertex must propagate opaque flag");
        vertices.clear();
        check(!vertices.hasOpaque(), "Cleared buffer must reset opaque flag after opaque write");
        vertices.startLine(1, 2, 3, 1, firstColor);
        vertices.putVertex(4, 5, 6, 1, secondColor);
        vertices.endLine();

        ByteBuffer retained = direct.buffer().duplicate().order(ByteOrder.nativeOrder());
        checkVertex(retained, 0, 1.25f, -2.5f, 3.75f, 1, firstColor);
        checkVertex(retained, 1, 1.25f, -2.5f, 3.75f, 1, secondColor);

        buffer = vertices.toBuffer().duplicate().order(ByteOrder.nativeOrder());
        check(buffer.remaining() == 4 * BufVertex.BYTES_PER_VERTEX, "Incorrect line buffer size");
        checkVertex(buffer, 0, 1, 2, 3, 1, Colors.Null);
        checkVertex(buffer, 1, 1, 2, 3, 1, firstColor);
        checkVertex(buffer, 2, 4, 5, 6, 1, secondColor);
        checkVertex(buffer, 3, 4, 5, 6, 1, Colors.Null);

        BufVertex grown = new BufVertex(64);
        for (int i = 0; i <= 64; i++)
            grown.putVertex(i, -i, i / 2f, 1, firstColor);
        buffer = grown.toBuffer().duplicate().order(ByteOrder.nativeOrder());
        check(buffer.remaining() == 65 * BufVertex.BYTES_PER_VERTEX, "Incorrect grown buffer size");
        checkVertex(buffer, 0, 0, 0, 0, 1, firstColor);
        checkVertex(buffer, 64, 64, -64, 32, 1, firstColor);
    }

    private static void checkVertex(ByteBuffer buffer, int index, float x, float y, float z, float w, byte[] color) {
        int offset = index * BufVertex.BYTES_PER_VERTEX;
        check(buffer.getFloat(offset) == x && buffer.getFloat(offset + 4) == y && buffer.getFloat(offset + 8) == z
                && buffer.getFloat(offset + 12) == w, "Incorrect vertex position");
        for (int i = 0; i < 4; i++)
            check(buffer.get(offset + 16 + i) == color[i], "Incorrect vertex color");
    }

    private static void initApplication() throws Exception {
        System.setProperty("user.timezone", TimeZone.getDefault().getID());
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Locale.setDefault(Locale.US);
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        AppInit.loadSpice();
    }

    private static void drawTriangles(GLSLShape shape) {
        BufVertex vertices = new BufVertex();
        vertices.putVertex(-1.75f, 0.7f, 0, 1, Colors.Red.bytes());
        vertices.putVertex(-1.05f, 0.7f, 0, 1, Colors.Red.bytes());
        vertices.putVertex(-1.4f, 1.4f, 0, 1, Colors.Red.bytes());
        shape.uploadAndClear(vertices);
        shape.renderShape(GL.TRIANGLES);

        vertices.putVertex(1.05f, 0.7f, 0, 1, Colors.Green.bytes());
        vertices.putVertex(1.75f, 0.7f, 0, 1, Colors.Green.bytes());
        vertices.putVertex(1.4f, 1.4f, 0, 1, Colors.Green.bytes());
        shape.uploadAndClear(vertices);
        shape.renderShape(GL.TRIANGLES);
    }

    private static void drawPoints(GLSLPoint point, Viewport vp) {
        BufVertex vertices = new BufVertex(2);
        vertices.putVertex(-1.4f, -1.35f, 0, POINT_SIZE, Colors.Cyan.bytes());
        vertices.putVertex(1.4f, -1.35f, 0, POINT_SIZE, Colors.Magenta.bytes());
        point.uploadAndClear(vertices);
        point.renderPoints(vp, 1);
    }

    private static void drawLines(GLSLLine line, Viewport vp) {
        BufVertex vertices = new BufVertex();
        polyline(vertices, Colors.Yellow.bytes(), -1.65f, 0.2f, -0.9f, -0.15f, -0.2f, 0.2f);
        polyline(vertices, Colors.Blue.bytes(), 0.2f, 0.25f, 0.7f, -0.25f);
        polyline(vertices, Colors.Blue.bytes(), 1.1f, -0.25f, 1.6f, 0.25f);
        line.upload(new DirectBufVertex(vertices));
        line.renderLine(vp, 0.025);
    }

    private static void drawTranslucentLines(GLSLLine line, Viewport vp) {
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
        byte[] translucentCyan = Colors.bytes(0, 255, 255, 128);
        BufVertex vertices = new BufVertex();
        // True shallow join at (-1.0, -0.9), repeated zero-length vertex at (-0.4, -0.8),
        // hard acute corner at (0.2, -0.6), and a disconnected segment.
        polyline(vertices, translucentCyan, -1.6f, -0.9f, -1.0f, -0.9f, -0.4f, -0.8f, -0.4f, -0.8f, 0.2f, -0.6f, -0.2f, -1.2f);
        polyline(vertices, translucentCyan, 0.9f, -0.9f, 1.4f, -0.9f);
        check(!vertices.hasOpaque(), "Translucent line batch must skip opaque pass");
        line.uploadAndClear(vertices);
        line.renderLine(vp, 0.025);
    }

    private static void drawTranslucentPoints(GLSLPoint point, Viewport vp) {
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
        byte[] translucentCyan = Colors.bytes(0, 255, 255, 128);
        BufVertex vertices = new BufVertex(2);
        vertices.putVertex(-1.0f, 0.0f, 0, POINT_SIZE, translucentCyan);
        vertices.putVertex(1.0f, 0.0f, 0, POINT_SIZE, translucentCyan);
        check(!vertices.hasOpaque(), "Translucent point batch must skip opaque pass");
        point.uploadAndClear(vertices);
        point.renderPoints(vp, 1);
    }

    private static void checkInstancedPoints(GLSLPoint point, GLSLShape other, Viewport vp) {
        // Point centered 8 px outside the left edge with radius 24 px must clip cleanly instead of disappearing.
        BufVertex vertices = new BufVertex(3);
        vertices.putVertex(-2.125f, 0.0f, 0, 48, Colors.Red.bytes());
        vertices.putVertex(0.0f, 0.0f, 0, 96, Colors.Magenta.bytes());
        vertices.putVertex(1.4f, 0.0f, 0, POINT_SIZE, Colors.Blue.bytes());
        point.uploadAndClear(vertices);

        // Bind a different VBO via another object before offset rebinding so bind(byteOffset) must rebind its own VBO.
        drawTriangles(other);
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);

        // Non-zero first offset selects only the large 96 px middle point.
        point.renderPoints(vp, 1, 1, 1);
        ByteBuffer slicePixels = readPixels();
        checkBlack(slicePixels, -1.9f, 0.0f, "skipped leading point");
        checkColor(slicePixels, 40 * VIEW_WIDTH / SIZE, 0.0f, Colors.Magenta.bytes(), "large 96 px point interior");
        checkBlack(slicePixels, 40 * VIEW_WIDTH / SIZE, 40 * VIEW_WIDTH / SIZE, "large 96 px point corner");
        checkBlack(slicePixels, 1.4f, 0.0f, "skipped trailing point");

        // Rebinding back to offset 0 draws the edge-clipped leading point.
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
        point.renderPoints(vp, 1, 0, 1);
        ByteBuffer edgePixels = readPixels();
        checkColor(edgePixels, -1.9f, 0.0f, Colors.Red.bytes(), "partially offscreen point");
        checkBlack(edgePixels, -1.5f, 0.0f, "outside partially offscreen point");
        checkBlack(edgePixels, 0.0f, 0.0f, "unselected middle point");
    }

    private static void checkSwekIconTransparency(GLSLLine line, Viewport vp) throws Exception {
        SWEKCatalog catalog = SWEKLayer.SESSION.catalog();
        SWEKSupplier supplier = catalog.getGroups().stream()
                .filter(g -> "Flare".equals(g.getName()))
                .flatMap(g -> catalog.getSuppliers(g).stream())
                .findFirst()
                .orElseThrow();
        SWEKSupplier otherSupplier = catalog.getGroups().stream()
                .filter(g -> !"Flare".equals(g.getName()))
                .flatMap(g -> catalog.getSuppliers(g).stream())
                .findFirst()
                .orElseThrow();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (UiThread.postAndWait(() -> SWEKIconImages.full(supplier.group().getIconKey())) == null
                || UiThread.postAndWait(() -> SWEKIconImages.full(otherSupplier.group().getIconKey())) == null) {
            if (System.nanoTime() >= deadline)
                throw new AssertionError("Timed out waiting for SWEK icons");
            Thread.sleep(10);
        }
        Method replaceEvents = SWEKSession.class.getDeclaredMethod("replaceEvents", EventBatch.class);
        replaceEvents.setAccessible(true);
        Method removeSupplier = SWEKSession.class.getDeclaredMethod("removeSupplier", SWEKSupplier.class);
        removeSupplier.setAccessible(true);
        Method findProjectedEvent = SWEKLayer.class.getDeclaredMethod(
                "findProjectedEvent", List.class, long.class, MapView.class, Viewport.class, Vec2.class);
        findProjectedEvent.setAccessible(true);
        Method activeEvents = SWEKLayer.class.getDeclaredMethod("activeEvents", long.class);
        activeEvents.setAccessible(true);

        long time = 1_700_000_000_000L;
        SolarEvent event = new SolarEvent(supplier, 1, time - 60_000, time + 60_000,
                new EventGeometry(new Vec3(0, 0, 1.05), new float[0]),
                SolarEvent.CMEParameters.DEFAULT,
                new EventMetadata(new EventParameter[0], new EventParameter[0]));
        SolarEvent rearEvent = new SolarEvent(otherSupplier, 2, time - 60_000, time + 60_000,
                new EventGeometry(new Vec3(0, 0, -1.0), new float[0]),
                SolarEvent.CMEParameters.DEFAULT,
                new EventMetadata(new EventParameter[0], new EventParameter[0]));
        SolarEvent arcEvent = new SolarEvent(supplier, 3, time - 60_000, time + 60_000,
                new EventGeometry(new Vec3(0, 0, 1.0), new float[0]),
                new SolarEvent.CMEParameters(500, 0, 30, Quat.ZERO),
                new EventMetadata(new EventParameter[0], new EventParameter[0]));
        SWEKLayer swek = new SWEKLayer(new JSONObject().put("icons", true));
        try {
            swek.setEnabled(true);
            replaceEvents.invoke(SWEKLayer.SESSION, new EventBatch(1, List.of(event), List.of()));
            swek.init();
            // Zoom to 0.4 world units so the 0.1-wide icon spans 64x64 px around (0, 0).
            Transform.ortho(vp.aspect, 0.4f, 0, 0, Quat.ZERO);
            Position obs = new Position(new JHVTime(time), 215, 0, 0);
            MapView mv = MapView.create(Display.getCamera(), obs,
                    MapMode.Orthographic, GridType.Viewpoint, new MapScale[]{MapScale.ortho});

            // A failed icon upload must not be cached; retrying after restoring maxTextureSize must succeed.
            int savedMaxTextureSize = GL.maxTextureSize;
            GL.maxTextureSize = 1;
            try {
                GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
                swek.render(mv, vp);
                check(maxChannel(readPixels(), 0, 0, 3) == 0, "Failed SWEK icon upload should not draw");
            } finally {
                GL.maxTextureSize = savedMaxTextureSize;
            }

            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            swek.render(mv, vp);

            // Confirm the icon actually rendered at center and has transparent corners.
            ByteBuffer iconPixels = readPixels();
            check(maxChannel(iconPixels, 0, 0, 3) >= 150, "SWEK icon did not render at center");
            check(maxChannel(iconPixels, -0.45f, 0.45f, 3) == 0, "SWEK icon corner must be transparent");

            // Draw two red lines behind the icon (z = 0 < 1.05): one across the transparent top corners
            // and one across the opaque center. Transparent corners must not write depth, while the icon body still occludes.
            BufVertex lineVerts = new BufVertex();
            polyline(lineVerts, Colors.Red.bytes(), -0.15f, 0.045f, 0.15f, 0.045f);
            polyline(lineVerts, Colors.Red.bytes(), -0.15f, 0.0f, 0.15f, 0.0f);
            line.uploadAndClear(lineVerts);
            line.renderLine(vp, 0.025);

            ByteBuffer pixels = readPixels();
            // Map 0.4-wide view coords into VIEW_WIDTH (4.0) coordinates for checkColor (10x scale).
            checkColor(pixels, -0.45f, 0.45f, Colors.Red.bytes(), "line behind transparent SWEK icon corner");
            checkColor(pixels, 0.45f, 0.45f, Colors.Red.bytes(), "line behind opposite transparent SWEK icon corner");
            for (int c = 0; c < 4; c++)
                check(maxChannel(pixels, 0.0f, 0.0f, c) == maxChannel(iconPixels, 0.0f, 0.0f, c),
                        "line behind opaque SWEK icon center must stay occluded (channel " + c + ")");

            // Projected HPC mode must occult rear-side icons while keeping visible icons synchronized with texBuf.
            Transform.ortho2D(vp.aspect, 1, 0, 0);
            MapView hpcMv = MapView.create(Display.getCamera(), obs,
                    MapMode.HPC, GridType.Viewpoint, new MapScale[]{MapScale.hpc(1, 1)});
            check(hpcMv.projectToScreen(vp, new Vec3(0, 0, -1)) == null, "Rear HPC point must be occulted");
            check(hpcMv.projectToScreen(vp, new Vec3(0, 0, 1)) != null, "Front HPC point must be visible");

            removeSupplier.invoke(SWEKLayer.SESSION, supplier);
            replaceEvents.invoke(SWEKLayer.SESSION, new EventBatch(2, List.of(rearEvent), List.of()));
            UiThread.postAndWait(() -> {});
            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            swek.renderScale(hpcMv, vp);
            check(maxChannel(readPixels(), 0, 0, 3) == 0, "Occulted rear SWEK icon must not render in HPC");
            check(findProjectedEvent.invoke(null, activeEvents.invoke(swek, time), time, hpcMv, vp, new Vec2(0, 0)) == null,
                    "Occulted rear SWEK event must not match hover picking in HPC");

            replaceEvents.invoke(SWEKLayer.SESSION, new EventBatch(3, List.of(event), List.of()));
            UiThread.postAndWait(() -> {});
            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            swek.renderScale(hpcMv, vp);
            ByteBuffer mixedPixels = readPixels();
            check(maxChannel(mixedPixels, 0, 0, 3) >= 150, "Front SWEK icon after occulted event did not render in HPC");

            removeSupplier.invoke(SWEKLayer.SESSION, otherSupplier);
            UiThread.postAndWait(() -> {});
            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            swek.renderScale(hpcMv, vp);
            ByteBuffer frontOnlyPixels = readPixels();
            for (int c = 0; c < 4; c++)
                check(maxChannel(mixedPixels, 0, 0, c) == maxChannel(frontOnlyPixels, 0, 0, c),
                        "Front SWEK icon after occulted event changed channel " + c);

            // Arc events must neither draw an icon nor match hover picking in Latitudinal mode.
            MapView latiMv = MapView.create(Display.getCamera(), obs,
                    MapMode.Latitudinal, GridType.Viewpoint, new MapScale[]{MapScale.lati});
            check(findProjectedEvent.invoke(null, activeEvents.invoke(swek, time), time, latiMv, vp, new Vec2(0, 0)) != null,
                    "Regular SWEK event must match hover picking in Latitudinal mode");

            removeSupplier.invoke(SWEKLayer.SESSION, supplier);
            replaceEvents.invoke(SWEKLayer.SESSION, new EventBatch(4, List.of(arcEvent), List.of()));
            UiThread.postAndWait(() -> {});
            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            swek.renderScale(latiMv, vp);
            check(maxChannel(readPixels(), 0, 0, 3) == 0, "Arc SWEK event must not render icon in Latitudinal mode");
            check(findProjectedEvent.invoke(null, activeEvents.invoke(swek, time), time, latiMv, vp, new Vec2(0, 0)) == null,
                    "Arc SWEK event must not match hover picking in Latitudinal mode");
        } finally {
            Transform.ortho(vp.aspect, VIEW_WIDTH, 0, 0, Quat.ZERO);
            swek.setEnabled(false);
            removeSupplier.invoke(SWEKLayer.SESSION, supplier);
            removeSupplier.invoke(SWEKLayer.SESSION, otherSupplier);
            swek.dispose();
        }
    }

    private static void polyline(BufVertex vertices, byte[] color, float... coordinates) {
        vertices.startLine(coordinates[0], coordinates[1], 0, 1, color);
        for (int i = 2; i < coordinates.length; i += 2)
            vertices.putVertex(coordinates[i], coordinates[i + 1], 0, 1, color);
        vertices.endLine();
    }

    private static ByteBuffer readPixels() {
        ByteBuffer pixels = BufferUtils.newByteBuffer(4 * SIZE * SIZE);
        GL.glReadPixels(0, 0, SIZE, SIZE, GL.RGBA, GL.UNSIGNED_BYTE, pixels);
        return pixels;
    }

    private static void checkColor(ByteBuffer pixels, float x, float y, byte[] expected, String label) {
        for (int channel = 0; channel < 3; channel++) {
            int value = maxChannel(pixels, x, y, channel);
            if (expected[channel] == 0)
                check(value <= 20, label + " has unexpected channel " + channel + " value " + value);
            else
                check(value >= 180, label + " channel " + channel + " is " + value);
        }
    }

    private static void checkBoundedCyan(ByteBuffer pixels, float x, float y, int min, int max, String label) {
        int red = maxChannel(pixels, x, y, 0);
        int green = maxChannel(pixels, x, y, 1);
        int blue = maxChannel(pixels, x, y, 2);
        check(red <= 10, label + " has unexpected red value " + red);
        check(green >= min && green <= max, label + " green channel is " + green + ", expected [" + min + ", " + max + "]");
        check(blue >= min && blue <= max, label + " blue channel is " + blue + ", expected [" + min + ", " + max + "]");
    }

    private static void checkBlack(ByteBuffer pixels, float x, float y, String label) {
        for (int channel = 0; channel < 3; channel++)
            check(maxChannel(pixels, x, y, channel) == 0, label + " is not empty");
    }

    private static int maxChannel(ByteBuffer pixels, float x, float y, int channel) {
        int centerX = Math.round(SIZE * (0.5f + x / VIEW_WIDTH));
        int centerY = Math.round(SIZE * (0.5f + y / VIEW_WIDTH));
        int maximum = 0;
        for (int py = centerY - 2; py <= centerY + 2; py++) {
            for (int px = centerX - 2; px <= centerX + 2; px++)
                maximum = Math.max(maximum, pixels.get(4 * (py * SIZE + px) + channel) & 0xff);
        }
        return maximum;
    }

    private static void writeImage(ByteBuffer pixels, Path output) throws Exception {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int offset = 4 * (y * SIZE + x);
                int rgb = (pixels.get(offset) & 0xff) << 16 | (pixels.get(offset + 1) & 0xff) << 8 | pixels.get(offset + 2) & 0xff;
                image.setRGB(x, SIZE - 1 - y, rgb);
            }
        }
        Path absolute = output.toAbsolutePath().normalize();
        if (absolute.getParent() != null)
            Files.createDirectories(absolute.getParent());
        check(ImageIO.write(image, "png", absolute.toFile()), "PNG writer unavailable");
        System.out.println("Rendered image: " + absolute);
    }

    private static void checkNoErrors(String label) {
        check(!GLException.checkErrors(label), "GL error: " + label);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

    private ColoredVertexRenderingTest() {}
}
