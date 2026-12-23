package com.wodedianshi.tv;

import android.content.Context;

import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

/**
 * Centralizes player construction while keeping live and VOD network/buffer
 * policies intentionally separate. Playback listeners and lifecycle remain
 * owned by MainActivity.
 */
@UnstableApi
public final class PlaybackPlayerFactory {
    private PlaybackPlayerFactory() {}

    /**
     * Builds the same correctly typed MediaItem for both live and VOD.
     * Unknown/progressive containers deliberately retain Media3 extractor
     * sniffing; only unambiguous streaming formats receive an explicit MIME.
     * RTSP is routed by URI scheme when the Media3 RTSP module is present.
     * SmoothStreaming manifests are routed by their explicit MIME hint.
     */
    public static MediaItem buildMediaItem(String uri, String mediaId) {
        return buildMediaItem(uri, mediaId, null);
    }

    /** Uses a validated CatVod manifest hint before falling back to URL sniffing. */
    public static MediaItem buildMediaItem(String uri, String mediaId, String formatHint) {
        MediaItem.Builder builder = new MediaItem.Builder().setUri(uri);
        String mimeType = MediaFormatPolicy.inferMimeType(uri, formatHint);
        if (mimeType != null) builder.setMimeType(mimeType);
        if (mediaId != null && !mediaId.trim().isEmpty()) builder.setMediaId(mediaId);
        return builder.build();
    }

    /** Builds a MediaItem with validated CatVod subtitles and optional DRM license metadata. */
    public static MediaItem buildMediaItem(String uri, String mediaId, String formatHint,
                                           java.util.List<VodSpiderProtocol.Subtitle> subtitles) {
        return buildMediaItem(uri, mediaId, formatHint, subtitles, null);
    }

    public static MediaItem buildMediaItem(String uri, String mediaId, String formatHint,
                                           java.util.List<VodSpiderProtocol.Subtitle> subtitles,
                                           VodSpiderProtocol.DrmInfo drm) {
        MediaItem.Builder builder = new MediaItem.Builder().setUri(uri);
        String mimeType = MediaFormatPolicy.inferMimeType(uri, formatHint);
        if (mimeType != null) builder.setMimeType(mimeType);
        if (mediaId != null && !mediaId.trim().isEmpty()) builder.setMediaId(mediaId);
        if (subtitles != null && !subtitles.isEmpty()) {
            java.util.ArrayList<MediaItem.SubtitleConfiguration> tracks = new java.util.ArrayList<>();
            for (VodSpiderProtocol.Subtitle subtitle : subtitles) {
                if (subtitle == null || !SourceSelectionPolicy.isHttpUrl(subtitle.url)
                        || subtitle.mimeType == null || subtitle.mimeType.isEmpty()) continue;
                MediaItem.SubtitleConfiguration.Builder track =
                        new MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(subtitle.url))
                                .setMimeType(subtitle.mimeType);
                if (subtitle.language != null && !subtitle.language.isEmpty())
                    track.setLanguage(subtitle.language);
                if (subtitle.name != null && !subtitle.name.isEmpty())
                    track.setLabel(subtitle.name);
                int selectionFlags = 0;
                if ((subtitle.flag & 1) != 0)
                    selectionFlags |= androidx.media3.common.C.SELECTION_FLAG_DEFAULT;
                if ((subtitle.flag & 2) != 0)
                    selectionFlags |= androidx.media3.common.C.SELECTION_FLAG_FORCED;
                if ((subtitle.flag & 4) != 0)
                    selectionFlags |= androidx.media3.common.C.SELECTION_FLAG_AUTOSELECT;
                if (selectionFlags != 0) track.setSelectionFlags(selectionFlags);
                tracks.add(track.build());
            }
            if (!tracks.isEmpty()) builder.setSubtitleConfigurations(tracks);
        }
        if (drm != null) {
            MediaItem.DrmConfiguration configuration = buildDrmConfiguration(drm);
            if (configuration != null) builder.setDrmConfiguration(configuration);
        }
        return builder.build();
    }

    /**
     * CatVod key is a license URL for network DRM. Static ClearKey JSON needs a
     * LocalMediaDrmCallback and is deliberately rejected here rather than being
     * misinterpreted as a URL or silently playing encrypted media without keys.
     */
    static MediaItem.DrmConfiguration buildDrmConfiguration(VodSpiderProtocol.DrmInfo drm) {
        if (drm == null) return null;
        String type = drm.type == null ? "" : drm.type.trim().toLowerCase(java.util.Locale.ROOT);
        java.util.UUID uuid;
        if ("widevine".equals(type)) {
            uuid = androidx.media3.common.C.WIDEVINE_UUID;
        } else if ("playready".equals(type)) {
            uuid = androidx.media3.common.C.PLAYREADY_UUID;
        } else if ("clearkey".equals(type) || "clear_key".equals(type)) {
            uuid = androidx.media3.common.C.CLEARKEY_UUID;
        } else {
            throw new IllegalArgumentException("Unsupported CatVod DRM type: " + type);
        }
        String key = drm.key == null ? "" : drm.key.trim();
        if (!SourceSelectionPolicy.isHttpUrl(key)) {
            throw new IllegalArgumentException("CatVod DRM requires an HTTP(S) license URL; static ClearKey JSON is not supported yet");
        }
        MediaItem.DrmConfiguration.Builder configuration =
                new MediaItem.DrmConfiguration.Builder(uuid).setLicenseUri(key);
        if (drm.headers != null && !drm.headers.isEmpty())
            configuration.setLicenseRequestHeaders(drm.headers);
        configuration.setForceDefaultLicenseUri(drm.forceKey);
        return configuration.build();
    }

    private static DefaultRenderersFactory renderers(Context context, boolean decoderFallback) {
        return new DefaultRenderersFactory(context)
                .setEnableDecoderFallback(decoderFallback);
    }

    public static ExoPlayer createLivePlayer(Context context, boolean decoderFallback) {
        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36 MyTV/1.3")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000);

        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(12000, 30000, 1500, 3000)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();

        return new ExoPlayer.Builder(context, renderers(context, decoderFallback))
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(context)
                        .setDataSourceFactory(httpFactory))
                .build();
    }

    public static ExoPlayer createVodPlayer(Context context, boolean decoderFallback) {
        return createVodPlayer(context, decoderFallback, java.util.Collections.emptyMap());
    }

    public static ExoPlayer createVodPlayer(Context context, boolean decoderFallback,
                                             java.util.Map<String, String> requestHeaders) {
        // Media3 applies setUserAgent() after default request properties. When a
        // Spider supplied its own User-Agent, do not let this fallback overwrite it.
        String userAgent = VodRequestHeaders.containsHeader(requestHeaders, "User-Agent")
                ? null : "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36 MyTV/1.3";
        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000);
        if (requestHeaders != null && !requestHeaders.isEmpty()) {
            httpFactory.setDefaultRequestProperties(requestHeaders);
        }

        return new ExoPlayer.Builder(context, renderers(context, decoderFallback))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(context)
                        .setDataSourceFactory(httpFactory))
                .build();
    }
}
