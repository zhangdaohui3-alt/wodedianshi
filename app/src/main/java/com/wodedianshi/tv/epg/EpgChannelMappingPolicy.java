package com.wodedianshi.tv.epg;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Conservative XMLTV-to-canonical channel mapper.
 * Explicit XMLTV IDs take precedence. Alias matching is exact after normalization;
 * ambiguous aliases are deliberately left unmapped rather than guessed.
 */
public final class EpgChannelMappingPolicy {
    private EpgChannelMappingPolicy() {}

    public static final class ChannelDefinition {
        public final String canonicalChannelId;
        public final List<String> xmltvIds;
        public final List<String> aliases;

        public ChannelDefinition(String canonicalChannelId, List<String> xmltvIds, List<String> aliases) {
            this.canonicalChannelId = clean(canonicalChannelId);
            this.xmltvIds = immutableClean(xmltvIds);
            this.aliases = immutableClean(aliases);
        }
    }

    public static final class MappingResult {
        public final Map<String, String> mappings;
        public final List<String> ambiguousXmltvIds;
        public final List<String> unmappedXmltvIds;

        private MappingResult(Map<String, String> mappings, List<String> ambiguous, List<String> unmapped) {
            this.mappings = Collections.unmodifiableMap(new LinkedHashMap<String, String>(mappings));
            this.ambiguousXmltvIds = Collections.unmodifiableList(new ArrayList<String>(ambiguous));
            this.unmappedXmltvIds = Collections.unmodifiableList(new ArrayList<String>(unmapped));
        }
    }

    public static MappingResult resolve(List<ChannelDefinition> definitions,
            Map<String, String> manualOverrides, Map<String, String> xmltvIdToDisplayName) {
        Map<String, String> exactIds = new HashMap<String, String>();
        java.util.Set<String> conflictingIds = new java.util.HashSet<String>();
        Map<String, List<String>> aliasCandidates = new HashMap<String, List<String>>();
        if (definitions != null) {
            for (ChannelDefinition definition : definitions) {
                if (definition == null || definition.canonicalChannelId.isEmpty()) continue;
                for (String id : definition.xmltvIds) {
                    if (!id.isEmpty()) putUnique(exactIds, conflictingIds, id, definition.canonicalChannelId);
                }
                for (String alias : definition.aliases) {
                    String key = normalizeAlias(alias);
                    if (!key.isEmpty()) addCandidate(aliasCandidates, key, definition.canonicalChannelId);
                }
            }
        }

        Map<String, String> mapping = new LinkedHashMap<String, String>();
        List<String> ambiguous = new ArrayList<String>();
        List<String> unmapped = new ArrayList<String>();
        if (xmltvIdToDisplayName != null) {
            for (Map.Entry<String, String> source : xmltvIdToDisplayName.entrySet()) {
                String xmlId = clean(source.getKey());
                if (xmlId.isEmpty()) continue;
                String selected = manualOverrides == null ? "" : clean(manualOverrides.get(xmlId));
                if (!selected.isEmpty()) {
                    mapping.put(xmlId, selected);
                    continue;
                }
                String exact = conflictingIds.contains(xmlId) ? null : exactIds.get(xmlId);
                if (exact != null) {
                    mapping.put(xmlId, exact);
                    continue;
                }
                String aliasKey = normalizeAlias(source.getValue());
                List<String> candidates = aliasCandidates.get(aliasKey);
                if (candidates == null || candidates.isEmpty()) {
                    unmapped.add(xmlId);
                } else if (candidates.size() == 1) {
                    mapping.put(xmlId, candidates.get(0));
                } else {
                    ambiguous.add(xmlId);
                }
            }
        }
        return new MappingResult(mapping, ambiguous, unmapped);
    }

    public static String normalizeAlias(String value) {
        String normalized = Normalizer.normalize(clean(value), Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isLetterOrDigit(c)) out.append(c);
        }
        return out.toString();
    }

    private static void putUnique(Map<String, String> map, java.util.Set<String> conflicts,
            String key, String value) {
        if (conflicts.contains(key)) return;
        String previous = map.get(key);
        if (previous == null) {
            map.put(key, value);
        } else if (!previous.equals(value)) {
            map.remove(key);
            conflicts.add(key);
        }
    }

    private static void addCandidate(Map<String, List<String>> map, String key, String value) {
        List<String> values = map.get(key);
        if (values == null) {
            values = new ArrayList<String>();
            map.put(key, values);
        }
        if (!values.contains(value)) values.add(value);
    }

    private static List<String> immutableClean(List<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptyList();
        List<String> result = new ArrayList<String>();
        for (String value : values) {
            String cleaned = clean(value);
            if (!cleaned.isEmpty() && !result.contains(cleaned)) result.add(cleaned);
        }
        return Collections.unmodifiableList(result);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
