package com.wodedianshi.tv;

/** Keeps dated pre-1980 archive material out of default discovery shelves. */
public final class VodArchiveAgePolicy {
    private static final int DEFAULT_SHELF_MIN_YEAR = 1980;

    private VodArchiveAgePolicy() {}

    public static boolean isLegacyForDefaultShelf(String dateOrYear, boolean explicitTitleSearch) {
        if (explicitTitleSearch || dateOrYear == null) return false;
        String value = dateOrYear.trim();
        if (value.length() < 4) return false;
        for (int i = 0; i <= value.length() - 4; i++) {
            String candidate = value.substring(i, i + 4);
            if (candidate.matches("(19|20)\\d{2}")) {
                try {
                    return Integer.parseInt(candidate) < DEFAULT_SHELF_MIN_YEAR;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        return false;
    }
}
