package org.helioviewer.jhv.app;

import java.io.BufferedReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.helioviewer.jhv.io.DataSources;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;

@SuppressWarnings("serial")
public class Settings {

    private static final Path userPath = Path.of(Directories.SETTINGS.getPath(), "user.properties");
    private static final Properties defaults = new Properties() {
        {
            setProperty("startup.sampHub", "true");
            setProperty("display.normalizeAIA", "true");
            setProperty("display.normalizeRadius", "false");
            setProperty("display.statusbar.visible", "true");
            setProperty("display.toolbar", "iconandtext");
            setProperty("display.toolbar.visible", "true");
            setProperty("display.timelines.visible", "true");
            setProperty("display.time", "Observer");
            setProperty("video.format", "H264");
            setProperty("dataSources.defaultServer", "IAS");
        }
    };
    private static final Properties settings = new Properties(defaults);

    public static void load() {
        if (Files.exists(userPath)) {
            try (BufferedReader reader = Files.newBufferedReader(userPath)) {
                settings.load(reader);
            } catch (Exception e) {
                Log.warn(e);
            }
        }

        if (getProperty("path.local") == null)
            setProperty("path.local", Directories.DOWNLOADS.getPath());
        if (getProperty("path.state") == null)
            setProperty("path.state", Directories.STATES.getPath());
        String server = getProperty("dataSources.defaultServer");
        if (DataSources.getServer(server) == null)
            setProperty("dataSources.defaultServer", "IAS");
    }

    public static void setProperty(String key, String val) {
        if (!val.equals(getProperty(key))) {
            settings.setProperty(key, val);
            try {
                FileUtils.writeAtomically(userPath, writer -> settings.store(writer, null));
            } catch (Exception e) {
                Log.warn(e);
            }
        }
    }

    public static String getProperty(String key) {
        return settings.getProperty(key);
    }

}
