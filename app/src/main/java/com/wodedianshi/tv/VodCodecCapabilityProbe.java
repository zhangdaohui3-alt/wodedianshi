package com.wodedianshi.tv;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

/**
 * Read-only Android MediaCodec inventory for VOD failure diagnosis.
 * This reports platform codec availability; it does not claim that LibVLC
 * uses these codecs or that a particular stream is decodable.
 */
final class VodCodecCapabilityProbe {
    private static final String[] IMPORTANT_TYPES = {
            "video/avc", "video/hevc", "video/x-vnd.on2.vp9",
            "video/av01", "video/mpeg2", "video/mp4v-es",
            "audio/mp4a-latm", "audio/ac3", "audio/eac3",
            "audio/mpeg", "audio/flac"
    };
    private static volatile String cached;

    private VodCodecCapabilityProbe() { }

    static String describe() {
        String value = cached;
        if (value != null) return value;
        synchronized (VodCodecCapabilityProbe.class) {
            value = cached;
            if (value != null) return value;
            cached = value = inspect();
            return value;
        }
    }

    private static String inspect() {
        StringBuilder out = new StringBuilder("platformCodecs[");
        int appended = 0;
        try {
            MediaCodecInfo[] codecs =
                    new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
            for (MediaCodecInfo codec : codecs) {
                if (codec == null || codec.isEncoder()) continue;
                String[] types = codec.getSupportedTypes();
                for (String type : types) {
                    if (!isImportant(type)) continue;
                    if (appended >= 18) break;
                    if (appended > 0) out.append(';');
                    out.append(codec.getName()).append(':').append(type);
                    if (Build.VERSION.SDK_INT >= 29) {
                        out.append(codec.isHardwareAccelerated() ? ":hw" : ":sw");
                    } else {
                        String name = codec.getName().toLowerCase(java.util.Locale.US);
                        out.append(name.startsWith("omx.google.")
                                || name.startsWith("c2.android.") ? ":likely-sw" : ":hw-or-vendor");
                    }
                    appended++;
                }
                if (appended >= 18) break;
            }
            out.append("] count=").append(appended);
        } catch (RuntimeException | LinkageError error) {
            out.append("unavailable=").append(error.getClass().getSimpleName()).append(']');
        }
        return out.toString();
    }

    private static boolean isImportant(String type) {
        if (type == null) return false;
        for (String candidate : IMPORTANT_TYPES) {
            if (candidate.equalsIgnoreCase(type)) return true;
        }
        return false;
    }
}
