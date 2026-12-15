package com.wodedianshi.tv;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-Java identity normalization for merging the same film across providers. */
public final class VodTitleIdentityPolicy {
    private static final Pattern ANNOTATION =
            Pattern.compile("[（(\\[【]([^）)\\]】]*)[）)\\]】]");
    private static final Pattern RELEASE_YEAR = Pattern.compile("(?:19|20)\\d{2}");
    private static final Pattern EDITION_SUFFIX =
            Pattern.compile("(?:1080p|720p|4k|高清|超清|国语|粤语|中字)");
    private static final Pattern NON_IDENTITY =
            Pattern.compile("[^\\p{L}\\p{N}]");

    private VodTitleIdentityPolicy() {}

    /**
     * Preserves a release year embedded in edition brackets, while removing
     * quality/language annotations so alternate encodes still merge together.
     */
    public static String normalize(String title) {
        if (title == null) return "";
        String key = title.toLowerCase(Locale.ROOT);
        Matcher annotations = ANNOTATION.matcher(key);
        StringBuffer normalized = new StringBuffer();
        while (annotations.find()) {
            Matcher year = RELEASE_YEAR.matcher(annotations.group(1));
            String replacement = year.find() ? year.group() : "";
            annotations.appendReplacement(normalized, Matcher.quoteReplacement(replacement));
        }
        annotations.appendTail(normalized);
        key = EDITION_SUFFIX.matcher(normalized.toString()).replaceAll("");
        return NON_IDENTITY.matcher(key).replaceAll("");
    }
}
