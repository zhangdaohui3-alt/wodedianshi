package com.wodedianshi.tv;

import java.math.BigDecimal;

/** Parses the Kodi-compatible M3U catchup-correction value, expressed in hours. */
public final class CatchupCorrectionPolicy {
    private static final BigDecimal MIN_HOURS = new BigDecimal("-12");
    private static final BigDecimal MAX_HOURS = new BigDecimal("14");
    private static final BigDecimal MILLIS_PER_HOUR = new BigDecimal("3600000");

    private CatchupCorrectionPolicy() {}

    /** Returns null for malformed or out-of-range values; blank means no correction. */
    public static Long parseMillis(String rawHours) {
        String value = rawHours == null ? "" : rawHours.trim();
        if (value.isEmpty()) return 0L;
        try {
            BigDecimal hours = new BigDecimal(value);
            if (hours.compareTo(MIN_HOURS) < 0 || hours.compareTo(MAX_HOURS) > 0) return null;
            return hours.multiply(MILLIS_PER_HOUR).longValueExact();
        } catch (NumberFormatException | ArithmeticException invalid) {
            return null;
        }
    }
}
