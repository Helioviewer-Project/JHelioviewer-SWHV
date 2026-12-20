package org.helioviewer.jhv.app;

import javax.annotation.Nullable;

@FunctionalInterface
public interface Completion {

    Completion NONE = (success, message, output) -> {};

    void finished(boolean success, String message, @Nullable String output);

}
