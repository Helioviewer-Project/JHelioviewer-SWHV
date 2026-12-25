package org.helioviewer.jhv.opengl;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import org.helioviewer.jhv.annotation.AnnotationMode;
import org.helioviewer.jhv.annotation.Annotations;
import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.base.BufferUtils;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.display.MapMode;
import org.helioviewer.jhv.display.MapScale;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.input.InputController;
import org.helioviewer.jhv.input.Interaction;
import org.helioviewer.jhv.input.PointerEvent;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.ConnectionLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.connect.LoadConnectivity;
import org.helioviewer.jhv.layers.connect.SunJSONTypes;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.SphericalCoords;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;

import org.json.JSONArray;
import org.json.JSONObject;

public final class AnnotationRenderingTest {

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Locale.setDefault(Locale.US);
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        DisplayController.setRenderRequestHandler(_ -> {});
        AngleRenderer renderer = AngleRenderer.pbuffer(384, 384);
        try {
            for (Layer layer : Layers.getLayers())
                layer.setEnabled(false);
            ConnectionLayer connections = Layers.getConnectionLayer();
            connections.setEnabled(true);
            JHVTime time = new JHVTime("2026-01-15T12:00:00");
            for (int[] size : new int[][]{{320, 256}, {256, 320}}) {
                GLRenderer.reshape(size[0], size[1]);
                Viewport vp = Display.getViewport(0);
                for (double distance : new double[]{2, 10, 215}) {
                    for (double tilt : new double[]{0, .35}) {
                        Position displayed = new Position(time, distance, tilt, tilt / 2);
                        DisplayController.setViewpointUpdate(_ -> displayed, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
                        for (MapMode mode : new MapMode[]{MapMode.HPC, MapMode.RadialWarp, MapMode.RectWarp, MapMode.Latitudinal}) {
                            Display.setMapMode(mode);
                            DisplayController.cameraFromJson(new JSONObject()
                                    .put("width", mode == MapMode.RadialWarp ? 1.1 : 1)
                                    .put("dragRotation", Quat.createAxisY(.6).toJson()));
                            double angle = 1.5 * Math.toDegrees(Math.asin(1 / distance));
                            MapScale scale = switch (mode) {
                                case HPC -> MapScale.hpc(angle, angle);
                                case Latitudinal -> MapScale.lati;
                                default -> MapScale.boxCoxRadial(2, 1);
                            };
                            MapView view = MapView.create(Display.getCamera(), displayed, mode, GridType.Carrington, new MapScale[]{scale});
                            String context = mode + " D=" + distance + " tilt=" + tilt + " " + vp.width + "x" + vp.height;
                            for (double z : new double[]{.8, .5 / distance, .9975 / distance, -.4, 1 / distance}) {
                                if (z == 1 / distance && tilt != 0)
                                    continue; // Exact tangency is constructed in the unrotated observer frame.
                                Vec3 point = point(z, .6);
                                Vec3 world = world(point, displayed);
                                Vec2 expected = screen(mode, world, point, distance, vp);
                                boolean visible = mode == MapMode.Latitudinal || z >= 1 / distance;
                                Vec2 projected = view.projectToScreen(vp, world);
                                if (visible)
                                    check(projected != null && Math.hypot(projected.x - expected.x, projected.y - expected.y) < 2e-12, context + " public projection");
                                else
                                    check(projected == null, context + " hidden public projection");
                                ByteBuffer pixels = draw(view, vp, connections, List.of(world), List.of(), null);
                                checkPoint(pixels, vp, expected, visible, context + " point z=" + z);
                            }
                            Vec3 hidden0 = world(point(.5 / distance, .4), displayed);
                            Vec3 hidden1 = world(point(.5 / distance, .8), displayed);
                            ByteBuffer pixels = draw(view, vp, connections, List.of(), List.of(hidden0, hidden1), null);
                            check((count(pixels) > 0) == (mode == MapMode.Latitudinal), context + " hidden line");

                            Vec3 a = point(.8, Math.PI / 2 - .6), b = point(.8, Math.PI / 2 + .6);
                            List<Vec3> split = List.of(world(point(.8, Math.PI / 2 - .8), displayed), world(a, displayed),
                                    world(point(.5 / distance, Math.PI / 2), displayed), world(b, displayed),
                                    world(point(.8, Math.PI / 2 + .8), displayed));
                            pixels = draw(view, vp, connections, List.of(), split, null);
                            checkPoint(pixels, vp, screen(mode, world(a, displayed), a, distance, vp), true, context + " first strip");
                            checkPoint(pixels, vp, screen(mode, world(b, displayed), b, distance, vp), true, context + " second strip");
                            if (mode != MapMode.Latitudinal) {
                                Vec2 pa = screen(mode, world(a, displayed), a, distance, vp);
                                Vec2 pb = screen(mode, world(b, displayed), b, distance, vp);
                                check(near(pixels, vp, new Vec2((pa.x + pb.x) / 2, (pa.y + pb.y) / 2)) == 0, context + " hidden strip bridge");
                            }
                            if (tilt == 0) {
                                annotationChecks(view, vp, connections, context);
                            }
                        }
                    }
                }
            }
            gestureChecks(connections, time);
            check(!GLException.checkErrors("AnnotationRenderingTest"), "Annotation GL errors");
        } finally {
            Annotations.clear();
            renderer.destroy();
        }
        System.out.println("AnnotationRenderingTest passed");
    }

    private static void gestureChecks(ConnectionLayer connections, JHVTime time) {
        connections.setConnectivity(new LoadConnectivity.Connectivity(time, List.of(), List.of(), List.of()));
        connections.setHCS(List.of());
        Display.setMapMode(MapMode.Orthographic);
        Position displayed = new Position(time, 215, 0, 0);
        DisplayController.setViewpointUpdate(_ -> displayed, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
        DisplayController.cameraFromJson(new JSONObject().put("fov", 2 * Math.atan(2. / displayed.distance))
                .put("dragRotation", Quat.ZERO.toJson()));
        Viewport vp = Display.getViewport(0);
        int x = vp.x + vp.width / 2, y = vp.yAWT + vp.height / 2;
        PointerEvent press = pointer(x - 24, y - 16), drag = pointer(x + 24, y + 16);
        PointerEvent outside = pointer(-10000, -10000);
        Annotations.setBaseColor(Colors.Magenta);
        for (AnnotationMode mode : AnnotationMode.values()) {
            for (String endpoint : new String[]{"startPoint", "endPoint"}) {
                JSONObject partial = new JSONObject().put("type", mode.name()).put("color", "Magenta")
                        .put(endpoint, new Vec3(0, 0, 1).toJson());
                Annotations.fromJson(new JSONObject().put("activeIndex", 0).put("annotateables", new JSONArray().put(partial)));
                ByteBuffer pixels = gesturePixels(displayed, vp);
                check((count(pixels) > 0) == (mode == AnnotationMode.Cross && endpoint.equals("startPoint")),
                        mode + " partial saved annotation rendering");
                if (mode == AnnotationMode.FOV) {
                    JSONObject camera = DisplayController.cameraToJson();
                    Annotations.zoom();
                    check(camera.similar(DisplayController.cameraToJson()), "partial FOV changed the camera");
                }
            }
            Annotations.clear();
            ViewState.setAnnotationMode(mode);
            gesturePixels(displayed, vp);
            InputController.mousePressed(press);
            InputController.mouseReleased(press);
            check(Annotations.toJson().getJSONArray("annotateables").length() == (mode == AnnotationMode.Cross ? 1 : 0),
                    mode + " press-only completion");

            Annotations.clear();
            InputController.mousePressed(press);
            if (mode != AnnotationMode.Cross) {
                check(Annotations.toJson().getJSONArray("annotateables").isEmpty(), mode + " pending annotation was saved");
                InputController.mouseDragged(drag);
                check(Annotations.toJson().getJSONArray("annotateables").isEmpty(), mode + " complete draft was saved");
                ByteBuffer draft = gesturePixels(displayed, vp);
                check(greenCount(draft) > 0 && count(draft) == 0, mode + " draft color");
                if (mode == AnnotationMode.Rectangle || mode == AnnotationMode.Circle || mode == AnnotationMode.Loop) {
                    InputController.mouseDragged(outside);
                    check(draft.equals(gesturePixels(displayed, vp)), mode + " invalid drag replaced the last valid point");
                }
            } else {
                check(Annotations.pending() == null && Annotations.toJson().getJSONArray("annotateables").length() == 1,
                        "Cross did not commit immediately on press");
            }
            InputController.mouseReleased(drag);
            JSONObject saved = Annotations.toJson();
            JSONArray items = saved.getJSONArray("annotateables");
            check(Annotations.pending() == null && items.length() == 1, mode + " completed annotation count");
            JSONObject item = items.getJSONObject(0);
            check(item.getString("type").equals(mode.name()) && item.has("startPoint")
                    && item.has("endPoint") == (mode != AnnotationMode.Cross), mode + " saved endpoints");
            ByteBuffer committed = gesturePixels(displayed, vp);
            check(count(committed) > 0 && greenCount(committed) == 0, mode + " committed color");
            Annotations.fromJson(saved);
            check(committed.equals(gesturePixels(displayed, vp)), mode + " saved geometry changed on restore");

            Annotations.clear();
            InputController.mousePressed(press);
            InputController.mouseDragged(drag);
            Annotations.clear();
            InputController.mouseReleased(drag);
            check(Annotations.toJson().getJSONArray("annotateables").isEmpty(), mode + " cleared gesture was committed");

            if (mode == AnnotationMode.Rectangle || mode == AnnotationMode.Circle || mode == AnnotationMode.Loop || mode == AnnotationMode.Cross) {
                Annotations.clear();
                InputController.mousePressed(outside);
                InputController.mouseDragged(drag);
                InputController.mouseReleased(drag);
                check(Annotations.toJson().getJSONArray("annotateables").isEmpty(), mode + " invalid press was committed");
            }
        }
        Annotations.clear();
        JSONObject camera = DisplayController.cameraToJson();
        InputController.mouseClicked(new PointerEvent(x, y, 1, 2, true, false, false, false, false));
        check(camera.similar(DisplayController.cameraToJson()), "Shift double click reset the camera");
        InputController.mouseClicked(new PointerEvent(x, y, 1, 2, false, false, false, false, false));
        check(!camera.similar(DisplayController.cameraToJson()), "Double click did not reset the camera");
        DisplayController.cameraFromJson(camera);
        try {
            connections.setGeometry(List.of(parseSunJson()));
            check(count(gesturePixels(displayed, vp)) > 0, "SunJSON did not render in Orthographic mode");
        } finally {
            connections.clear();
        }
        projectedGestureChecks(displayed, vp);
    }

    private static void projectedGestureChecks(Position displayed, Viewport vp) {
        int x = vp.x + vp.width / 2, y = vp.yAWT + vp.height / 2;
        PointerEvent press = pointer(x - 24, y - 16), drag = pointer(x + 40, y + 28);
        PointerEvent plainPress = new PointerEvent(x - 24, y - 16, 1, 1, false, false, false, false, false);
        PointerEvent plainDrag = new PointerEvent(x + 40, y + 28, 1, 1, false, false, false, false, false);
        int[] displayRequests = {0};
        Interaction.Mode savedInteraction = InputController.getMode();
        try {
            for (MapMode mapMode : new MapMode[]{MapMode.HPC, MapMode.Latitudinal, MapMode.RadialWarp, MapMode.RectWarp}) {
                Display.setMapMode(mapMode);
                DisplayController.cameraFromJson(new JSONObject()
                        .put("translation", Vec2.ZERO.toJson())
                        .put("width", mapMode == MapMode.RadialWarp ? 1.1 : 1)
                        .put("dragRotation", Quat.createXY(0.4, 0.7).toJson()));
                GLRenderer.display(displayed);
                MapView view = Display.getMapView();

                DisplayController.setRenderRequestHandler(_ -> displayRequests[0]++);
                for (Interaction.Mode interactionMode : new Interaction.Mode[]{Interaction.Mode.ROTATE, Interaction.Mode.AXIS}) {
                    InputController.setMode(interactionMode);
                    JSONObject before = DisplayController.cameraToJson();
                    displayRequests[0] = 0;
                    InputController.mousePressed(plainPress);
                    InputController.mouseDragged(plainDrag);
                    InputController.mouseReleased(plainDrag);
                    check(before.similar(DisplayController.cameraToJson()), mapMode + " " + interactionMode + " mutated camera");
                    check(displayRequests[0] == 0, mapMode + " " + interactionMode + " requested display");
                }
                JSONObject beforeActions = DisplayController.cameraToJson();
                displayRequests[0] = 0;
                DisplayController.resetViewAxis();
                DisplayController.rotateView90("X");
                DisplayController.rollView(0.5);
                check(beforeActions.similar(DisplayController.cameraToJson()), mapMode + " rotation actions mutated camera");
                check(displayRequests[0] == 0, mapMode + " rotation actions requested display");
                DisplayController.setRenderRequestHandler(_ -> {});

                Vec2 expectedStart = view.mouseToScreen(vp, press.x(), press.y());
                Vec2 expectedEnd = view.mouseToScreen(vp, drag.x(), drag.y());
                for (AnnotationMode annotationMode : new AnnotationMode[]{AnnotationMode.Line, AnnotationMode.FOV}) {
                    Annotations.clear();
                    ViewState.setAnnotationMode(annotationMode);
                    InputController.mousePressed(press);
                    InputController.mouseDragged(drag);
                    InputController.mouseReleased(drag);
                    JSONObject item = Annotations.toJson().getJSONArray("annotateables").getJSONObject(0);
                    checkFlatPoint(item.getJSONObject("startPoint"), expectedStart, mapMode + " " + annotationMode + " startPoint");
                    checkFlatPoint(item.getJSONObject("endPoint"), expectedEnd, mapMode + " " + annotationMode + " endPoint");
                    if (annotationMode == AnnotationMode.FOV) {
                        Annotations.zoom();
                        GLRenderer.display(displayed);
                        MapView zoomed = Display.getMapView();
                        double expectedCenterX = 0.5 * (expectedStart.x + expectedEnd.x);
                        double expectedCenterY = 0.5 * (expectedStart.y + expectedEnd.y);
                        double expectedHalf = 1.1 * Math.max(Math.abs(0.5 * (expectedEnd.y - expectedStart.y)),
                                Math.abs(0.5 * (expectedEnd.x - expectedStart.x)) / vp.aspect);
                        check(Math.abs(zoomed.cameraTranslationX() + expectedCenterX) < 1e-6
                                        && Math.abs(zoomed.cameraTranslationY() + expectedCenterY) < 1e-6,
                                mapMode + " FOV zoom translation mismatch");
                        check(Math.abs(zoomed.cameraWidth(vp) - 2 * expectedHalf) < 1e-6,
                                mapMode + " FOV zoom width expected " + (2 * expectedHalf) + ", got " + zoomed.cameraWidth(vp));
                        // Projected width must stay invariant under observer distance changes and restore at a different distance.
                        JSONObject savedCamera = DisplayController.cameraToJson();
                        Position closer = new Position(displayed.time, 50, 0, 0);
                        DisplayController.setViewpointUpdate(_ -> closer, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
                        GLRenderer.display(closer);
                        check(Math.abs(Display.getMapView().cameraWidth(vp) - 2 * expectedHalf) < 1e-6,
                                mapMode + " width drifted when observer distance changed");
                        DisplayController.zoomFit();
                        DisplayController.cameraFromJson(savedCamera);
                        GLRenderer.display(closer);
                        check(Math.abs(Display.getMapView().cameraWidth(vp) - 2 * expectedHalf) < 1e-6,
                                mapMode + " FOV zoom width did not survive cross-distance JSON restore");
                        DisplayController.setViewpointUpdate(_ -> displayed, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
                        Display.resetViewportZoom();
                    }
                }
            }
        } finally {
            Annotations.clear();
            InputController.setMode(savedInteraction);
            Display.setMapMode(MapMode.Orthographic);
            DisplayController.setRenderRequestHandler(_ -> {});
        }
    }

    private static void checkFlatPoint(JSONObject point, Vec2 expected, String label) {
        Vec3 actual = SphericalCoords.vec3(point.getDouble("r"),
                Math.toRadians(point.getDouble("lon")), Math.toRadians(point.getDouble("lat")));
        check(Math.abs(actual.x - expected.x) < 1e-9 && Math.abs(actual.y - expected.y) < 1e-9 && Math.abs(actual.z) < 1e-9,
                label + " expected (" + expected.x + ", " + expected.y + ", 0), got " + actual);
    }

    private static PointerEvent pointer(int x, int y) {
        return new PointerEvent(x, y, 1, 1, true, false, false, false, false);
    }

    private static ByteBuffer gesturePixels(Position displayed, Viewport vp) {
        GLRenderer.display(displayed);
        ByteBuffer pixels = BufferUtils.newByteBuffer(4 * vp.width * vp.height);
        GL.glReadPixels(0, 0, vp.width, vp.height, GL.RGBA, GL.UNSIGNED_BYTE, pixels);
        return pixels;
    }

    private static int greenCount(ByteBuffer pixels) {
        int count = 0;
        for (int i = 0; i < pixels.capacity(); i += 4)
            if ((pixels.get(i + 1) & 255) > (pixels.get(i) & 255))
                count++;
        return count;
    }

    private static void annotationChecks(MapView view, Viewport vp, ConnectionLayer connections, String context) {
        double distance = view.viewpoint().distance;
        MapMode mode = view.mode();
        for (double z : new double[]{.8, -.4}) {
            Vec3 point = point(z, .6);
            ByteBuffer pixels = draw(view, vp, connections, List.of(), List.of(), annotation("Cross", point, null));
            check((count(pixels) > 0) == (mode == MapMode.Latitudinal || z > 0), context + " cross z=" + z);
        }
        // A real elevated loop has hidden surface feet and a visible apex above the limb.
        // Keep the hidden feet spatially separated from the visible stroke at each distance.
        double longitude = distance == 2 ? Math.PI / 2 : 2 * Math.PI / 3;
        double center = Math.sqrt(3) / 2;
        Vec3 foot = new Vec3(center * Math.sin(longitude), .5, center * Math.cos(longitude));
        Vec3 otherFoot = new Vec3(foot.x, -.5, foot.z);
        Vec3 apex = new Vec3((center + .5) * Math.sin(longitude), 0, (center + .5) * Math.cos(longitude));
        ByteBuffer pixels = draw(view, vp, connections, List.of(), List.of(), annotation("Loop", foot, otherFoot));
        checkPoint(pixels, vp, screen(mode, apex, apex, distance, vp), true, context + " elevated loop apex");
        if (mode != MapMode.Latitudinal)
            check(near(pixels, vp, screen(mode, foot, foot, distance, vp)) == 0, context + " occulted loop foot");

        if (mode == MapMode.RectWarp || mode == MapMode.Latitudinal) {
            Vec3 seam = mode == MapMode.RectWarp ? new Vec3(0, .6, .8) : new Vec3(0, 0, -1);
            pixels = draw(view, vp, connections, List.of(), List.of(), annotation("Cross", seam, null));
            Vec2 location = screen(mode, seam, seam, distance, vp);
            check(near(pixels, vp, new Vec2(-.5 * vp.aspect, location.y)) > 0, context + " left seam");
            check(near(pixels, vp, new Vec2(.5 * vp.aspect, location.y)) > 0, context + " right seam");
            check(near(pixels, vp, new Vec2(0, location.y)) == 0, context + " seam bridge");
        }

        if (mode == MapMode.Latitudinal) {
            for (double[] longitudes : new double[][]{{85, 190}, {190, 85}, {-85, -190}, {-190, -85}, {100, -60}, {-60, 100}, {20, 60}}) {
                double middle = Math.toRadians(.5 * (longitudes[0] + longitudes[1])), top = Math.PI / 6;
                JSONObject state = annotation("Rectangle",
                        SphericalCoords.unit(Math.toRadians(longitudes[0]), top), SphericalCoords.unit(Math.toRadians(longitudes[1]), -top));
                Vec3 inside = SphericalCoords.unit(middle, top), farSide = SphericalCoords.unit(middle + Math.PI, top);
                String rectangle = context + " rectangle from " + longitudes[0] + " to " + longitudes[1];
                for (String stage : new String[]{" drawn", " restored"}) {
                    pixels = draw(view, vp, connections, List.of(), List.of(), state);
                    check(near(pixels, vp, screen(mode, inside, inside, distance, vp)) > 0, rectangle + stage + " misses its top edge");
                    check(near(pixels, vp, screen(mode, farSide, farSide, distance, vp)) == 0, rectangle + stage + " goes around the far side");
                    state = Annotations.toJson();
                }
            }
        }

        for (String type : new String[]{"Line", "FOV"}) {
            ByteBuffer flatPixels = draw(view, vp, connections, List.of(), List.of(),
                    annotation(type, new Vec3(-.08, -.08, 0), new Vec3(.08, .08, 0)));
            check(near(flatPixels, vp, new Vec2(0, 0)) > 0, context + " centered " + type + " clipped in 2D mode");
            if (type.equals("FOV"))
                check(near(flatPixels, vp, new Vec2(0, .08)) > 0, context + " FOV outline edge clipped in 2D mode");
        }

        try {
            connections.setGeometry(List.of(parseSunJson()));
            ByteBuffer sunJsonPixels = draw(view, vp, connections, List.of(), List.of(), new JSONObject().put("annotateables", new JSONArray()));
            check(count(sunJsonPixels) == 0, context + " SunJSON drew raw 3D geometry in projected mode");
        } finally {
            connections.clear();
        }
    }

    private static SunJSONTypes.GeometryCollection parseSunJson() {
        try {
            Method parse = Class.forName("org.helioviewer.jhv.layers.connect.SunJSON").getDeclaredMethod("process", String.class);
            parse.setAccessible(true);
            return (SunJSONTypes.GeometryCollection) parse.invoke(null,
                    "{\"type\":\"SunJSON\",\"time\":\"2026-01-15T12:00:00\",\"geometry\":[{\"type\":\"line\",\"thickness\":5,\"colors\":[[255,0,0,255]],\"coordinates\":[[1.0,-15.0,-15.0],[1.0,15.0,15.0]]}]}");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static JSONObject annotation(String type, Vec3 start, Vec3 end) {
        JSONObject item = new JSONObject().put("type", type).put("color", "Magenta").put("thickness", .008)
                .put("startPoint", start.toJson());
        if (end != null)
            item.put("endPoint", end.toJson());
        return new JSONObject().put("annotateables", new JSONArray().put(item));
    }

    private static ByteBuffer draw(MapView view, Viewport vp, ConnectionLayer connections, List<Vec3> points, List<Vec3> line, JSONObject annotation) {
        connections.setConnectivity(new LoadConnectivity.Connectivity(view.viewpoint().time, points, List.of(), List.of()));
        connections.setHCS(line);
        Annotations.fromJson(annotation);
        Layers.prerender();
        GL.glClearColor(0, 0, 0, 1);
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
        GLRenderer.renderScene(view);
        ByteBuffer pixels = BufferUtils.newByteBuffer(4 * vp.width * vp.height);
        GL.glReadPixels(0, 0, vp.width, vp.height, GL.RGBA, GL.UNSIGNED_BYTE, pixels);
        return pixels;
    }

    private static Vec3 point(double z, double angle) {
        double r = Math.sqrt(1 - z * z);
        return new Vec3(r * Math.sin(angle), r * Math.cos(angle), z);
    }

    // Explicit inverse axis rotations, independent of Position.toQuat().
    private static Vec3 world(Vec3 point, Position displayed) {
        double y = Math.cos(displayed.lat) * point.y + Math.sin(displayed.lat) * point.z;
        double z = -Math.sin(displayed.lat) * point.y + Math.cos(displayed.lat) * point.z;
        return new Vec3(Math.cos(displayed.lon) * point.x - Math.sin(displayed.lon) * z, y,
                Math.sin(displayed.lon) * point.x + Math.cos(displayed.lon) * z);
    }

    private static Vec2 screen(MapMode mode, Vec3 world, Vec3 point, double distance, Viewport vp) {
        double x, y;
        if (mode == MapMode.Latitudinal) {
            x = Math.atan2(world.x, world.z) / (2 * Math.PI);
            y = Math.asin(world.y / world.length()) / Math.PI;
        } else if (mode == MapMode.HPC) {
            double angle = 1.5 * Math.asin(1 / distance);
            x = Math.atan2(point.x, distance - point.z) / (2 * angle);
            y = Math.atan2(point.y, Math.hypot(point.x, distance - point.z)) / (2 * angle);
        } else {
            double px = distance * point.x / (distance - point.z), py = distance * point.y / (distance - point.z);
            if (mode == MapMode.RadialWarp)
                return new Vec2(px / 4, py / 4); // Linear radial scale with outer radius 2.
            double angle = Math.atan2(-px, py);
            if (angle < 0)
                angle += 2 * Math.PI;
            x = angle / (2 * Math.PI) - .5;
            y = Math.hypot(px, py) / 2 - .5;
        }
        return new Vec2(x * vp.aspect, y);
    }

    private static boolean colored(ByteBuffer pixels, int offset) {
        // Both consumer colors have red > green, including antialiased stroke edges.
        return (pixels.get(offset) & 255) > (pixels.get(offset + 1) & 255);
    }

    private static int count(ByteBuffer pixels) {
        int count = 0;
        for (int i = 0; i < pixels.capacity(); i += 4)
            if (colored(pixels, i))
                count++;
        return count;
    }

    private static int near(ByteBuffer pixels, Viewport vp, Vec2 point) {
        double width = Display.getMapMode() == MapMode.RadialWarp ? 1.1 : 1;
        int cx = (int) Math.round(vp.width / 2. + point.x * vp.height / width - .5);
        int cy = (int) Math.round(vp.height / 2. + point.y * vp.height / width - .5);
        int count = 0;
        for (int y = Math.max(0, cy - 3); y <= Math.min(vp.height - 1, cy + 3); y++)
            for (int x = Math.max(0, cx - 3); x <= Math.min(vp.width - 1, cx + 3); x++)
                if (colored(pixels, 4 * (y * vp.width + x)))
                    count++;
        return count;
    }

    private static void checkPoint(ByteBuffer pixels, Viewport vp, Vec2 point, boolean visible, String context) {
        check(visible ? near(pixels, vp, point) > 0 : count(pixels) == 0, context);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }
}
