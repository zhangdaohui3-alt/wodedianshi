package com.wodedianshi.tv.epg;

import java.io.IOException;
import java.io.InputStream;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Bounded, streaming XMLTV programme reader for Android API 23+.
 *
 * <p>This is an ingestion adapter only: it does not decide channel identity,
 * persist rows, fetch URLs, or start playback.</p>
 */
public final class XmltvProgrammeParser {
    private static final int MAX_PROGRAMMES = 100_000;
    private static final int MAX_CHANNEL_ID = 256;
    private static final int MAX_TITLE = 512;
    private static final int MAX_DESCRIPTION = 4_096;
    private static final Pattern TIMESTAMP =
            Pattern.compile("^(\\d{14})(?:\\s+([+-]\\d{4}))?$");

    private XmltvProgrammeParser() {}

    public static final class Programme {
        public final String channelId;
        public final long startMillis;
        public final long endMillis;
        public final String title;
        public final String description;

        private Programme(String channelId, long startMillis, long endMillis,
                String title, String description) {
            this.channelId = channelId;
            this.startMillis = startMillis;
            this.endMillis = endMillis;
            this.title = title;
            this.description = description;
        }
    }

    public interface Consumer {
        void onProgramme(Programme programme) throws IOException;
    }

    /**
     * Streams programme records to the consumer. Timestamps without an explicit
     * XMLTV offset use the caller-supplied provider timezone, never device locale.
     */
    public static int parse(InputStream input, TimeZone defaultTimeZone, Consumer consumer)
            throws IOException, SAXException {
        if (input == null || defaultTimeZone == null || consumer == null) {
            throw new IllegalArgumentException("input, timezone and consumer are required");
        }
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
            reader.setEntityResolver((publicId, systemId) -> new InputSource());
            ProgrammeHandler handler = new ProgrammeHandler(defaultTimeZone, consumer);
            reader.setContentHandler(handler);
            reader.parse(new InputSource(input));
            return handler.acceptedCount;
        } catch (javax.xml.parsers.ParserConfigurationException e) {
            throw new SAXException("Secure XML parser configuration unavailable", e);
        } catch (UnsupportedOperationException e) {
            throw new SAXException("Secure XML parser feature unavailable", e);
        }
    }

    private static final class ProgrammeHandler extends DefaultHandler {
        private final TimeZone defaultTimeZone;
        private final Consumer consumer;
        private int seenCount;
        private int acceptedCount;
        private String channelId;
        private long startMillis;
        private long endMillis;
        private String title = "";
        private String description = "";
        private String activeField;
        private StringBuilder fieldText;

        ProgrammeHandler(TimeZone defaultTimeZone, Consumer consumer) {
            this.defaultTimeZone = (TimeZone) defaultTimeZone.clone();
            this.consumer = consumer;
        }

        @Override public void startElement(String uri, String localName, String qName,
                Attributes attributes) throws SAXException {
            if ("programme".equals(qName)) {
                if (++seenCount > MAX_PROGRAMMES) {
                    throw new SAXException("XMLTV programme limit exceeded");
                }
                channelId = bounded(attributes.getValue("channel"), MAX_CHANNEL_ID);
                startMillis = parseTimestamp(attributes.getValue("start"), defaultTimeZone);
                endMillis = parseTimestamp(attributes.getValue("stop"), defaultTimeZone);
                title = "";
                description = "";
                activeField = null;
                fieldText = null;
            } else if (channelId != null && "title".equals(qName)) {
                activeField = "title";
                fieldText = new StringBuilder();
            } else if (channelId != null && "desc".equals(qName)) {
                activeField = "desc";
                fieldText = new StringBuilder();
            }
        }

        @Override public void characters(char[] chars, int start, int length) {
            if (fieldText == null || activeField == null || length <= 0) return;
            int limit = "title".equals(activeField) ? MAX_TITLE : MAX_DESCRIPTION;
            int remaining = limit - fieldText.length();
            if (remaining > 0) fieldText.append(chars, start, Math.min(length, remaining));
        }

        @Override public void endElement(String uri, String localName, String qName)
                throws SAXException {
            if (activeField != null && activeField.equals(qName)) {
                String value = fieldText == null ? "" : fieldText.toString().trim();
                if ("title".equals(activeField) && title.isEmpty()) title = value;
                if ("desc".equals(activeField) && description.isEmpty()) description = value;
                activeField = null;
                fieldText = null;
            } else if ("programme".equals(qName)) {
                if (channelId != null && startMillis > 0L && endMillis > startMillis
                        && !title.isEmpty()) {
                    try {
                        consumer.onProgramme(new Programme(channelId, startMillis, endMillis,
                                title, description));
                    } catch (IOException e) {
                        throw new SAXException("Programme consumer failed", e);
                    }
                    acceptedCount++;
                }
                channelId = null;
                activeField = null;
                fieldText = null;
            }
        }
    }

    private static String bounded(String value, int maxLength) {
        if (value == null) return null;
        String cleaned = value.trim();
        if (cleaned.isEmpty() || cleaned.length() > maxLength) return null;
        return cleaned;
    }

    private static long parseTimestamp(String value, TimeZone defaultTimeZone) {
        if (value == null) return 0L;
        Matcher matcher = TIMESTAMP.matcher(value.trim());
        if (!matcher.matches()) return 0L;
        String offset = matcher.group(2);
        String normalized = matcher.group(1) + (offset == null ? "" : " " + offset);
        SimpleDateFormat format = new SimpleDateFormat(
                offset == null ? "yyyyMMddHHmmss" : "yyyyMMddHHmmss Z", Locale.US);
        format.setLenient(false);
        format.setTimeZone(offset == null ? defaultTimeZone : TimeZone.getTimeZone("GMT" + offset));
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(normalized, position);
        return parsed != null && position.getIndex() == normalized.length()
                ? parsed.getTime() : 0L;
    }
}
