package org.helioviewer.jhv.gui.component;

import java.awt.Dimension;
import java.awt.event.ItemEvent;
import java.util.HashMap;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;

import org.helioviewer.jhv.image.lut.LUT;

@SuppressWarnings("serial")
public final class LUTComboBox extends JComboBox<String> {

    private final HashMap<String, LUT> customLuts = new HashMap<>();

    public LUTComboBox() {
        setModel(new DefaultComboBoxModel<>(LUT.names()));
        // A name cut in the closed box shows in full in the tooltip.
        setToolTipText((String) getSelectedItem());
        addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.SELECTED)
                setToolTipText((String) e.getItem());
        });
        com.jidesoft.swing.SearchableUtils.installSearchable(this);
    }

    // The row gives the closed box its width; the open list still widens to the longest name.
    @Override
    public Dimension getPreferredSize() {
        return new Dimension(0, super.getPreferredSize().height);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, super.getMinimumSize().height);
    }

    public LUT getLUT() {
        Object selected = getSelectedItem();
        if (selected == null)
            return LUT.gray();
        String name = selected.toString();
        LUT lut = customLuts.get(name);
        if (lut != null)
            return lut;
        lut = LUT.get(name);
        return lut == null ? LUT.gray() : lut;
    }

    public void selectLUT(LUT lut) {
        String name;
        if (lut == null) // e.g. RGB
            name = LUT.gray().name();
        else {
            name = lut.name();
            if (LUT.get(name) == null && customLuts.put(name, lut) == null) {
                addItem(name);
            }
        }
        if (!name.equals(getSelectedItem()))
            setSelectedItem(name);
    }

}
