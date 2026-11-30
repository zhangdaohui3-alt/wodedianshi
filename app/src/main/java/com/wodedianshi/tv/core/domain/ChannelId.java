package com.wodedianshi.tv.core.domain;

import java.util.Locale;
import java.util.Objects;

/** Stable, provider-independent identity for one logical TV channel. */
public final class ChannelId {
    private final String value;

    private ChannelId(String value) {
        this.value = value;
    }

    public static ChannelId of(String raw) {
        Objects.requireNonNull(raw, "channel id");
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 160) {
            throw new IllegalArgumentException("Channel id must contain 1..160 characters");
        }
        if (!normalized.matches("[a-z0-9][a-z0-9._:-]*")) {
            throw new IllegalArgumentException("Channel id contains unsupported characters");
        }
        return new ChannelId(normalized);
    }

    public String value() {
        return value;
    }

    @Override public boolean equals(Object other) {
        return other instanceof ChannelId && value.equals(((ChannelId) other).value);
    }

    @Override public int hashCode() {
        return value.hashCode();
    }

    @Override public String toString() {
        return value;
    }
}
