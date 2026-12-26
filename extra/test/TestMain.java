package org.helioviewer.jhv;

import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;

// Runs the main method of a test and exits at once, instead of waiting for its event queue and timer threads to end.
public final class TestMain {

    public static void main(String[] arguments) throws Exception {
        try {
            Class.forName(arguments[0]).getMethod("main", String[].class)
                    .invoke(null, (Object) Arrays.copyOfRange(arguments, 1, arguments.length));
        } catch (InvocationTargetException e) {
            e.getCause().printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    private TestMain() {}
}
