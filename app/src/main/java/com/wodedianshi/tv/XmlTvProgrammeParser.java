package com.wodedianshi.tv;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.FilterInputStream;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;

/**
 * Bounded, provider-neutral XMLTV programme ingestion.
 *
 * The caller supplies an explicit XMLTV-channel-ID -> stable application
 * channel-ID map. Unmapped channels are reported, never guessed from display
 * names. Timestamps without an explicit offset use the caller-supplied
 * fallback timezone, never the device's implicit local timezone.
 */
public final class XmlTvProgrammeParser {
    public static final int DEFAULT_MAX_PROGRAMMES = 100000;
    public static final long DEFAULT_MAX_INPUT_BYTES = 64L * 1024L * 1024L;
    public static final int MAX_TITLE_CHARS = 4096;
    public static final int MAX_DESCRIPTION_CHARS = 16384;

    public static final class ParseResult {
        public final List<EpgProgrammePolicy.Programme> programmes;
        public final int rawProgrammeCount;
        public final int malformedProgrammeCount;
        public final int unmappedProgrammeCount;
        public final int deduplicatedProgrammeCount;

        private ParseResult(List<EpgProgrammePolicy.Programme> programmes,
                int rawCount, int malformedCount, int unmappedCount) {
            this.programmes = Collections.unmodifiableList(
                    new ArrayList<>(programmes));
            this.rawProgrammeCount = rawCount;
            this.malformedProgrammeCount = malformedCount;
            this.unmappedProgrammeCount = unmappedCount;
            this.deduplicatedProgrammeCount = Math.max(0,
                    rawCount - malformedCount - unmappedCount - programmes.size());
        }
    }

    private final Map<String, String> channelIdentityMap;
    private final TimeZone fallbackTimeZone;
    private final int maxProgrammes;

    public XmlTvProgrammeParser(Map<String, String> channelIdentityMap,
            TimeZone fallbackTimeZone) {
        this(channelIdentityMap, fallbackTimeZone, DEFAULT_MAX_PROGRAMMES);
    }

    public XmlTvProgrammeParser(Map<String, String> channelIdentityMap,
            TimeZone fallbackTimeZone, int maxProgrammes) {
        if (maxProgrammes < 1) throw new IllegalArgumentException("maxProgrammes must be positive");
        Map<String, String> copy = new HashMap<>();
        if (channelIdentityMap != null) {
            for (Map.Entry<String, String> entry : channelIdentityMap.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String sourceId = entry.getKey().trim();
                String stableId = entry.getValue().trim();
                if (!sourceId.isEmpty() && !stableId.isEmpty()) copy.put(sourceId, stableId);
            }
        }
        this.channelIdentityMap = Collections.unmodifiableMap(copy);
        this.fallbackTimeZone = fallbackTimeZone == null
                ? TimeZone.getTimeZone("UTC") : (TimeZone) fallbackTimeZone.clone();
        this.maxProgrammes = maxProgrammes;
    }

    /** The caller retains ownership of the supplied stream. */
    public ParseResult parse(InputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("input is required");
        Handler handler = new Handler();
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            // Fail closed if the runtime cannot disable DTD/entity expansion.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);

            org.xml.sax.XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setFeature("http://xml.org/sax/features/external-general-entities", false);
            reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            reader.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            reader.setEntityResolver((publicId, systemId) -> {
                throw new SAXException("External XML entities are not allowed");
            });
            reader.setContentHandler(handler);
            reader.parse(new InputSource(new BoundedInputStream(input, DEFAULT_MAX_INPUT_BYTES)));
            List<EpgProgrammePolicy.Programme> normalized =
                    EpgProgrammePolicy.normalizeAndMerge(handler.programmes);
            return new ParseResult(normalized, handler.rawCount,
                    handler.malformedCount, handler.unmappedCount);
        } catch (Exception error) {
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("Unsafe or invalid XMLTV document", error);
        }
    }

    private final class Handler extends DefaultHandler {
        final List<EpgProgrammePolicy.Programme> programmes = new ArrayList<>();
        int rawCount;
        int malformedCount;
        int unmappedCount;
        ProgrammeBuilder current;
        String activeField;
        StringBuilder text;

        @Override public void startElement(String uri, String localName,
                String qName, Attributes attributes) throws SAXException {
            String name = localName == null || localName.isEmpty() ? qName : localName;
            if ("programme".equals(name)) {
                rawCount++;
                if (rawCount > maxProgrammes) {
                    throw new SAXException("XMLTV programme limit exceeded");
                }
                current = new ProgrammeBuilder(
                        attributes.getValue("channel"),
                        attributes.getValue("start"),
                        attributes.getValue("stop"));
            } else if (current != null && ("title".equals(name) || "desc".equals(name))) {
                activeField = name;
                text = new StringBuilder();
            }
        }

        @Override public void characters(char[] chars, int start, int length) throws SAXException {
            if (current != null && text != null && length > 0) {
                int limit = "title".equals(activeField) ? MAX_TITLE_CHARS : MAX_DESCRIPTION_CHARS;
                if ((long) text.length() + length > limit) {
                    throw new SAXException("XMLTV " + activeField + " length limit exceeded");
                }
                text.append(chars, start, length);
            }
        }

        @Override public void endElement(String uri, String localName, String qName) {
            String name = localName == null || localName.isEmpty() ? qName : localName;
            if (current != null && activeField != null && activeField.equals(name)) {
                String value = text == null ? "" : text.toString().trim();
                if ("title".equals(name) && current.title.isEmpty()) current.title = value;
                if ("desc".equals(name) && value.length() > current.description.length()) {
                    current.description = value;
                }
                activeField = null;
                text = null;
            } else if ("programme".equals(name) && current != null) {
                appendCurrent();
                current = null;
                activeField = null;
                text = null;
            }
        }

        private void appendCurrent() {
            String stableChannelId = current.sourceChannelId == null ? null
                    : channelIdentityMap.get(current.sourceChannelId.trim());
            if (stableChannelId == null) {
                unmappedCount++;
                return;
            }
            Long start = parseXmlTvTime(current.start, fallbackTimeZone);
            Long end = parseXmlTvTime(current.stop, fallbackTimeZone);
            if (current.title == null || current.title.trim().isEmpty()
                    || start == null || end == null || end <= start) {
                malformedCount++;
                return;
            }
            programmes.add(new EpgProgrammePolicy.Programme(stableChannelId,
                    current.title, start, end, current.description, ""));
        }

    }


    /** Counts bytes without closing or taking ownership of the caller's stream. */
    private static final class BoundedInputStream extends FilterInputStream {
        private final long maxBytes;
        private long bytesRead;

        BoundedInputStream(InputStream input, long maxBytes) {
            super(input);
            this.maxBytes = maxBytes;
        }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value >= 0) count(1);
            return value;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            long remaining = maxBytes - bytesRead;
            if (remaining < 0) throw new IOException("XMLTV input byte limit exceeded");
            int allowed = (int) Math.min((long) length, remaining + 1L);
            int count = super.read(buffer, offset, allowed);
            if (count > 0) count(count);
            return count;
        }

        private void count(int amount) throws IOException {
            bytesRead += amount;
            if (bytesRead > maxBytes) throw new IOException("XMLTV input byte limit exceeded");
        }
    }

    private static final class ProgrammeBuilder {
        final String sourceChannelId;
        final String start;
        final String stop;
        String title = "";
        String description = "";

        ProgrammeBuilder(String channel, String start, String stop) {
            this.sourceChannelId = channel;
            this.start = start;
            this.stop = stop;
        }
    }

    private static Long parseXmlTvTime(String value, TimeZone fallback) {
        if (value == null) return null;
        String input = value.trim();
        if (!input.matches("\\d{14}(?:\\s*[+-]\\d{4})?")) return null;
        boolean hasOffset = input.matches(".*[+-]\\d{4}$");
        String normalized = input.replaceFirst("\\s*([+-]\\d{4})$", " $1");
        SimpleDateFormat format = new SimpleDateFormat(
                hasOffset ? "yyyyMMddHHmmss Z" : "yyyyMMddHHmmss", Locale.ROOT);
        format.setLenient(false);
        format.setTimeZone(hasOffset ? TimeZone.getTimeZone("UTC") : fallback);
        ParsePosition position = new ParsePosition(0);
        java.util.Date parsed = format.parse(normalized, position);
        if (parsed == null || position.getIndex() != normalized.length()) return null;
        return parsed.getTime();
    }
}
