package org.helioviewer.jhv.layers.filters;

import java.awt.Component;

import javax.annotation.Nullable;

record FilterRow(Component first, Component second, @Nullable Component third) implements FilterDetails {

    @Override
    public Component getFirst() {
        return first;
    }

    @Override
    public Component getSecond() {
        return second;
    }

    @Override
    @Nullable
    public Component getThird() {
        return third;
    }

}
