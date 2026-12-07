package org.helioviewer.jhv.metadata;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.io.XMLUtils;
import org.helioviewer.jhv.time.TimeUtils;

import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

// The XML header of a frame as the metadata dialogs show and export it.
public final class MetaDataXml {

    public record Entry(String name, String text, String comment) {}

    public record Parsed(List<Entry> fits, List<Entry> helioviewer) {}

    public static Parsed parse(String xml) throws Exception {
        Element root = XMLUtils.parse(xml).getDocumentElement();
        List<Entry> fits = new ArrayList<>();
        Node node = root.getElementsByTagName("fits").item(0);
        if (node != null)
            read(node, fits);
        List<Entry> helioviewer = new ArrayList<>();
        node = root.getElementsByTagName("helioviewer").item(0);
        if (node != null)
            read(node, helioviewer);
        return new Parsed(List.copyOf(fits), List.copyOf(helioviewer));
    }

    public static String exportFilename(FitsMetaData metadata) {
        return metadata.getDisplayName().replace(' ', '_') + "__" + TimeUtils.formatFilename(metadata.getViewpoint().time.milli) + ".fits.xml";
    }

    // Returns the path of the written file.
    public static String export(String filename, String xml) throws IOException {
        Path path = Path.of(Directories.EXPORTS.getPath(), filename);
        FileUtils.writeAtomically(path, writer -> writer.write(xml));
        return path.toString();
    }

    private static void read(Node node, List<Entry> entries) {
        String name = node.getNodeName();
        if (!"fits".equals(name) && !"helioviewer".equals(name)) {
            String text = text(node);
            String comment = comment(node);
            if ("COMMENT".equals(name) || "HISTORY".equals(name)) {
                text = comment;
                comment = "";
            }
            entries.add(new Entry(name, text, comment));
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
            if (child.getNodeType() == Node.ELEMENT_NODE)
                read(child, entries);
    }

    private static String comment(Node node) {
        NamedNodeMap attributes = node.getAttributes();
        Node comment = attributes == null ? null : attributes.getNamedItem("comment");
        return comment == null ? "" : comment.getNodeValue();
    }

    // The first text child; an element with only nested elements has none.
    private static String text(Node node) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
            if (child.getNodeType() == Node.TEXT_NODE)
                return child.getNodeValue();
        return "";
    }

}
