package com.wodedianshi.tv;

import android.content.Context;

import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.Map;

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
        MediaItem.Builder builder = new MediaItem.Builder().setUri(uri);
        String mimeType = MediaFormatPolicy.inferMimeType(uri);
        if (mimeType != null) builder.setMimeType(mimeType);
        if (mediaId != null && !mediaId.trim().isEmpty()) builder.setMediaId(mediaId);
        return builder.build();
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
        return createVodPlayer(context, decoderFallback, null);
    }

    /** Creates an isolated VOD player whose HTTP headers belong to this title only. */
    public static ExoPlayer createVodPlayer(Context context, boolean decoderFallback,
                                            Map<String, String> requestHeaders) {
        Map<String, String> safeHeaders =
                new java.util.LinkedHashMap<>(VodRequestHeaders.sanitize(requestHeaders));
        String requestUserAgent = VodRequestHeaders.find(safeHeaders, "User-Agent");
        safeHeaders.entrySet().removeIf(entry ->
                "User-Agent".equalsIgnoreCase(entry.getKey()));
        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(requestUserAgent.isEmpty()
                        ? "Mozilla/5.0 MyTV/1.17" : requestUserAgent)
                .setDefaultRequestProperties(safeHeaders)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000);

        return new ExoPlayer.Builder(context, renderers(context, decoderFallback))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(context)
                        .setDataSourceFactory(httpFactory))
                .build();
    }
}
