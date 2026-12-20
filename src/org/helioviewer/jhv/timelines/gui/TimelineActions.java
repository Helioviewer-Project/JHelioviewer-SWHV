package org.helioviewer.jhv.timelines.gui;

import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;

import javax.swing.KeyStroke;

import org.helioviewer.jhv.app.state.Load;
import org.helioviewer.jhv.gui.Actions;
import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.io.ExtensionFileFilter;

@SuppressWarnings("serial")
public class TimelineActions {

    public static class NewLayer extends Actions.AbstractKeyAction {

        public NewLayer() {
            super("New Timeline…", KeyStroke.getKeyStroke(KeyEvent.VK_N, DesktopIntegration.menuShortcutMask | InputEvent.ALT_DOWN_MASK));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            TimelineDialog.getInstance().showDialog();
        }

    }

    public static class OpenLocalFile extends Actions.AbstractKeyAction {

        public OpenLocalFile() {
            super("Open Timeline…", KeyStroke.getKeyStroke(KeyEvent.VK_O, DesktopIntegration.menuShortcutMask | InputEvent.ALT_DOWN_MASK));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            for (File fileName : Actions.chooseFiles(ExtensionFileFilter.Timeline)) {
                if (fileName.isFile())
                    Load.request(fileName.toURI());
            }
        }

    }
}
