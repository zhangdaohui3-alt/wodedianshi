package com.wodedianshi.tv.epg;

import com.wodedianshi.tv.EpgProgrammePolicy;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Bounded, provider-neutral XMLTV importer.
 *
 * XMLTV channel IDs must be mapped explicitly to the app's canonical channel
 * IDs. XMLTV episode metadata is deliberately NOT treated as a replay-provider
 * programme ID: catch-up IDs are provider-specific and belong to replay adapters.
 */
public final class XmlTvIngestionParser {
    public static final int DEFAULT_MAX_INPUT_BYTES = 32 * 1024 * 1024;
    public static final int DEFAULT_MAX_PROGRAMMES = 100_000;
    public static final int DEFAULT_MAX_TEXT_CHARS = 4_096;
    public static final int DEFAULT_MAX_CHANNEL_ID_CHARS = 256;

    private static final Pattern TIMESTAMP =
            Pattern.compile("^(\\d{14})(?:\\s+([+-]\\d{4}))?$");

    private final int maxInputBytes;
    private final int maxProgrammes;
    private final int maxTextChars;

    public XmlTvIngestionParser() {
        this(DEFAULT_MAX_INPUT_BYTES, DEFAULT_MAX_PROGRAMMES, DEFAULT_MAX_TEXT_CHARS);
    }

    public XmlTvIngestionParser(int maxInputBytes, int maxProgrammes, int maxTextChars) {
        if (maxInputBytes <= 0 || maxProgrammes <= 0 || maxTextChars <= 0) {
            throw new IllegalArgumentException("XMLTV parser limits must be positive");
        }
        this.maxInputBytes = maxInputBytes;
        this.maxProgrammes = maxProgrammes;
        this.maxTextChars = maxTextChars;
    }

    public ParseResult parse(InputStream input, Map<String, String> channelMapping)
            throws IOException, SAXException {
        if (input == null) throw new IllegalArgumentException("input is required");
        Map<String, String> mapping = sanitizeMapping(channelMapping);
        Handler handler = new Handler(mapping, maxProgrammes, maxTextChars);

        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);

            XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setFeature("http://xml.org/sax/features/external-general-entities", false);
            reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            reader.setEntityResolver((publicId, systemId) -> {
                throw new SAXException("External XML entities are not allowed");
            });
            reader.setContentHandler(handler);
            reader.parse(new org.xml.sax.InputSource(new BoundedInputStream(input, maxInputBytes)));
            return handler.result();
        } catch (javax.xml.parsers.ParserConfigurationException e) {
            throw new SAXException("Secure XML parser configuration is unavailable", e);
        }
    }

    private static Map<String, String> sanitizeMapping(Map<String, String> source) {
        if (source == null || source.isEmpty()) return Collections.emptyMap();
        Map<String, String> clean = new HashMap<String, String>();
        for (Map.Entry<String, String> entry : source.entrySet()) {
            String xmlId = trim(entry.getKey());
            String channelId = trim(entry.getValue());
            if (!xmlId.isEmpty() && xmlId.length() <= DEFAULT_MAX_CHANNEL_ID_CHARS
                    && !channelId.isEmpty() && channelId.length() <= DEFAULT_MAX_CHANNEL_ID_CHARS) {
                clean.put(xmlId, channelId);
            }
        }
        return clean;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static long parseTimestamp(String value) {
        Matcher matcher = TIMESTAMP.matcher(trim(value));
        if (!matcher.matches()) return -1L;
        String pattern = matcher.group(2) == null ? "yyyyMMddHHmmss" : "yyyyMMddHHmmss Z";
        String input = matcher.group(2) == null ? matcher.group(1)
                : matcher.group(1) + " " + matcher.group(2);
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
        format.setLenient(false);
        format.setTimeZone(TimeZone.getTimeZone(matcher.group(2) == null ? "Asia/Shanghai" : "UTC"));
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(input, position);
        return parsed != null && position.getIndex() == input.length()
                ? parsed.getTime() : -1L;
    }

    public static final class ParseResult {
        public final List<EpgProgrammePolicy.Programme> programmes;
        public final int unmappedProgrammeCount;
        public final int invalidProgrammeCount;
        public final Map<String, List<String>> channelDisplayNames;

        private ParseResult(List<EpgProgrammePolicy.Programme> programmes,
                int unmappedProgrammeCount, int invalidProgrammeCount,
                Map<String, List<String>> channelDisplayNames) {
            this.programmes = Collections.unmodifiableList(
                    new ArrayList<EpgProgrammePolicy.Programme>(programmes));
            this.unmappedProgrammeCount = unmappedProgrammeCount;
            this.invalidProgrammeCount = invalidProgrammeCount;
            Map<String, List<String>> names = new HashMap<String, List<String>>();
            for (Map.Entry<String, List<String>> entry : channelDisplayNames.entrySet()) {
                names.put(entry.getKey(), Collections.unmodifiableList(
                        new ArrayList<String>(entry.getValue())));
            }
            this.channelDisplayNames = Collections.unmodifiableMap(names);
        }
    }

    private static final class Handler extends DefaultHandler {
        private final Map<String, String> mapping;
        private final int maxProgrammes;
        private final int maxTextChars;
        private final List<EpgProgrammePolicy.Programme> programmes =
                new ArrayList<EpgProgrammePolicy.Programme>();
        private final Map<String, List<String>> channelDisplayNames =
                new HashMap<String, List<String>>();
        private ChannelBuilder channel;
        private int seenChannels;
        private int seenProgrammes;
        private int unmapped;
        private int invalid;
        private ProgrammeBuilder current;
        private String activeField;

        Handler(Map<String, String> mapping, int maxProgrammes, int maxTextChars) {
            this.mapping = mapping;
            this.maxProgrammes = maxProgrammes;
            this.maxTextChars = maxTextChars;
        }

        @Override public void startElement(String uri, String localName, String qName,
                Attributes attributes) throws SAXException {
            if ("channel".equals(qName)) {
                if (++seenChannels > 10000) throw new SAXException("XMLTV channel limit exceeded");
                String id = trim(attributes.getValue("id"));
                channel = id.isEmpty() || id.length() > DEFAULT_MAX_CHANNEL_ID_CHARS
                        ? null : new ChannelBuilder(id);
                activeField = null;
            } else if (channel != null && "display-name".equals(qName)) {
                activeField = "display-name";
            } else if ("programme".equals(qName)) {
                if (++seenProgrammes > maxProgrammes) {
                    throw new SAXException("XMLTV programme limit exceeded");
                }
                current = new ProgrammeBuilder(
                        trim(attributes.getValue("channel")),
                        trim(attributes.getValue("start")),
                        trim(attributes.getValue("stop")));
                activeField = null;
            } else if (current != null && ("title".equals(qName) || "desc".equals(qName))) {
                if (activeField == null || ("desc".equals(qName) && current.description.length() == 0)) {
                    activeField = qName;
                }
            }
        }

        @Override public void characters(char[] chars, int start, int length) throws SAXException {
            if (length <= 0 || activeField == null) return;
            if (channel != null && "display-name".equals(activeField)) {
                if (channel.displayName.length() + length > maxTextChars) throw new SAXException("XMLTV channel name limit exceeded");
                channel.displayName.append(chars, start, length);
                return;
            }
            if (current == null) return;
            StringBuilder target = "title".equals(activeField) ? current.title : current.description;
            if (target.length() + length > maxTextChars) {
                throw new SAXException("XMLTV text field limit exceeded");
            }
            target.append(chars, start, length);
        }

        @Override public void endElement(String uri, String localName, String qName) {
            if ("display-name".equals(qName) && channel != null) {
                String name = trim(channel.displayName.toString());
                if (!name.isEmpty()) {
                    List<String> names = channelDisplayNames.get(channel.xmlId);
                    if (names == null) { names = new ArrayList<String>(); channelDisplayNames.put(channel.xmlId, names); }
                    if (!names.contains(name)) names.add(name);
                }
                channel.displayName.setLength(0);
                activeField = null;
            } else if ("channel".equals(qName) && channel != null) {
                channel = null;
                activeField = null;
            } else if ("title".equals(qName) || "desc".equals(qName)) {
                activeField = null;
            } else if ("programme".equals(qName) && current != null) {
                String channelId = mapping.get(current.xmlChannelId);
                if (channelId == null) {
                    unmapped++;
                } else {
                    long start = parseTimestamp(current.start);
                    long end = parseTimestamp(current.stop);
                    String title = trim(current.title.toString());
                    if (start <= 0L || end <= start || title.isEmpty()) {
                        invalid++;
                    } else {
                        // No XMLTV field is promoted to a catch-up provider ID.
                        programmes.add(new EpgProgrammePolicy.Programme(
                                channelId, title, start, end,
                                trim(current.description.toString()), ""));
                    }
                }
                current = null;
                activeField = null;
            }
        }

        ParseResult result() {
            return new ParseResult(programmes, unmapped, invalid, channelDisplayNames);
        }
    }

    private static final class ChannelBuilder {
        final String xmlId;
        final StringBuilder displayName = new StringBuilder();
        ChannelBuilder(String xmlId) { this.xmlId = xmlId; }
    }

    private static final class ProgrammeBuilder {
        final String xmlChannelId;
        final String start;
        final String stop;
        final StringBuilder title = new StringBuilder();
        final StringBuilder description = new StringBuilder();

        ProgrammeBuilder(String xmlChannelId, String start, String stop) {
            this.xmlChannelId = xmlChannelId;
            this.start = start;
            this.stop = stop;
        }
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private final int limit;
        private int count;

        BoundedInputStream(InputStream input, int limit) {
            super(input);
            this.limit = limit;
        }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value >= 0 && ++count > limit) throw new IOException("XMLTV input byte limit exceeded");
            return value;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int value = super.read(buffer, offset, Math.min(length, limit - count + 1));
            if (value > 0) {
                count += value;
                if (count > limit) throw new IOException("XMLTV input byte limit exceeded");
            }
            return value;
        }
    }
}
