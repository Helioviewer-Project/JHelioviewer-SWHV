package org.helioviewer.jhv.gui.dialog;

import java.awt.event.ActionEvent;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JOptionPane;

import org.helioviewer.jhv.app.AppInfo;
import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.MainFrame;

import com.jidesoft.dialog.ButtonPanel;

@SuppressWarnings("serial")
public class NewVersionDialog extends TextDialog {

    private NewVersionDialog(String _text) {
        super("New Version Available", _text, false);
    }

    public static void check() {
        AppInfo.checkForUpdate(text -> new NewVersionDialog(text).showDialog(), text -> JOptionPane.showMessageDialog(MainFrame.get(), text));
    }

    @Override
    public ButtonPanel createButtonPanel() {
        ButtonPanel panel = super.createButtonPanel();

        AbstractAction download = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                DesktopIntegration.openURL(AppInfo.downloadURL);
                setVisible(false);
            }
        };
        setDefaultAction(download);

        JButton downBtn = new JButton(download);
        downBtn.setEnabled(DesktopIntegration.canBrowse);
        downBtn.setText("Download");
        setInitFocusedComponent(downBtn);

        panel.add(downBtn, ButtonPanel.AFFIRMATIVE_BUTTON);
        return panel;
    }

}
