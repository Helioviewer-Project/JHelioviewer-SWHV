package org.helioviewer.jhv.opengl;

import java.util.Arrays;

import org.helioviewer.jhv.annotation.Annotations;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.display.MapMode;
import org.helioviewer.jhv.display.MapScale;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.MiniviewLayer;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.timelines.image.ImageSlice;

public final class GLRenderer {

    private static MapView screenView = createMapView(Sun.StartEarth);

    static MapView createMapView(Position viewpoint) {
        MapMode mode = Display.getMapMode();
        return MapView.create(Display.getCamera(), viewpoint, mode, Display.getGridType(), createScales(mode, Display.getViewports(), viewpoint));
    }

    public static void syncScreenView() {
        screenView = createMapView(screenView.viewpoint());
    }

    private static MapScale[] createScales(MapMode mode, Viewport[] viewports, Position viewpoint) {
        return switch (mode) {
            case Orthographic -> createConstantScales(viewports, MapScale.ortho);
            case HPC -> createHpcScales(viewports, viewpoint);
            case Latitudinal -> createConstantScales(viewports, MapScale.lati);
            case RadialWarp, RectWarp ->
                    createConstantScales(viewports, MapScale.boxCoxRadial(ImageLayers.getLargestRadialSize(viewpoint), Display.getWarpLambda()));
        };
    }

    private static MapScale[] createHpcScales(Viewport[] viewports, Position viewpoint) {
        MapScale[] scales = new MapScale[viewports.length];
        for (Viewport vp : viewports) {
            double halfHeight = 0.5 * ImageLayers.getHpcHeight(viewpoint, vp.aspect);
            scales[vp.idx] = MapScale.hpc(halfHeight * vp.aspect, halfHeight);
        }
        return scales;
    }

    private static MapScale[] createConstantScales(Viewport[] viewports, MapScale scale) {
        MapScale[] scales = new MapScale[viewports.length];
        Arrays.fill(scales, scale);
        return scales;
    }

    public static Position getDisplayedViewpoint() {
        return screenView.viewpoint();
    }

    public static MapView getMapView() {
        return screenView;
    }

    private static GLRenderTarget scene;

    static int sceneFramebuffer() {
        return scene == null ? 0 : scene.framebuffer;
    }

    public static boolean hasScene() {
        return scene != null;
    }

    private static void disposeScene() {
        GLRenderTarget current = scene;
        if (current != null) {
            scene = null;
            current.dispose();
        }
    }

    // Uploads set unpack state for their own rows; leave the defaults behind for other users of the context.
    private static void resetPixelStore() {
        GL.glPixelStorei(GL.UNPACK_ROW_LENGTH, 0);
        GL.glPixelStorei(GL.UNPACK_ALIGNMENT, 4);
    }

    // The state the scene relies on; other users of the context, such as a host UI, change it between scenes.
    private static void setSceneState() {
        GL.glDisable(GL.SCISSOR_TEST);
        GL.glColorMask(true, true, true, true);
        GL.glDepthMask(true);

        GL.glEnable(GL.BLEND);
        GL.glBlendFunc(GL.ONE, GL.ONE_MINUS_SRC_ALPHA);
        GL.glBlendEquation(GL.FUNC_ADD);

        GL.glEnable(GL.DEPTH_TEST);
        GL.glDepthFunc(GL.LEQUAL);

        GL.glEnable(GL.CULL_FACE);
        GL.glCullFace(GL.BACK);
    }

    public static void init() {
        setSceneState();
        GL.glClearColor(0, 0, 0, 0);
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);

        try {
            GLSLScreenShader.init();
            GLSLSphereShader.init();
            GLSLEclipseShader.init();
            GLSLImageShader.init();
            GLSLLineShader.init();
            GLSLMeshShader.init();
            GLSLPointShader.init();
            GLSLShapeShader.init();
            GLSLTextureShader.init();
            Annotations.init();
            ImageSlice.instance().initWedge();
        } catch (RuntimeException | Error e) {
            ImageSlice.instance().disposeWedge();
            Annotations.dispose();
            disposeShaders();
            throw e;
        }
        resetPixelStore();
    }

    public static void reshape(int glWidth, int glHeight) {
        Display.setGLSize(0, 0, glWidth, glHeight, (float) Display.pixelScale[1]);
        Display.reshapeAll();
        syncScreenView();
        MiniviewLayer miniview = Layers.getMiniviewLayer();
        if (miniview != null)
            miniview.reshapeViewport();
    }

    public static void display(Position viewpoint) {
        display(viewpoint, false);
    }

    public static void display(Position viewpoint, boolean retain) {
        if (retain) {
            int width = Math.max(1, Display.fullViewport.width);
            int height = Math.max(1, Display.fullViewport.height);
            if (scene == null || width != scene.width || height != scene.height) {
                disposeScene();
                scene = new GLRenderTarget(width, height, 0, true);
            }
            scene.bind();
        } else {
            disposeScene();
            GL.glBindFramebuffer(GL.FRAMEBUFFER, 0);
        }
        setSceneState();

        if (Display.whiteBackground)
            GL.glClearColor(1, 1, 1, 0);
        else
            GL.glClearColor(0, 0, 0, 0);
        GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);

        Layers.prerender();

        screenView = createMapView(viewpoint);
        renderScene(screenView);
        if (screenView.isOrthographic())
            renderMiniview();
        renderFullFloatScene();

        ExportMovie.renderedFrame();

        GL.glBindFramebuffer(GL.FRAMEBUFFER, 0);
        resetPixelStore();
    }

    // Blits the last scene to a rectangle of a framebuffer, GL coordinates; a scissor box clips it.
    public static void present(int framebuffer, int x, int y, int width, int height) {
        if (scene != null)
            scene.blit(framebuffer, x, y, width, height);
    }

    public static void dispose() {
        GLTimeline.dispose();
        disposeScene();
        Layers.dispose();
        Annotations.dispose();
        ImageSlice.instance().disposeWedge();
        ExportMovie.dispose();
        GLText.dispose();

        disposeShaders();
        BufferObject.releaseUploadBuffer();

        GLException.checkErrors("GLRenderer.dispose()");
    }

    private static void disposeShaders() {
        GLSLTextureShader.dispose();
        GLSLShapeShader.dispose();
        GLSLPointShader.dispose();
        GLSLMeshShader.dispose();
        GLSLLineShader.dispose();
        GLSLImageShader.dispose();
        GLSLEclipseShader.dispose();
        GLSLSphereShader.dispose();
        GLSLScreenShader.dispose();
    }

    static void renderScene(MapView sceneView) {
        boolean orthographic = sceneView.isOrthographic();
        for (Viewport vp : Display.getViewports()) {
            GL.glViewport(vp.x, vp.yGL, vp.width, vp.height);
            if (orthographic)
                Transform.ortho(vp.aspect, sceneView.cameraWidth(vp), sceneView.cameraTranslationX(), sceneView.cameraTranslationY(), sceneView.viewRotation());
            else
                Transform.ortho2D(vp.aspect, sceneView.cameraWidth(vp), sceneView.cameraTranslationX(), sceneView.cameraTranslationY());

            GLSLScreenShader.setView(sceneView, vp);

            if (orthographic) {
                GLSLSphereShader.render();
                Layers.render(sceneView, vp);
            } else
                Layers.renderScale(sceneView, vp);
            Annotations.render(sceneView, vp);
            ImageSlice.instance().renderWedge(sceneView, vp);
            Layers.renderFloat(sceneView, vp);
        }
    }

    private static final MapScale[] MINI_SCALES = {MapScale.ortho};

    private static void renderMiniview() {
        MiniviewLayer miniview = Layers.getMiniviewLayer();
        if (miniview == null || !miniview.isEnabled())
            return;

        Viewport vp = miniview.getViewport();
        MapView miniView = MapView.create(Display.getMiniCamera(), screenView.viewpoint(), MapMode.Orthographic, GridType.Viewpoint, MINI_SCALES);

        GL.glViewport(vp.x, vp.yGL, vp.width, vp.height);
        Transform.ortho2D(vp.aspect, miniView.cameraWidth(vp), miniView.cameraTranslationX(), miniView.cameraTranslationY());

        GLSLScreenShader.setView(miniView, vp);

        GL.glDisable(GL.DEPTH_TEST);
        miniview.renderBackground();
        Layers.forEachImageLayer(layer -> layer.render(miniView, vp));
        GL.glEnable(GL.DEPTH_TEST);
    }

    private static void renderFullFloatScene() {
        Viewport vp = Display.fullViewport;
        GL.glViewport(vp.x, vp.yGL, vp.width, vp.height);
        Layers.renderFullFloat(vp);
    }

    private GLRenderer() {}
}
