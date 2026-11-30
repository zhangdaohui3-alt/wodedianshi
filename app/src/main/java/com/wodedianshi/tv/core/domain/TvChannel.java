package com.wodedianshi.tv.core.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Immutable logical channel with a stable identity and ordered unique source candidates. */
public final class TvChannel {
    private final ChannelId id;
    private final String name;
    private final String regionCode;
    private final List<StreamSource> sources;

    public TvChannel(ChannelId id, String name, String regionCode, List<StreamSource> sources) {
        this.id = Objects.requireNonNull(id, "channel id");
        Objects.requireNonNull(name, "channel name");
        String cleanName = name.trim();
        if (cleanName.isEmpty()) throw new IllegalArgumentException("Channel name is empty");
        this.name = cleanName;
        this.regionCode = regionCode == null ? "" : regionCode.trim();
        Objects.requireNonNull(sources, "sources");

        List<StreamSource> ordered = new ArrayList<>(sources);
        Set<String> sourceKeys = new HashSet<>();
        for (StreamSource source : ordered) {
            Objects.requireNonNull(source, "source");
            if (!sourceKeys.add(source.canonicalKey())) {
                throw new IllegalArgumentException("Duplicate source URL in channel: " + source.canonicalKey());
            }
        }
        ordered.sort(Comparator.comparingInt(StreamSource::priority).thenComparing(StreamSource::id));
        this.sources = Collections.unmodifiableList(ordered);
    }

    public ChannelId id() { return id; }
    public String name() { return name; }
    public String regionCode() { return regionCode; }
    public List<StreamSource> sources() { return sources; }
}
