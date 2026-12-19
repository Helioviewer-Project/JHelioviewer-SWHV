package org.helioviewer.jhv.app;

public class Message {

    // Methods may be called from any thread; GUI implementations marshal to their UI thread.
    // fatalErr blocks until dismissed because Message.fatalErr exits immediately after.
    // uncaught decides whether to exit or continue.
    // confirm blocks and returns whether the user accepted (true in headless mode).
    public interface Handler {
        void err(String title, Object msg);

        void warn(String title, Object msg);

        void fatalErr(String msg);

        void uncaught(String report);

        void ready(String html);

        boolean confirm(String title, String msg, String yesLabel, String noLabel);
    }

    private static volatile Handler handler = new ConsoleHandler();

    public static void setHandler(Handler _handler) {
        handler = _handler;
    }

    public static void err(String title, Object msg) {
        handler.err(title, msg);
    }

    public static void warn(String title, Object msg) {
        handler.warn(title, msg);
    }

    public static void fatalErr(String msg) {
        handler.fatalErr(msg);
        System.exit(-1);
    }

    public static void uncaught(String report) {
        handler.uncaught(report);
    }

    public static void ready(String html) {
        handler.ready(html);
    }

    public static boolean confirm(String title, String msg, String yesLabel, String noLabel) {
        return handler.confirm(title, msg, yesLabel, noLabel);
    }

    public static String format(Object msg) {
        return msg == null || msg.toString().isEmpty() ? "No details available." : msg.toString();
    }

    private static final class ConsoleHandler implements Handler {
        @Override
        public void err(String title, Object msg) {
            System.err.println(title + ": " + format(msg));
        }

        @Override
        public void warn(String title, Object msg) {
            System.err.println(title + ": " + format(msg));
        }

        @Override
        public void fatalErr(String msg) {
            System.err.println("Fatal Error: " + format(msg));
        }

        @Override
        public void uncaught(String report) {
            System.err.println(report);
            System.exit(1);
        }

        @Override
        public void ready(String html) {
        }

        @Override
        public boolean confirm(String title, String msg, String yesLabel, String noLabel) {
            return true;
        }
    }

}
