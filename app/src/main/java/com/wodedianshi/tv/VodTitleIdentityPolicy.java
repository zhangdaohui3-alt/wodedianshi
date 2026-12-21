package com.wodedianshi.tv;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-Java identity normalization for merging the same film across providers. */
public final class VodTitleIdentityPolicy {
    private static final Pattern ANNOTATION =
            Pattern.compile("[（(\\[【]([^）)\\]】]*)[）)\\]】]");
    private static final Pattern RELEASE_YEAR = Pattern.compile("(?:19|20)\\d{2}");
    private static final Pattern SEASON_NUMBER = Pattern.compile(
            "(?:第\\s*(\\d+)\\s*季|season\\s*(\\d{1,2})|s(\\d{1,2}))",
            Pattern.CASE_INSENSITIVE);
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
        return normalize(title, "");
    }

    /**
     * Includes provider-supplied release year when it is absent from the title.
     * CMS feeds commonly store the year in a separate field; ignoring it merges
     * distinct remakes that happen to share the same display title.
     */
    public static String normalize(String title, String releaseYear) {
        if (title == null) return "";
        String key = title.toLowerCase(Locale.ROOT);
        Matcher annotations = ANNOTATION.matcher(key);
        StringBuffer normalized = new StringBuffer();
        while (annotations.find()) {
            String annotation = annotations.group(1);
            Matcher year = RELEASE_YEAR.matcher(annotation);
            StringBuilder identity = new StringBuilder();
            if (year.find()) identity.append(year.group());
            Matcher season = SEASON_NUMBER.matcher(annotation);
            if (season.find()) {
                String number = season.group(1) != null ? season.group(1)
                        : season.group(2) != null ? season.group(2) : season.group(3);
                identity.append("season").append(number);
            }
            annotations.appendReplacement(normalized,
                    Matcher.quoteReplacement(identity.toString()));
        }
        annotations.appendTail(normalized);
        key = EDITION_SUFFIX.matcher(normalized.toString()).replaceAll("");
        key = NON_IDENTITY.matcher(key).replaceAll("");
        Matcher suppliedYear = RELEASE_YEAR.matcher(
                releaseYear == null ? "" : releaseYear);
        if (suppliedYear.find() && !key.contains(suppliedYear.group())) {
            key += "year" + suppliedYear.group();
        }
        return key;
    }
}
