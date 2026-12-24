package org.helioviewer.jhv.app.state;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.io.DataSources;

public class CommandLine {

    private static final String usageMessage = """
            The following command-line options are available:
            
            -load    file location
                   Load or request a supported file at program start. The option can be used multiple times.
            
            -request request file location
                   Load a request file and issue a request at program start. The option can be used multiple times.
            
            -state   state file
                   Load state file.""";

    private static final Set<String> uriSchemes = Set.of("jpip", "jpips", "http", "https", "file");

    private static String[] arguments;

    public static void setArguments(String[] args) {
        arguments = args;
        // append state if user set in GUI, command line takes precedence
        String propState = Settings.getProperty("startup.loadState");
        if (propState != null && !"false".equals(propState) && !"true".equals(propState)) {
            arguments = Arrays.copyOf(args, args.length + 2);
            arguments[args.length] = "-state";
            arguments[args.length + 1] = Path.of(propState).toUri().toString();
        }
    }

    public static void load() {
        List<URI> states = getURIOptionValues("-state");
        if (states.isEmpty()) {
            DataSources.loadSources(CommandLine::loadRequests);
            loadImages();
        } else { // restoring a state replaces all layers, so the others come after it
            DataSources.loadSources(() -> Load.state((success, message, output) -> {
                loadImages();
                loadRequests();
            }, states.getFirst()));
        }
    }

    private static void loadImages() {
        for (URI uri : getURIOptionValues("-load")) {
            Load.image(uri);
        }
    }

    // after DataSources is loaded; works only for default server
    private static void loadRequests() {
        for (URI uri : getURIOptionValues("-request")) {
            Load.request(uri);
        }
    }

    private static List<URI> getURIOptionValues(String param) {
        List<URI> uris = new ArrayList<>();
        for (String value : getOptionValues(param)) {
            try {
                URI uri = resolveLocation(value);
                if (uri != null)
                    uris.add(uri);
            } catch (Exception e) {
                Log.warn(e);
            }
        }
        return uris;
    }

    @Nullable
    private static URI resolveLocation(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            if (scheme != null && uriSchemes.contains(scheme.toLowerCase()))
                return uri;
        } catch (URISyntaxException ignored) {
            // The argument may still be a valid local path.
        }

        Path path = Path.of(value);
        if (Files.isReadable(path))
            return path.toUri();

        Log.warn("File not found: " + value);
        return null;
    }

    // Values of all occurrences of the option param.
    private static List<String> getOptionValues(String param) {
        List<String> values = new ArrayList<>();
        if (arguments == null)
            return values;

        for (int i = 0; i < arguments.length; i++) {
            if (!param.equals(arguments[i]))
                continue;

            if (i + 1 == arguments.length || arguments[i + 1].startsWith("-")) {
                Log.warn("Missing value for command line option: " + param);
                continue;
            }
            values.add(arguments[++i]);
        }
        return values;
    }

    public static String getUsageMessage() {
        return usageMessage;
    }

}
