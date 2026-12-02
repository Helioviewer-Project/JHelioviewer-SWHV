package org.helioviewer.jhv.layers.filters;

import java.awt.Component;

import javax.annotation.Nullable;

public interface FilterDetails {

    Component getFirst();

    Component getSecond();

    @Nullable
    Component getThird();

}
