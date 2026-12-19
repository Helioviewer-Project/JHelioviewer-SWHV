package org.helioviewer.jhv.app;

import java.io.InputStream;
import java.net.URI;
import java.util.Properties;
import java.util.function.Consumer;

import org.helioviewer.jhv.base.NaturalSort;
import org.helioviewer.jhv.io.NetClient;
import org.helioviewer.jhv.opengl.GL;
import org.helioviewer.jhv.thread.AppThread;
import org.helioviewer.jhv.thread.UiThread;

import com.google.common.html.HtmlEscapers;

import okio.BufferedSource;

public final class AppInfo {

    public static final String programName = "ESA JHelioviewer";
    public static final String downloadURL = "https://swhv.oma.be/download/";
    public static final String documentationURL = "https://swhv.oma.be/user_manual/";
    public static final String bugURL = "https://github.com/Helioviewer-Project/JHelioviewer-SWHV/issues";
    public static final String websiteURL = "https://www.jhelioviewer.org";
    public static final String changeLogURL = "https://github.com/Helioviewer-Project/JHelioviewer-SWHV/blob/master/changelog.md";
    public static final String emailAddress = "swhv@oma.be";
    public static String version = "2.-1.-1";
    public static String revision = "-1";
    public static String userAgent = "JHV/SWHV-";
    public static String versionDetail = "";

    public static void loadVersion() {
        try (InputStream is = AppInfo.class.getResourceAsStream("/version.properties")) {
            Properties p = new Properties();
            p.load(is);
            p.stringPropertyNames().forEach(key -> System.setProperty(key, p.getProperty(key)));
        } catch (Exception e) {
            Log.warn(e);
        }

        String v = System.getProperty("jhv.version");
        String r = System.getProperty("jhv.revision");
        version = v == null ? version : v;
        revision = r == null ? revision : r;

        userAgent += version + '.' + revision + " (" +
                System.getProperty("os.arch") + ' ' + System.getProperty("os.name") + ' ' + System.getProperty("os.version") + ") " +
                System.getProperty("java.vendor") + " JRE " + System.getProperty("java.version");
        versionDetail = String.format("%s %.1fGB %dCPU", userAgent, Runtime.getRuntime().maxMemory() / (1024 * 1024 * 1024.), Runtime.getRuntime().availableProcessors());
        Log.info(versionDetail);
    }

    // The consumers run on the UI thread (UiThread.post) with the message text.
    public static void checkForUpdate(Consumer<String> available, Consumer<String> upToDate) {
        AppThread.create(() -> {
            try (NetClient nc = NetClient.of(new URI(downloadURL + "VERSION")); BufferedSource source = nc.getSource()) {
                String latest = source.readUtf8Line();
                if (latest == null || latest.isEmpty())
                    throw new Exception("Update Checker: Empty version string");

                String runningVersion = version + '.' + revision;
                if (NaturalSort.comparator.compare(latest, runningVersion) > 0) {
                    Log.info("Found newer version " + latest);
                    UiThread.post(() -> available.accept("JHelioviewer " + latest + " is now available (you have " + runningVersion + ")."));
                } else {
                    UiThread.post(() -> upToDate.accept("You are running the latest JHelioviewer version (" + runningVersion + ')'));
                }
            } catch (Exception e) {
                Log.warn(e);
                Message.warn("Update check error", "While checking for a newer version got " + e.getMessage());
            }
        }, "JHV-CheckUpdate").start();
    }

    public static String interactionHelp() {
        String shortcut = "⌘ / Ctrl";
        return """
                <b>Image canvas</b>
                Click the canvas to give it keyboard focus.
                Drag to pan or rotate in the selected mode.
                Scroll to zoom. Enable <b>Separate Multiview Zoom</b> in the <b>View</b> menu to zoom the view under the pointer.
                <b>Double-click</b> — reset the view. <b>Right-click</b> — copy the displayed time and cursor coordinates.
                <b>Shift + drag</b> (or <b>Shift + click</b> for Cross) — draw an annotation with the selected annotation tool.
                <b>Shift + N / P</b> — select the next / previous annotation.
                <b>Shift + Delete / Backspace</b> — delete the selected annotation.
                <b>Hold X, Y, or Z</b> — choose the axis in Rotate Axis mode. Release to restore the default (normally Y).

                <b>Movie playback and recording</b>
                <b>%1$s + P</b> plays or pauses the movie. <b>%1$s + R</b> starts or stops recording.
                With the movie slider focused: <b>Space</b> — play/pause; <b>Left / Right</b> — previous / next frame.
                <b>Scroll over the movie slider</b> — step through frames.
                On the slider: <b>⌥ / Alt + drag</b> — trim the nearest range boundary; <b>%1$s + drag</b> — move the playback range.

                <b>Sidebar, layers, and Inspector</b>
                Toggle the <b>Sidebar</b> and <b>Inspector</b> panes from the toolbar or the <b>View</b> menu.
                In the layer list: <b>%1$s + C</b> — copy the selected layer's time.
                <b>Hover an image row and click the clock below its visibility checkbox</b> — set it as the master layer.
                <b>Double-click an image layer's name or time</b> — change its dataset. Drag image layer rows to reorder them.
                Use the <b>Inspector</b> header to toggle visibility or open image metadata.
                When a section has multiple layers, click the Inspector title to switch layers.

                <b>Adjustment controls</b>
                <b>Scroll over a slider, angle knob, or numeric spinner</b> — adjust its value.
                <b>Double-click an adjustment slider or angle knob</b> — reset it. Drag between a range slider's handles to move both together.

                <b>Timelines</b>
                In the <b>View</b> menu, choose <b>Show Timelines</b> or <b>Hide Timelines</b>.
                See <b>Help → Timeline Interaction</b> for graph, axis, TimeHeight, and overview controls.

                <b>Dataset selection</b>
                <b>%1$s + click</b> — add or remove individual selections.
                <b>Shift + click</b> — select a range. Change Dataset accepts only one dataset.

                <b>Type to search</b>
                Focus a dataset tree or list, the colormap drop-down, or the FITS metadata table, then type.
                Search ignores case and matches the beginning of a name. Use <b>*text</b> to find text anywhere; <b>?</b> matches one character.
                Image and timeline dataset trees also search collapsed branches.

                <b>While the search popup is open</b>
                <b>Up / Down</b> — previous / next match. <b>Home / End</b> — first / last match.
                <b>Backspace</b> — edit the search. <b>Esc</b> — close the search popup.
                Where multiple selection is allowed:
                <b>%1$s + Up / Down</b> — add the previous / next match to the selection.
                <b>%1$s + A</b> — select all matches for the current search.
                """.formatted(shortcut);
    }

    public static String timelineHelp() {
        return """
                <b>Plot and movie time</b>
                <b>Click an empty part of the plot</b> — seek the movie to that time.
                <b>Drag the vertical movie-time marker</b> — scrub through movie frames.
                <b>Drag elsewhere</b> — pan time horizontally and value scales vertically.
                Click an interactive event or feature to activate it instead of seeking the movie.

                <b>TimeHeight speed tracks</b>
                With <b>Image Slice</b> enabled in <b>TimeHeight</b> mode:
                <b>Hold Shift and click successive points</b> — draw a speed track (segments show plane-of-sky speed); release <b>Shift</b> to finish.
                <b>⌥ / Alt + click a point</b> — delete it (or click <b>Clear points</b> in the Inspector to remove all tracks).

                <b>Wheel or trackpad scrolling over the plot</b>
                <b>Scroll</b> — zoom time around the pointer.
                <b>Shift + scroll</b> — pan time.
                <b>⌥ / Alt + scroll</b> — zoom values only.
                <b>Ctrl + scroll</b> — zoom time and values together.
                Over the time-axis labels, scrolling zooms time even with modifiers held.
                Over a value-axis label area, scrolling zooms that value axis without a modifier.

                <b>Which value scales are affected?</b>
                In overlaid mode, vertical dragging or value zooming over the plot affects all value axes. Start over a value-axis label area to target that axis.
                In stacked mode, value adjustments affect only the plot under the pointer (or where the drag started). Time is shared by all plots.
                <b>Double-click</b> in an overlaid plot to fit value scales to the visible data; double-click a value-axis label area to restore its default scale.
                In stacked mode, double-click a plot or its value axis to restore that plot's default scale.

                <b>Overview strip and plot size</b>
                The highlighted interval below the plot is the time range shown.
                <b>Drag the highlighted interval</b> — move the range without changing its duration.
                <b>Left-click</b> — center the range on the clicked time.
                <b>Right-click left / right of the range center</b> — shift the range to later / earlier times.
                Use the buttons beside the overview strip to <b>Hide / Show plot</b> or <b>Maximize / Restore plot</b>.
                Drag the divider above the plot to resize it when the plot is restored.

                <b>Timeline controls and layers</b>
                In the <b>View</b> menu, choose <b>Show Timelines</b> or <b>Hide Timelines</b>.
                Use <b>Zoom</b> to choose a preset duration, <b>Movie interval</b>, or <b>Maximum interval</b>.
                <b>Movie interval</b> follows the movie's time range while <b>Lock movie</b> is off.
                Pan or zoom the time axis to switch to a custom range.
                <b>Lock movie</b> — synchronize the image movie's time range with timeline range changes.
                <b>Stack</b> — give each layer its own plot and value scale; scroll the panel when plots do not fit.
                Select a layer to show its options in the <b>Inspector</b>. Use the Inspector title to switch between timeline layers.
                Use a row's visibility checkbox to show or hide the layer. Click its remove icon when available.
                For datasets with level colors, click the color swatch to switch between multicolor and single-color rendering.
                """;
    }

    public static String aboutContent() {
        return "<center>This software was built using several components including:</center><ul>" +
                "<li><a href=\"https://www.openjpeg.org/\">OpenJPEG</a> JPEG 2000 decoder.</li>" +
                "<li><a href=\"https://www.lwjgl.org\">LWJGL</a> Java 3D graphics libraries and <a href=\"https://chromium.googlesource.com/angle/angle\">ANGLE</a> cross-platform GLES translation layer.</li>" +
                "<li><a href=\"https://github.com/JOML-CI/JOML\">JOML</a>, a Java math library for GL rendering calculations.</li>" +
                "<li><a href=\"https://naif.jpl.nasa.gov/naif/\">SPICE</a>, the observation geometry system for space science missions.</li>" +
                "<li><a href=\"https://ffmpeg.org\">FFmpeg</a>, the leading multimedia framework.</li>" +
                "<li><a href=\"https://github.com/square/okio\">Okio</a> and <a href=\"https://github.com/square/okhttp\">OkHttp</a> libraries by Square, Inc.</li>" +
                "<li><a href=\"https://github.com/google/guava\">Guava</a>, Google core libraries for Java.</li>" +
                "<li><a href=\"https://github.com/ben-manes/caffeine\">Caffeine</a> and <a href=\"https://www.ehcache.org\">Ehcache</a> caching libraries.</li>" +
                "<li><a href=\"https://www.ocpsoft.org/prettytime/nlp\">PrettyTime NLP</a>, a human time parsing library.</li>" +
                "<li><a href=\"https://github.com/jidesoft/jide-oss\">JIDE Common Layer</a>, © 2002-2017, JIDE Software, Inc.</li>" +
                "<li><a href=\"https://github.com/JFormDesigner/FlatLaf\">FlatLaf</a>, a modern cross-platform Look and Feel for Java Swing.</li>" +
                "<li>JSAMP, JCDF and STIL packages by <a href=\"https://www.star.bristol.ac.uk/~mbt/\">Mark Taylor</a>.</li>" +
                "<li><a href=\"https://nom-tam-fits.github.io/nom-tam-fits\">FITS</a> in Java public domain library.</li>" +
                "<li><a href=\"https://tika.apache.org\">Apache Tika</a>, a content analysis toolkit.</li>" +
                "<li><a href=\"https://github.com/xerial/sqlite-jdbc\">Xerial</a> SQLite JDBC driver.</li>" +
                "<li><a href=\"https://www.ej-technologies.com/products/install4j/overview.html\">install4j</a>, the multi-platform installer builder.</li></ul>" +
                "<center>Third-party licenses and notices can be found inside <code>JHelioviewer.jar</code> and in the source tree.</center>";
    }

    public static String aboutBanner(int fontSize) {
        int delta = 3;
        String graphicsInfo = HtmlEscapers.htmlEscaper().escape(GL.version) + "<br/>"
                + HtmlEscapers.htmlEscaper().escape(GL.renderer);
        return "<center><b><span style='font-size:" + (fontSize + delta) + "pt'>" +
                "<a href='https://www.jhelioviewer.org'>" + programName + "</a></span><br/>" +
                "Version " + version + '.' + revision + "</b><br/>" +
                "<span style='font-size:" + (fontSize - delta) + "pt'>" + versionDetail + "<br/>" + graphicsInfo + "</span><br/><br/>" +
                "© 2026 <a href='https://www.jhelioviewer.org/about.html'>ESA JHelioviewer Team</a><br/>" +
                "Part of the ESA/NASA Helioviewer Project<br/>" +
                "Enhanced at ROB/SIDC (ESA Contract No. 4000107325/12/NL/AK)<br/><br/>" +
                "JHelioviewer is released under the<br/>" +
                "<a href='/licenses/JHelioviewer.txt'>Mozilla Public License Version 2.0</a><br/>" +
                "and its use is governed by the<br/>" +
                "<a href='/licenses/EULA.txt'>End-User License Agreement</a><br/><br/>" +
                "Contact: <a href='mailto:Daniel.Mueller@esa.int'>Daniel.Mueller@esa.int</a>";
    }

    private AppInfo() {}
}
