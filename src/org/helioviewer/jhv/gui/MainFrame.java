package org.helioviewer.jhv.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.annotation.Nullable;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.TransferHandler;

import org.helioviewer.jhv.app.AppInfo;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Message;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.component.MainContentPanel;
import org.helioviewer.jhv.gui.component.MenuBar;
import org.helioviewer.jhv.gui.component.MoviePanel;
import org.helioviewer.jhv.gui.component.StatusPanel;
import org.helioviewer.jhv.gui.component.ToolBar;
import org.helioviewer.jhv.gui.status.FramerateStatusPanel;
import org.helioviewer.jhv.gui.status.PositionStatusPanel;
import org.helioviewer.jhv.gui.status.ViewpointStatusPanel;
import org.helioviewer.jhv.input.InputController;
import org.helioviewer.jhv.layers.selector.LayersPanel;
import org.helioviewer.jhv.layers.swek.swing.SWEKSwingUI;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.opengl.AngleCanvas;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.opengl.angle.MacAngleBridge;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.gui.TimelinesGUI;

public final class MainFrame {

    @SuppressWarnings("serial")
    private static final class RenderStartupHost extends JPanel {
        private AngleCanvas canvas;
        private boolean surfaceVisible = true;

        RenderStartupHost() {
            super(new BorderLayout());
            JPanel placeholder = new JPanel();
            placeholder.setBackground(Color.BLACK);
            add(placeholder, BorderLayout.CENTER);
        }

        void attachCanvas(AngleCanvas _canvas) {
            canvas = _canvas;
            canvas.setHostVisible(surfaceVisible);
            removeAll();
            add(canvas, BorderLayout.CENTER);
            revalidate();
            repaint();
        }

        void setSurfaceVisible(boolean visible) {
            surfaceVisible = visible;
            if (canvas != null)
                canvas.setHostVisible(visible);
        }
    }

    private static JFrame mainFrame;

    private static final RenderStartupHost renderHost = new RenderStartupHost();
    private static AwtInputAdapter awtInputAdapter;
    private static MainContentPanel mainContentPanel;

    private static LayersPanel layersPanel;

    @Nullable
    private static TimelinesGUI timelinesGUI;

    public static JFrame prepare() {
        mainFrame = createFrame();

        Message.setHandler(new MessageHandler());

        layersPanel = new LayersPanel();

        awtInputAdapter = new AwtInputAdapter();

        mainContentPanel = new MainContentPanel(renderHost, MoviePanel.getInstance());
        JPanel centerPanel = new JPanel(new BorderLayout());

        centerPanel.add(layersPanel, BorderLayout.WEST);
        centerPanel.add(mainContentPanel, BorderLayout.CENTER);
        centerPanel.add(layersPanel.getInspector(), BorderLayout.EAST);

        ViewpointStatusPanel viewpointStatus = new ViewpointStatusPanel();
        FramerateStatusPanel framerateStatus = new FramerateStatusPanel();
        PositionStatusPanel positionStatus = new PositionStatusPanel();
        InputController.addListener(positionStatus);

        StatusPanel statusPanel = new StatusPanel(5, 5);
        statusPanel.addPlugin(framerateStatus, StatusPanel.Alignment.LEFT);
        statusPanel.addPlugin(positionStatus, StatusPanel.Alignment.RIGHT);
        statusPanel.addPlugin(viewpointStatus, StatusPanel.Alignment.RIGHT);

        ToolBar toolBar = new ToolBar(layersPanel, layersPanel.getInspector());

        mainFrame.setJMenuBar(new MenuBar(toolBar, statusPanel));

        JPanel toolBarPanel = new JPanel(new BorderLayout());
        toolBarPanel.add(toolBar, BorderLayout.CENTER);
        toolBarPanel.add(toolBar.getInspectorBar(), BorderLayout.LINE_END);

        mainFrame.getContentPane().add(toolBarPanel, BorderLayout.NORTH);
        mainFrame.getContentPane().add(centerPanel, BorderLayout.CENTER);
        mainFrame.getContentPane().add(statusPanel, BorderLayout.SOUTH);

        if (Timelines.isInstalled())
            timelinesGUI().install();
        SWEKSwingUI.install();

        Player.resetToMaster(); //! for nullImageLayer

        // Prewarm ANGLE off the EDT, then return here via attachAndRender() to attach the real render canvas.
        startAngleWarmup();
        return mainFrame;
    }

    private static void startAngleWarmup() {
        Task.submitBackground("angle-warmup", () -> {
            if (Platform.isMacOS())
                MacAngleBridge.prewarm();
            AngleRenderer.prewarm();
            return null;
        }, ignored -> EventQueue.invokeLater(MainFrame::attachAndRender), (context, error) -> {
            Log.warn("ANGLE warmup failed", error);
            EventQueue.invokeLater(MainFrame::attachAndRender);
        });
    }

    private static void attachAndRender() {
        if (renderHost.canvas != null) // impossible
            return;

        AngleCanvas canvas = new AngleCanvas();
        canvas.setMinimumSize(new Dimension(1, 1)); // allow resize
        canvas.addMouseListener(awtInputAdapter);
        canvas.addMouseMotionListener(awtInputAdapter);
        canvas.addMouseWheelListener(awtInputAdapter);
        canvas.addKeyListener(awtInputAdapter);
        canvas.addFocusListener(awtInputAdapter);
        renderHost.attachCanvas(canvas);
        // Replays the render requested while no handler existed, which creates the ANGLE surface at once.
        DisplayController.setRenderRequestHandler(canvas::requestRender);
    }

    private static JFrame createFrame() {
        JFrame frame = new JFrame(AppInfo.programName);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDrop() && TransferAccess.canImport(support.getTransferable());
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support))
                    return false;
                return TransferAccess.importTransferable(support.getTransferable());
            }
        });
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                Actions.ExitProgram exitAction = new Actions.ExitProgram();
                exitAction.actionPerformed(new ActionEvent(this, 0, ""));
            }
        });

        Dimension maxSize = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().getSize();
        Dimension minSize = new Dimension(800, 600);
        minSize.width = Math.min(minSize.width, maxSize.width);
        minSize.height = Math.min(minSize.height, maxSize.height);

        frame.setMinimumSize(minSize);

        int preferredWidth = readSizeEnv("JHV_PREFERRED_WIDTH", maxSize.width - 100);
        int preferredHeight = readSizeEnv("JHV_PREFERRED_HEIGHT", maxSize.height - 100);
        preferredWidth = Math.min(preferredWidth, maxSize.width);
        preferredHeight = Math.min(preferredHeight, maxSize.height);
        frame.setPreferredSize(new Dimension(preferredWidth, preferredHeight));

        frame.setIconImage(IconBank.getIcon(IconBank.JHVIcon.HVLOGO_SMALL).getImage());

        return frame;
    }

    private static int readSizeEnv(String name, int fallback) {
        String raw = System.getenv(name);
        if (raw == null || raw.isBlank())
            return fallback;

        try {
            int value = Integer.parseInt(raw.trim());
            if (value > 0)
                return value;
        } catch (NumberFormatException ignore) {}
        return fallback;
    }

    public static JFrame get() {
        return mainFrame;
    }

    public static Component getRenderComponent() {
        return renderHost.canvas != null ? renderHost.canvas : renderHost;
    }

    public static int getFramerate() {
        return renderHost.canvas != null ? renderHost.canvas.getFramerate() : 0;
    }

    public static void setRenderSurfaceVisible(boolean visible) {
        ExportMovie.setMainCanvasVisible(visible);
        renderHost.setSurfaceVisible(visible);
    }

    private static TimelinesGUI timelinesGUI() {
        if (timelinesGUI == null)
            timelinesGUI = new TimelinesGUI(layersPanel, mainContentPanel);
        return timelinesGUI;
    }

    public static void toggleTimelines() {
        if (Timelines.isInstalled()) {
            timelinesGUI().uninstall();
            Timelines.uninstall();
        } else {
            Timelines.install();
            timelinesGUI().install();
        }
    }

    static LayersPanel getLayersPanel() {
        return layersPanel;
    }

    private MainFrame() {}
}
