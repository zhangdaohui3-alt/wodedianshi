package com.wodedianshi.tv;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

/** Bounded, XXE-safe parser for the common MacCMS/TVBox type=0 XML VOD response. */
public final class CmsVodXmlParser {
    private static final int MAX_XML_BYTES = 2 * 1024 * 1024;

    private CmsVodXmlParser() {}

    /** Parses the provider's actual <class><ty id="...">name</ty></class> list. */
    public static List<CmsVodApiParser.Category> parseCategories(String xml) throws Exception {
        org.w3c.dom.Document document = parseDocument(xml);
        Element classElement = firstElement(document.getDocumentElement(), "class");
        if (classElement == null) return java.util.Collections.emptyList();
        NodeList types = classElement.getElementsByTagName("ty");
        ArrayList<CmsVodApiParser.Category> categories = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < types.getLength(); i++) {
            Node node = types.item(i);
            if (!(node instanceof Element)) continue;
            Element type = (Element) node;
            String id = attribute(type, "id");
            String name = text(type);
            if (id.isEmpty() || name.isEmpty() || !seen.add(id)) continue;
            categories.add(new CmsVodApiParser.Category(id, name));
        }
        return java.util.Collections.unmodifiableList(categories);
    }

    public static CmsVodApiParser.Page parse(String xml) throws Exception {
        if (xml == null || xml.trim().isEmpty()) return emptyPage();
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_XML_BYTES) throw new IllegalArgumentException("XML response exceeds 2 MiB");

        org.w3c.dom.Document document = parseDocument(xml);
        Element list = firstElement(document.getDocumentElement(), "list");
        if (list == null) return emptyPage();

        String declaredPageCount = attribute(list, "pagecount");
        String declaredLimit = attribute(list, "pagesize");
        String declaredTotal = attribute(list, "recordcount");
        int page = positiveInt(attribute(list, "page"), 1);
        int pageCount = positiveInt(declaredPageCount, 1);
        int limit = positiveInt(declaredLimit, 0);
        int total = positiveInt(declaredTotal, 0);
        boolean pageCountDeclared = !declaredPageCount.isEmpty()
                || (!declaredLimit.isEmpty() && !declaredTotal.isEmpty());
        ArrayList<CmsVodApiParser.Item> items = new ArrayList<>();
        NodeList videos = list.getElementsByTagName("video");
        for (int i = 0; i < videos.getLength(); i++) {
            Node node = videos.item(i);
            if (!(node instanceof Element)) continue;
            Element video = (Element) node;
            String id = childText(video, "id");
            String title = childText(video, "name");
            if (id.isEmpty() || title.isEmpty()) continue;

            List<String> flags = new ArrayList<>();
            List<String> playLines = new ArrayList<>();
            Element dl = firstElement(video, "dl");
            if (dl != null) {
                NodeList dds = dl.getElementsByTagName("dd");
                for (int j = 0; j < dds.getLength(); j++) {
                    Node ddNode = dds.item(j);
                    if (!(ddNode instanceof Element)) continue;
                    Element dd = (Element) ddNode;
                    String flag = attribute(dd, "flag");
                    String episodes = text(dd);
                    if (flag.isEmpty()) flag = "线路" + (j + 1);
                    flags.add(flag);
                    playLines.add(episodes);
                }
            }
            items.add(new CmsVodApiParser.Item(id, title,
                    childText(video, "pic"), childText(video, "year"),
                    childText(video, "note"), childText(video, "des"),
                    join(flags, "$$$"), join(playLines, "$$$"),
                    childText(video, "area"), childText(video, "lang"), childText(video, "type")));
        }
        return new CmsVodApiParser.Page(page, pageCount, limit, total, items,
                pageCountDeclared);
    }

    private static org.w3c.dom.Document parseDocument(String xml) throws Exception {
        if (xml == null || xml.trim().isEmpty()) {
            throw new IllegalArgumentException("empty XML response");
        }
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_XML_BYTES) throw new IllegalArgumentException("XML response exceeds 2 MiB");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        try {
            factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "");
            factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "");
        } catch (IllegalArgumentException unsupportedProperty) {
            // Mandatory DOCTYPE and external-entity features above remain enabled.
        }
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    private static CmsVodApiParser.Page emptyPage() {
        return new CmsVodApiParser.Page(1, 1, 0, 0, new ArrayList<>());
    }

    private static Element firstElement(Element parent, String tag) {
        if (parent == null) return null;
        NodeList nodes = parent.getElementsByTagName(tag);
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element) return (Element) node;
        }
        return null;
    }

    private static String childText(Element parent, String tag) {
        Element child = firstDirectChild(parent, tag);
        return child == null ? "" : text(child);
    }

    private static Element firstDirectChild(Element parent, String tag) {
        if (parent == null) return null;
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element && tag.equals(((Element) node).getTagName()))
                return (Element) node;
        }
        return null;
    }

    private static String text(Element element) {
        return element == null ? "" : element.getTextContent().trim();
    }

    private static String attribute(Element element, String name) {
        return element != null && element.hasAttribute(name)
                ? element.getAttribute(name).trim() : "";
    }

    private static int positiveInt(String value, int fallback) {
        try { return Math.max(0, Integer.parseInt(value)); }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String join(List<String> values, String delimiter) {
        StringBuilder out = new StringBuilder();
        for (String value : values) {
            if (out.length() > 0) out.append(delimiter);
            out.append(value == null ? "" : value);
        }
        return out.toString();
    }
}
