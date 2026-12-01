package com.wodedianshi.tv;

/**
 * Normalizes video quality from measured stream metadata.
 * Text labels supplied by catalogues are deliberately not accepted as proof.
 */
public final class VodVideoQualityPolicy {
    public enum Resolution {
        UNKNOWN, SD, HD, FULL_HD, UHD_4K, UHD_8K
    }

    public enum DynamicRange {
        UNKNOWN, SDR, HDR10, HDR10_PLUS, DOLBY_VISION, HLG
    }

    public enum Codec {
        UNKNOWN, AVC, HEVC, AV1, VP9, MPEG2, OTHER
    }

    public static final class Profile {
        public final int width;
        public final int height;
        public final Resolution resolution;
        public final DynamicRange dynamicRange;
        public final Codec codec;
        public final int frameRateMilli;
        public final long bitrate;

        private Profile(int width, int height, Resolution resolution,
                        DynamicRange dynamicRange, Codec codec,
                        int frameRateMilli, long bitrate) {
            this.width = width;
            this.height = height;
            this.resolution = resolution;
            this.dynamicRange = dynamicRange;
            this.codec = codec;
            this.frameRateMilli = frameRateMilli;
            this.bitrate = bitrate;
        }

        public String resolutionLabel() {
            switch (resolution) {
                case UHD_8K: return "8K";
                case UHD_4K: return "4K";
                case FULL_HD: return "1080P";
                case HD: return "720P";
                case SD: return "标清";
                default: return "未知画质";
            }
        }

        public boolean isVerified4k() {
            return resolution == Resolution.UHD_4K || resolution == Resolution.UHD_8K;
        }
    }

    private VodVideoQualityPolicy() {}

    public static Profile fromMeasuredMetadata(int width, int height, String transfer,
                                                String codecName, float frameRate,
                                                long bitrate) {
        int safeWidth = Math.max(0, width);
        int safeHeight = Math.max(0, height);
        Resolution resolution = classifyResolution(safeWidth, safeHeight);
        DynamicRange range = classifyDynamicRange(transfer);
        Codec codec = classifyCodec(codecName);
        int fps = Float.isNaN(frameRate) || Float.isInfinite(frameRate) || frameRate < 0
                ? 0 : Math.min(100000, Math.round(frameRate * 1000f));
        return new Profile(safeWidth, safeHeight, resolution, range, codec, fps,
                Math.max(0L, bitrate));
    }

    /** A catalogue's "4K" text is a hint only; without dimensions it remains unverified. */
    public static Resolution classifyResolution(int width, int height) {
        if (width <= 0 || height <= 0) return Resolution.UNKNOWN;
        int longEdge = Math.max(width, height);
        int shortEdge = Math.min(width, height);
        if (longEdge >= 7680 && shortEdge >= 3200) return Resolution.UHD_8K;
        // Include common ultrawide / DCI 4K masters, not only 16:9 UHD.
        if (longEdge >= 3840 && shortEdge >= 1500) return Resolution.UHD_4K;
        if (longEdge >= 1920 && shortEdge >= 1000) return Resolution.FULL_HD;
        if (longEdge >= 1280 && shortEdge >= 700) return Resolution.HD;
        return Resolution.SD;
    }

    private static DynamicRange classifyDynamicRange(String raw) {
        String value = normalize(raw);
        if (value.contains("dovi") || value.contains("dolbyvision")
                || value.contains("dvhe") || value.contains("dvh1")) return DynamicRange.DOLBY_VISION;
        if (value.contains("hdr10+") || value.contains("smpte2094")) return DynamicRange.HDR10_PLUS;
        if (value.contains("smpte2084") || value.contains("pq") || value.contains("hdr10"))
            return DynamicRange.HDR10;
        if (value.contains("arib-std-b67") || value.contains("hlg")) return DynamicRange.HLG;
        if (value.isEmpty() || value.contains("unknown")) return DynamicRange.UNKNOWN;
        return DynamicRange.SDR;
    }

    private static Codec classifyCodec(String raw) {
        String value = normalize(raw);
        if (value.contains("hevc") || value.contains("h265") || value.contains("h.265")
                || value.contains("hev1") || value.contains("hvc1")) return Codec.HEVC;
        if (value.contains("av01") || value.contains("av1")) return Codec.AV1;
        if (value.contains("avc") || value.contains("h264") || value.contains("h.264"))
            return Codec.AVC;
        if (value.contains("vp9") || value.contains("vp09")) return Codec.VP9;
        if (value.contains("mpeg2")) return Codec.MPEG2;
        return value.isEmpty() ? Codec.UNKNOWN : Codec.OTHER;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT)
                .replace(" ", "").replace("_", "").replace("-", "");
    }
}
