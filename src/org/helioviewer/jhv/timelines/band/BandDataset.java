package org.helioviewer.jhv.timelines.band;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public record BandDataset(String title, List<BandType> bandTypes) {

    public BandDataset {
        bandTypes = List.copyOf(bandTypes);
    }

    // Splits each dataset's band types into their named groups and ungrouped entries in catalog order.
    public static void populateCatalog(BandDataset[] datasets, BiConsumer<String, BandDataset> onGrouped, Consumer<BandDataset> onUngrouped) {
        for (BandDataset dataset : datasets) {
            LinkedHashMap<String, List<BandType>> groupedTypes = new LinkedHashMap<>();
            List<BandType> ungroupedTypes = new ArrayList<>();
            for (BandType type : dataset.bandTypes()) {
                if (type.getGroups().isEmpty()) {
                    ungroupedTypes.add(type);
                } else {
                    for (String group : type.getGroups())
                        groupedTypes.computeIfAbsent(group, ignored -> new ArrayList<>()).add(type);
                }
            }
            groupedTypes.forEach((group, types) -> onGrouped.accept(group, new BandDataset(dataset.title(), types)));
            if (!ungroupedTypes.isEmpty())
                onUngrouped.accept(new BandDataset(dataset.title(), ungroupedTypes));
        }
    }

    @Override
    public String toString() {
        return title;
    }
}
