package org.helioviewer.jhv.app;

import javax.annotation.Nullable;

public final class Commands {

    @FunctionalInterface
    public interface Completion {
        Completion NONE = (success, message, output) -> {};

        void finished(boolean success, String message, @Nullable String output);
    }

    private Commands() {}
}
