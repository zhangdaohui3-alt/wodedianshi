package com.wodedianshi.tv.epg;

import com.wodedianshi.tv.db.EpgProgrammeStore;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.xml.sax.SAXException;

/**
 * Two-pass XMLTV import pipeline.
 *
 * Pass one discovers source channel names without importing programmes.
 * Pass two parses only after conservative channel mapping has been resolved.
 * An input factory is used instead of buffering a potentially large feed in RAM.
 */
public final class EpgXmlTvImportService {
    public interface InputStreamFactory {
        InputStream open() throws IOException;
    }

    public static final class ImportReport {
        public final int importedProgrammeCount;
        public final int unmappedProgrammeCount;
        public final int invalidProgrammeCount;
        public final Map<String, String> acceptedMappings;
        public final List<String> ambiguousXmltvIds;
        public final List<String> unmappedXmltvIds;
        public final Map<String, List<String>> channelDisplayNames;

        private ImportReport(int imported, int unmappedProgrammes, int invalid,
                Map<String, String> mappings, List<String> ambiguous,
                List<String> unmappedIds, Map<String, List<String>> displayNames) {
            importedProgrammeCount = imported;
            unmappedProgrammeCount = unmappedProgrammes;
            invalidProgrammeCount = invalid;
            acceptedMappings = Collections.unmodifiableMap(
                    new LinkedHashMap<String, String>(mappings));
            ambiguousXmltvIds = Collections.unmodifiableList(ambiguous);
            unmappedXmltvIds = Collections.unmodifiableList(unmappedIds);
            channelDisplayNames = Collections.unmodifiableMap(displayNames);
        }
    }

    private final XmlTvIngestionParser parser;
    private final EpgProgrammeStore programmeStore;

    public EpgXmlTvImportService(XmlTvIngestionParser parser, EpgProgrammeStore programmeStore) {
        if (parser == null || programmeStore == null)
            throw new IllegalArgumentException("parser and programmeStore are required");
        this.parser = parser;
        this.programmeStore = programmeStore;
    }

    /** Compatibility import for legacy/unattributed feeds. */
    public ImportReport importFeed(InputStreamFactory inputFactory,
            List<EpgChannelMappingPolicy.ChannelDefinition> channelDefinitions,
            Map<String, String> manualOverrides, long updatedAtMillis)
            throws IOException, SAXException {
        return importFeed(null, inputFactory, channelDefinitions, manualOverrides, updatedAtMillis);
    }

    /** Import a configured source and atomically replace only that source's contributions. */
    public ImportReport importFeed(String sourceId, InputStreamFactory inputFactory,
            List<EpgChannelMappingPolicy.ChannelDefinition> channelDefinitions,
            Map<String, String> manualOverrides, long updatedAtMillis)
            throws IOException, SAXException {
        if (inputFactory == null) throw new IllegalArgumentException("inputFactory is required");
        if (updatedAtMillis <= 0L) throw new IllegalArgumentException("updatedAtMillis must be positive");
        if (sourceId != null && sourceId.trim().isEmpty())
            throw new IllegalArgumentException("sourceId must not be blank");

        XmlTvIngestionParser.ParseResult discovery = parse(inputFactory, Collections.<String, String>emptyMap());
        Map<String, String> xmltvNames = new LinkedHashMap<String, String>();
        for (Map.Entry<String, List<String>> entry : discovery.channelDisplayNames.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty())
                xmltvNames.put(entry.getKey(), entry.getValue().get(0));
        }

        EpgChannelMappingPolicy.MappingResult mapping = EpgChannelMappingPolicy.resolve(
                channelDefinitions, manualOverrides, xmltvNames);
        XmlTvIngestionParser.ParseResult imported = parse(inputFactory, mapping.mappings);
        // A validly parsed but unmapped/empty feed is not proof that its old
        // snapshot should be withdrawn. Preserve the last complete contribution
        // set until at least one mapped programme is ready to replace it.
        int saved;
        if (sourceId == null) {
            saved = programmeStore.save(imported.programmes, updatedAtMillis);
        } else if (imported.programmes.isEmpty()
                && (imported.unmappedProgrammeCount > 0 || imported.invalidProgrammeCount > 0)) {
            // A well-formed but unmapped/invalid feed is not a complete usable
            // replacement. Keep the last known-good snapshot until mapping recovers.
            saved = 0;
        } else {
            // Includes a valid, intentionally empty XMLTV feed: withdraw only
            // this source's old contribution set, preserving all other owners.
            saved = programmeStore.replaceSource(sourceId, imported.programmes, updatedAtMillis);
        }

        return new ImportReport(saved, imported.unmappedProgrammeCount,
                imported.invalidProgrammeCount, mapping.mappings,
                mapping.ambiguousXmltvIds, mapping.unmappedXmltvIds,
                discovery.channelDisplayNames);
    }

    private XmlTvIngestionParser.ParseResult parse(InputStreamFactory factory,
            Map<String, String> mapping) throws IOException, SAXException {
        InputStream input = factory.open();
        if (input == null) throw new IOException("EPG source returned no input stream");
        try {
            return parser.parse(input, mapping);
        } finally {
            input.close();
        }
    }
}
