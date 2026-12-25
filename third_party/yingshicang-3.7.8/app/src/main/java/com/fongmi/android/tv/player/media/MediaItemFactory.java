package com.fongmi.android.tv.player.media;

import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.util.Util;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.player.track.TrackUtil;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;

public final class MediaItemFactory {

    /**
     * How long a play address that turns out to be a picture stays on screen, for both Exo and MPV
     * (image-display-duration). Drive plugins play their login QR code this way; the former 15 s ended it before
     * it could be scanned. One minute (user 2026-11-23) leaves time to scan and keeps a static picture from sitting
     * on a TV panel; afterwards the item ends as before.
     */
    static final long IMAGE_DURATION_MS = 60 * 1000L;

    public static MediaMetadata buildMetadata(String title, String artist, String artUri, String displayName) {
        title = TextUtils.isEmpty(title) ? "" : title;
        artist = TextUtils.isEmpty(artist) ? "" : artist;
        return new MediaMetadata.Builder().setTitle(title).setArtist(artist).setDisplayTitle(formatDisplayTitle(title, displayName)).setArtworkUri(getArtworkUri(artUri)).build();
    }

    public static Uri getArtworkUri(String artUri) {
        artUri = ImgUtil.cache(artUri);
        return TextUtils.isEmpty(artUri) ? null : Uri.parse(artUri);
    }

    public static String formatDisplayTitle(String title, String name) {
        if (TextUtils.isEmpty(title)) return TextUtils.isEmpty(name) ? "" : name;
        if (TextUtils.isEmpty(name) || TextUtils.equals(title, name)) return title;
        return ResUtil.getString(R.string.detail_title, title, name);
    }

    public static String getDefaultUserAgent() {
        return Util.getUserAgent(App.get(), BuildConfig.APPLICATION_ID);
    }

    public static MediaItem from(PlaySpec spec) {
        return buildUpon(spec).build();
    }

    /** Media3 compares tags by identity and does not compare request-extra contents. */
    public static boolean matchesPreload(PlaySpec preloaded, PlaySpec requested) {
        return preloaded != null && requested != null
                && Objects.equals(preloaded.getHeaders(), requested.getHeaders())
                && from(preloaded).buildUpon().setTag(requested).build().equals(from(requested));
    }

    private static MediaItem.Builder buildUpon(PlaySpec spec) {
        MediaItem.Builder builder = new MediaItem.Builder().setUri(spec.getUri())
                .setTag(spec)
                .setSubtitleConfigurations(buildSubtitleConfigs(spec.getSubs()))
                .setDrmConfiguration(buildDrmConfig(spec.getDrm()))
                .setRequestMetadata(buildRequestMetadata(spec))
                .setMediaMetadata(spec.getMetadata())
                .setAdblock(Setting.isAdblock())
                .setImageDurationMs(IMAGE_DURATION_MS)
                .setMediaId(spec.getKey());
        String mimeType = normalizeMimeType(spec.getFormat());
        if (mimeType != null) builder.setMimeType(mimeType);
        return builder;
    }

    /**
     * Spider implementations commonly return either a MIME type or a short format label
     * such as "mp4"/"m3u8". Media3 requires a MIME type here; passing "mp4" verbatim
     * prevents the progressive extractor from being selected. Unknown labels are left
     * unset so Media3 can sniff the response instead of being forced into a wrong parser.
     */
    static String normalizeMimeType(String format) {
        if (TextUtils.isEmpty(format)) return null;
        String value = format.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (value) {
            case "mp4", "m4v", "video/mp4" -> "video/mp4";
            case "m3u8", "hls", "application/x-mpegurl", "application/vnd.apple.mpegurl" -> "application/x-mpegURL";
            case "mpd", "dash", "application/dash+xml" -> "application/dash+xml";
            case "ts", "m2ts", "mpegts", "mpeg-ts", "video/mp2t" -> "video/mp2t";
            case "mkv", "matroska", "video/x-matroska" -> "video/x-matroska";
            case "webm", "video/webm" -> "video/webm";
            case "flv", "video/x-flv" -> "video/x-flv";
            case "mov", "quicktime", "video/quicktime" -> "video/quicktime";
            case "mp3", "audio/mpeg" -> "audio/mpeg";
            case "aac", "audio/aac" -> "audio/aac";
            default -> value.contains("/") ? format.trim() : null;
        };
    }

    private static MediaItem.RequestMetadata buildRequestMetadata(PlaySpec spec) {
        return new MediaItem.RequestMetadata.Builder().setMediaUri(spec.getUri()).setExtras(toBundle(spec.getHeaders())).build();
    }

    private static Bundle toBundle(Map<String, String> headers) {
        Bundle bundle = new Bundle();
        if (headers != null) headers.forEach(bundle::putString);
        return bundle;
    }

    private static List<MediaItem.SubtitleConfiguration> buildSubtitleConfigs(List<Sub> subs) {
        if (subs == null) return List.of();
        List<Sub> valid = subs.stream().filter(sub -> sub != null && !sub.isEmpty()).toList();
        if (valid.isEmpty()) return List.of();
        SubtitleFlags flags = SubtitleFlags.create(valid);
        return IntStream.range(0, valid.size()).mapToObj(i -> buildSubConfig(valid.get(i), flags.get(valid.get(i), i))).toList();
    }

    public static MediaItem.SubtitleConfiguration buildSubConfig(Sub sub) {
        return buildSubConfig(sub, sub.getFlag());
    }

    private static MediaItem.SubtitleConfiguration buildSubConfig(Sub sub, int flag) {
        String mimeType = sub.getFormat();
        String id = "external:" + UUID.nameUUIDFromBytes(sub.getUrl().getBytes(StandardCharsets.UTF_8));
        if (TextUtils.isEmpty(mimeType)) mimeType = TrackUtil.getSubtitleMimeType(sub.getUri().getPath());
        return new MediaItem.SubtitleConfiguration.Builder(sub.getUri()).setId(id).setLabel(sub.getName()).setMimeType(mimeType).setSelectionFlags(flag).setLanguage(sub.getLang()).build();
    }

    private static int findPreferredSubtitleIndex(List<Sub> subs) {
        int bestIndex = C.INDEX_UNSET;
        int bestScore = 0;
        for (int i = 0; i < subs.size(); i++) {
            int score = LangUtil.getPreferredTextLanguageScore(subs.get(i).getLang());
            if (score > bestScore) {
                bestIndex = i;
                bestScore = score;
            }
        }
        return bestIndex;
    }

    private static MediaItem.DrmConfiguration buildDrmConfig(Drm drm) {
        return drm == null ? null : new MediaItem.DrmConfiguration.Builder(drm.getUUID()).setMultiSession(!C.CLEARKEY_UUID.equals(drm.getUUID())).setForceDefaultLicenseUri(drm.isForceKey()).setLicenseRequestHeaders(drm.getHeader()).setLicenseUri(drm.getKey()).build();
    }

    private record SubtitleFlags(boolean hasExplicitFlags, int defaultIndex) {

        static SubtitleFlags create(List<Sub> subs) {
            if (subs.size() == 1) return new SubtitleFlags(false, C.INDEX_UNSET);
            if (hasExplicitFlags(subs)) return new SubtitleFlags(true, C.INDEX_UNSET);
            int preferredIndex = findPreferredSubtitleIndex(subs);
            return new SubtitleFlags(false, preferredIndex == C.INDEX_UNSET ? 0 : preferredIndex);
        }

        private static boolean hasExplicitFlags(List<Sub> subs) {
            for (Sub sub : subs) if (sub.getRawFlag() != 0) return true;
            return false;
        }

        int get(Sub sub, int index) {
            if (sub.getRawFlag() != 0) return sub.getFlag();
            if (hasExplicitFlags) return C.SELECTION_FLAG_AUTOSELECT;
            if (defaultIndex == C.INDEX_UNSET) return sub.getFlag();
            return index == defaultIndex ? C.SELECTION_FLAG_DEFAULT : C.SELECTION_FLAG_AUTOSELECT;
        }
    }
}
