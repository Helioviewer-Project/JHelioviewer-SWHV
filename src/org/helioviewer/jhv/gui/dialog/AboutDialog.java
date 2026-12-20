package org.helioviewer.jhv.gui.dialog;

import java.awt.BorderLayout;
import java.awt.Dimension;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;

import org.helioviewer.jhv.app.AppInfo;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.IconBank;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.HTMLPane;
import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.opengl.GL;

import com.jidesoft.dialog.ButtonPanel;

@SuppressWarnings("serial")
public final class AboutDialog extends BaseDialog implements HyperlinkListener {

    public AboutDialog() {
        super("About JHelioviewer", true);
        setResizable(false);
    }

    @Override
    public ButtonPanel createButtonPanel() {
        return new CloseButtonPanel(this);
    }

    @Override
    public JComponent createContentPanel() {
        HTMLPane pane = new HTMLPane();
        pane.setText(AppInfo.aboutContent());
        pane.addHyperlinkListener(this);
        pane.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
        return new JScrollPane(pane);
    }

    @Override
    public JComponent createBannerPanel() {
        HTMLPane pane = new HTMLPane();
        pane.setText(AppInfo.aboutBanner(UIGlobals.uiFont.getSize(), GL.version, GL.renderer));
        pane.addHyperlinkListener(this);
        pane.setOpaque(false);

        JLabel logo = new JLabel(IconBank.getIcon(IconBank.JHVIcon.HVLOGO_SMALL));
        logo.setMaximumSize(new Dimension(64, 64));

        JPanel banner = new JPanel(new BorderLayout());
        banner.add(logo, BorderLayout.LINE_START);
        banner.add(pane, BorderLayout.LINE_END);
        banner.setBorder(BorderFactory.createEmptyBorder(0, 35, 0, 35));
        return banner;
    }

    @Override
    public void hyperlinkUpdate(HyperlinkEvent e) {
        if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
            if (e.getURL() == null) {
                String res = e.getDescription();
                String name = res.substring(Math.max(0, res.lastIndexOf('/') + 1));
                try {
                    new TextDialog(name.substring(0, name.indexOf('.')), FileUtils.readResourceString(res), true).showDialog();
                } catch (Exception ex) {
                    Log.error(ex);
                }
            } else {
                DesktopIntegration.openURL(e.getURL().toString());
            }
        }
    }

}
