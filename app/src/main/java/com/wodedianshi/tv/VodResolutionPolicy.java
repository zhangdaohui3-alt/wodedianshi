package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Resolution classification and deterministic quality ordering for VOD renditions.
 *
 * A rendition discovered in a manifest is only an advertised option. This policy
 * does not mark it playable: the source must still pass bounded media preflight
 * and the selected playback engine must prove actual output.
 */
public final class VodResolutionPolicy {
    private VodResolutionPolicy() {}

    public enum Tier {
        UNKNOWN(0, "清晰度未知"),
        SD(1, "标清"),
        HD(2, "高清"),
        FULL_HD(3, "1080P"),
        QHD(4, "2K"),
        UHD_4K(5, "4K"),
        UHD_8K(6, "8K");

        public final int rank;
        public final String label;

        Tier(int rank, String label) {
            this.rank = rank;
            this.label = label;
        }
    }

    /** Classifies by coded dimensions, never by URL text or user-supplied labels. */
    public static Tier classify(int width, int height) {
        if (width <= 0 || height <= 0) return Tier.UNKNOWN;
        int longEdge = Math.max(width, height);
        int shortEdge = Math.min(width, height);
        if (longEdge >= 7680 && shortEdge >= 4320) return Tier.UHD_8K;
        if (longEdge >= 3840 && shortEdge >= 2160) return Tier.UHD_4K;
        if (longEdge >= 2560 && shortEdge >= 1440) return Tier.QHD;
        if (longEdge >= 1920 && shortEdge >= 1080) return Tier.FULL_HD;
        if (longEdge >= 1280 && shortEdge >= 720) return Tier.HD;
        return Tier.SD;
    }

    public static Tier classify(HlsVariantPolicy.Variant variant) {
        return variant == null ? Tier.UNKNOWN : classify(variant.width, variant.height);
    }

    public static String label(HlsVariantPolicy.Variant variant) {
        return classify(variant).label;
    }

    /** Returns only manifest renditions whose declared dimensions match the requested tier. */
    public static List<HlsVariantPolicy.Variant> inTier(
            List<HlsVariantPolicy.Variant> variants, Tier requested) {
        if (variants == null || variants.isEmpty() || requested == null
                || requested == Tier.UNKNOWN) return Collections.emptyList();
        ArrayList<HlsVariantPolicy.Variant> matches = new ArrayList<>();
        for (HlsVariantPolicy.Variant variant : variants) {
            if (variant != null && classify(variant) == requested) matches.add(variant);
        }
        sortByBandwidth(matches);
        return Collections.unmodifiableList(matches);
    }

    /**
     * Orders advertised renditions for display. Unknown-dimension renditions remain
     * available as fallback entries, but are never mislabeled as 4K/1080P.
     */
    public static List<HlsVariantPolicy.Variant> rankAdvertised(
            List<HlsVariantPolicy.Variant> variants) {
        if (variants == null || variants.isEmpty()) return Collections.emptyList();
        ArrayList<HlsVariantPolicy.Variant> ranked = new ArrayList<>();
        for (HlsVariantPolicy.Variant variant : variants) if (variant != null) ranked.add(variant);
        Collections.sort(ranked, new Comparator<HlsVariantPolicy.Variant>() {
            @Override public int compare(HlsVariantPolicy.Variant left,
                                         HlsVariantPolicy.Variant right) {
                int tier = Integer.compare(classify(right).rank, classify(left).rank);
                if (tier != 0) return tier;
                return Long.compare(right.bandwidth, left.bandwidth);
            }
        });
        return Collections.unmodifiableList(ranked);
    }

    /** Metadata dimensions must prove at least 1920x1080 (orientation independent). */
    public static boolean is1080p(int width, int height) {
        return classify(width, height).rank >= Tier.FULL_HD.rank;
    }

    /** Metadata dimensions must prove at least 3840x2160 (orientation independent). */
    public static boolean is4k(int width, int height) {
        return classify(width, height).rank >= Tier.UHD_4K.rank;
    }

    private static void sortByBandwidth(List<HlsVariantPolicy.Variant> variants) {
        Collections.sort(variants, new Comparator<HlsVariantPolicy.Variant>() {
            @Override public int compare(HlsVariantPolicy.Variant left,
                                         HlsVariantPolicy.Variant right) {
                return Long.compare(right.bandwidth, left.bandwidth);
            }
        });
    }
}
