package com.wodedianshi.tv;

/**
 * Converts the format actually selected by the existing Media3 player into
 * trustworthy playback-quality metadata. Catalogue labels are never inputs.
 */
public final class VodPlaybackQualityMonitor {
    private VodPlaybackQualityMonitor() {}

    public static VodVideoQualityPolicy.Profile fromMeasuredFormat(
            int width,int height,int colorTransfer,String codecName,float frameRate,
            long averageBitrate,long peakBitrate) {
        String transfer;
        switch(colorTransfer) {
            case 6: transfer="smpte2084"; break; // PQ / HDR10 family
            case 7: transfer="arib-std-b67"; break; // HLG
            case 3: transfer="sdr"; break;
            default: transfer="";
        }
        long bitrate=averageBitrate>0?averageBitrate:Math.max(0L,peakBitrate);
        return VodVideoQualityPolicy.fromMeasuredMetadata(width,height,transfer,
                codecName,frameRate,bitrate);
    }

    public static String describe(VodVideoQualityPolicy.Profile profile) {
        if(profile==null) return "未知画质";
        StringBuilder value=new StringBuilder(profile.resolutionLabel());
        switch(profile.dynamicRange) {
            case HDR10: value.append(" · HDR10"); break;
            case HDR10_PLUS: value.append(" · HDR10+"); break;
            case DOLBY_VISION: value.append(" · Dolby Vision"); break;
            case HLG: value.append(" · HLG"); break;
            case SDR: value.append(" · SDR"); break;
            default: value.append(" · 动态范围未知");
        }
        value.append(" · ").append(profile.codec.name());
        if(profile.width>0&&profile.height>0)
            value.append(" · ").append(profile.width).append('x').append(profile.height);
        if(profile.bitrate>0)value.append(" · ").append(profile.bitrate/1000).append(" kbps");
        return value.toString();
    }
}
