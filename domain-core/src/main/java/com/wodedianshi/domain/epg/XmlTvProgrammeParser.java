package com.wodedianshi.domain.epg;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.SAXParserFactory;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Bounded, network-independent XMLTV programme parser.
 *
 * <p>XMLTV timestamps with an explicit offset are converted to epoch time.
 * Timestamps without an offset are interpreted as UTC, as required by the
 * XMLTV format. Device and viewer timezones belong only to presentation.</p>
 *
 * <p>Channel IDs remain provider identifiers. Mapping them to MyTV's canonical
 * channel identity is a separate, explicit step; display names are never used
 * as an implicit identity fallback.</p>
 */
public final class XmlTvProgrammeParser {
    public static final int MAX_DOCUMENT_BYTES = 16 * 1024 * 1024;
    public static final int MAX_PROGRAMMES = 50000;
    private static final int MAX_TEXT_LENGTH = 2048;
    private static final TimeZone XMLTV_DEFAULT_TIME_ZONE = TimeZone.getTimeZone("UTC");

    private XmlTvProgrammeParser() {}

    public static final class Programme {
        public final String providerChannelId;
        /** Optional provider-owned archive identifier from XMLTV programme@catchup-id. */
        public final String catchupId;
        public final String title;
        public final String description;
        public final long startMillis;
        public final long endMillis;

        private Programme(String providerChannelId, String catchupId, String title, String description,
                          long startMillis, long endMillis) {
            this.providerChannelId = providerChannelId;
            this.catchupId = catchupId == null ? "" : catchupId;
            this.title = title;
            this.description = description;
            this.startMillis = startMillis;
            this.endMillis = endMillis;
        }

        /**
         * Creates a validated provider programme from a non-XML feed adapter.
         * The provider channel ID remains untouched for the same explicit
         * Room mapping policy used by XMLTV; no display-name matching occurs.
         */
        public static Programme fromProvider(String providerChannelId, String catchupId,
                String title, String description, long startMillis, long endMillis) {
            String channel = providerChannelId == null ? "" : providerChannelId.trim();
            String name = title == null ? "" : title.trim();
            String archiveId = cleanCatchupId(catchupId);
            if (channel.isEmpty() || name.isEmpty() || startMillis <= 0L
                    || endMillis <= startMillis) {
                throw new IllegalArgumentException("Invalid provider programme");
            }
            return new Programme(channel, archiveId, name,
                    description == null ? "" : description.trim(),
                    startMillis, endMillis);
        }
    }

    /**
     * Parses one XMLTV document. An omitted timezone offset means UTC; local
     * timezone conversion must happen only when displaying the programme.
     *
     * @throws IOException if the document exceeds the byte limit or cannot be read
     * @throws SAXException if XML is malformed, unsafe, or exceeds the record limit
     */
    public static List<Programme> parse(InputStream input, int maxProgrammes)
            throws IOException, SAXException {
        if (input == null) throw new IllegalArgumentException("input is required");
        if (maxProgrammes < 1 || maxProgrammes > MAX_PROGRAMMES) {
            throw new IllegalArgumentException("maxProgrammes must be between 1 and " + MAX_PROGRAMMES);
        }

        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setFeature("http://javax.xml.XMLConstants/feature/secure-processing", true);
            XMLReader reader = factory.newSAXParser().getXMLReader();
            // Fail closed if this parser cannot disable DTD and external entities.
            reader.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            reader.setFeature("http://xml.org/sax/features/external-general-entities", false);
            reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            reader.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            reader.setEntityResolver((publicId, systemId) -> new InputSource(new java.io.StringReader("")));
            ProgrammeHandler handler = new ProgrammeHandler(maxProgrammes);
            reader.setContentHandler(handler);
            reader.parse(new InputSource(new BoundedInputStream(input, MAX_DOCUMENT_BYTES)));
            return Collections.unmodifiableList(new ArrayList<>(handler.programmes));
        } catch (javax.xml.parsers.ParserConfigurationException failure) {
            throw new SAXException("Secure XML parser configuration is unavailable", failure);
        }
    }

    private static final class ProgrammeHandler extends DefaultHandler {
        private final int maxProgrammes;
        private final ArrayList<Programme> programmes = new ArrayList<>();
        private boolean inProgramme;
        private String channelId;
        private String catchupId;
        private String start;
        private String stop;
        private String title;
        private String titleLanguage;
        private String description;
        private String currentField;
        private String currentLanguage;
        private StringBuilder text;

        ProgrammeHandler(int maxProgrammes) {
            this.maxProgrammes = maxProgrammes;
        }

        @Override public void startElement(String uri, String localName, String qName,
                                           Attributes attributes) throws SAXException {
            if ("programme".equals(qName)) {
                inProgramme = true;
                channelId = clean(attributes.getValue("channel"));
                catchupId = cleanCatchupId(attributes.getValue("catchup-id"));
                start = clean(attributes.getValue("start"));
                stop = clean(attributes.getValue("stop"));
                title = "";
                titleLanguage = "";
                description = "";
            } else if (inProgramme && ("title".equals(qName) || "desc".equals(qName))) {
                currentField = qName;
                currentLanguage = clean(attributes.getValue("lang")).toLowerCase(Locale.ROOT);
                text = new StringBuilder();
            }
        }

        @Override public void characters(char[] chars, int start, int length) {
            if (text == null || length <= 0) return;
            int remaining = MAX_TEXT_LENGTH - text.length();
            if (remaining > 0) text.append(chars, start, Math.min(length, remaining));
        }

        @Override public void endElement(String uri, String localName, String qName)
                throws SAXException {
            if (inProgramme && currentField != null && currentField.equals(qName)) {
                String value = clean(text == null ? "" : text.toString());
                if ("title".equals(currentField) && !value.isEmpty()) {
                    if (title.isEmpty() || languageRank(currentLanguage) < languageRank(titleLanguage)) {
                        title = value;
                        titleLanguage = currentLanguage;
                    }
                } else if ("desc".equals(currentField) && description.isEmpty()) {
                    description = value;
                }
                currentField = null;
                currentLanguage = "";
                text = null;
            }
            if ("programme".equals(qName) && inProgramme) {
                long startMillis = parseTimestamp(start);
                long endMillis = parseTimestamp(stop);
                if (!channelId.isEmpty() && !title.isEmpty()
                        && startMillis >= 0L && endMillis > startMillis) {
                    if (programmes.size() >= maxProgrammes) {
                        throw new SAXException("XMLTV programme limit exceeded");
                    }
                    programmes.add(new Programme(channelId, catchupId, title, description,
                            startMillis, endMillis));
                }
                inProgramme = false;
                currentField = null;
                text = null;
            }
        }
    }

    private static int languageRank(String language) {
        if (language == null || language.isEmpty()) return 2;
        if ("zh".equals(language) || language.startsWith("zh-")) return 0;
        return 1;
    }

    private static long parseTimestamp(String value) {
        String input = clean(value);
        if (input.isEmpty()) return -1L;
        String pattern;
        String timestamp;
        if (input.matches("[0-9]{14}\\s+[+-][0-9]{4}")) {
            pattern = "yyyyMMddHHmmss Z";
            timestamp = input;
        } else if (input.matches("[0-9]{14}")) {
            pattern = "yyyyMMddHHmmss";
            timestamp = input;
        } else {
            return -1L;
        }
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
        format.setLenient(false);
        format.setTimeZone((TimeZone) XMLTV_DEFAULT_TIME_ZONE.clone());
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(timestamp, position);
        return parsed != null && position.getIndex() == timestamp.length()
                ? parsed.getTime() : -1L;
    }

    private static String cleanCatchupId(String value) {
        String id=clean(value);
        if(id.length()>1024)return "";
        for(int i=0;i<id.length();i++)
            if(Character.isISOControl(id.charAt(i)))return "";
        return id;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private final long limit;
        private long count;

        BoundedInputStream(InputStream input, long limit) {
            super(input);
            this.limit = limit;
        }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value >= 0 && ++count > limit) throw new IOException("XMLTV document byte limit exceeded");
            return value;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int value = super.read(buffer, offset, (int) Math.min(length, limit - count + 1L));
            if (value > 0) {
                count += value;
                if (count > limit) throw new IOException("XMLTV document byte limit exceeded");
            }
            return value;
        }
    }
}
