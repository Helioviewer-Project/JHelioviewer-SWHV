package org.helioviewer.jhv.metadata;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;
import org.helioviewer.jhv.io.XMLUtils;
import org.helioviewer.jhv.time.TimeUtils;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.google.common.escape.Escaper;
import com.google.common.xml.XmlEscapers;

import nom.tam.fits.Header;
import nom.tam.fits.HeaderCard;
import nom.tam.util.Cursor;

// A frame header shared by WCS lookup, metadata display and XML export.
public final class MetaDataXml {

    private static final Pattern BARE_AMPERSAND = Pattern.compile("&(?!(?:amp|lt|gt|quot|apos|#[0-9]+|#x[0-9a-fA-F]+);)");
    private static final Pattern DOLLAR_TAG = Pattern.compile(
            "<(?:!--.*?-->|!\\[CDATA\\[.*?]]>|\\?.*?\\?>|"
                    + "(/?)([A-Za-z0-9_.-]*\\$[A-Za-z0-9_.$-]*))", Pattern.DOTALL);

    public record Entry(String name, String text, String comment) {}

    public record Parsed(List<Entry> fits, List<Entry> helioviewer) {}

    // JP2 writers can emit IDL structure tags verbatim. Use the same card form as
    // standalone FITS, preserving the keyword and leaving literal XML content alone.
    public static String fromJp2(String header) {
        String xml = header.trim();
        if (xml.indexOf('&') >= 0)
            xml = BARE_AMPERSAND.matcher(xml).replaceAll("&amp;");
        if (xml.indexOf('$') < 0)
            return xml;
        return DOLLAR_TAG.matcher(xml).replaceAll(match -> switch (match.group(1)) {
            case null -> "$0"; // Comment, CDATA or processing instruction
            case "/" -> "</card";
            default -> "<card name=\"$2\"";
        });
    }

    private static final Pattern XML_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]*");
    private static final Escaper XML_CONTENT_ESCAPER = XmlEscapers.xmlContentEscaper();
    private static final Escaper XML_ATTRIBUTE_ESCAPER = XmlEscapers.xmlAttributeEscaper();

    public static String fromFits(Header header) {
        String nl = System.lineSeparator();
        StringBuilder builder = new StringBuilder("<meta>" + nl + "<fits>" + nl);
        Matcher xmlName = XML_NAME.matcher("");

        for (Cursor<String, HeaderCard> iter = header.iterator(); iter.hasNext(); ) {
            HeaderCard headerCard = iter.next();
            String key = headerCard.getKey().trim();
            if ("END".equals(key))
                continue;
            if (key.isEmpty())
                key = "COMMENT";

            // FITS keywords can start with digits and other characters forbidden in XML names.
            if (xmlName.reset(key).matches()) {
                builder.append('<').append(key);
            } else {
                builder.append("<card name=\"").append(XML_ATTRIBUTE_ESCAPER.escape(key)).append('"');
                key = "card";
            }
            String comment = headerCard.getComment();
            if (comment != null)
                builder.append(" comment=\"").append(XML_ATTRIBUTE_ESCAPER.escape(comment)).append('"');
            builder.append('>');
            String value = headerCard.getValue();
            if (value != null)
                builder.append(XML_CONTENT_ESCAPER.escape(value));
            builder.append("</").append(key).append('>').append(nl);
        }
        builder.append("</fits>").append(nl).append("</meta>");
        return builder.toString();
    }

    public static Parsed parse(String xml) throws Exception {
        Element root = XMLUtils.parse(xml).getDocumentElement();
        List<Entry> fits = new ArrayList<>();
        Element node = (Element) root.getElementsByTagName("fits").item(0);
        if (node != null)
            read(node, fits);
        List<Entry> helioviewer = new ArrayList<>();
        node = (Element) root.getElementsByTagName("helioviewer").item(0);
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

    static String lookupKeyword(Element element) {
        String key = keyword(element);
        if (key.indexOf('$') < 0)
            return key;
        // nom.tam prefixes long keywords with HIERARCH. Keep nested namespaces intact.
        String prefix = "HIERARCH.";
        if (key.startsWith(prefix) && key.indexOf('.', prefix.length()) < 0)
            key = key.substring(prefix.length());
        // Decode SolarSoft first, then JHV's older DATE$OBS spelling.
        return key.replace("_D$", "-").replace("_d$", "-").replace('$', '-');
    }

    private static String keyword(Element element) {
        String tag = element.getTagName();
        return "card".equals(tag) && element.hasAttribute("name") ? element.getAttribute("name") : tag;
    }

    private static void read(Element node, List<Entry> entries) {
        String name = keyword(node);
        if (!"fits".equals(name) && !"helioviewer".equals(name)) {
            String text = text(node);
            String comment = node.getAttribute("comment");
            if ("COMMENT".equals(name) || "HISTORY".equals(name)) {
                text = comment;
                comment = "";
            }
            entries.add(new Entry(name, text, comment));
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
            if (child instanceof Element element)
                read(element, entries);
    }

    // The first text child; an element with only nested elements has none.
    private static String text(Node node) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
            if (child.getNodeType() == Node.TEXT_NODE)
                return child.getNodeValue();
        return "";
    }

}
