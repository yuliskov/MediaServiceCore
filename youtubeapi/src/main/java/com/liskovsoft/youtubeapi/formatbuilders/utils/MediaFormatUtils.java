package com.liskovsoft.youtubeapi.formatbuilders.utils;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.sharedutils.helpers.Helpers;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MediaFormatUtils {
    public static final String MIME_WEBM_AUDIO = "audio/webm";
    public static final String MIME_WEBM_VIDEO = "video/webm";
    public static final String MIME_MP4_AUDIO = "audio/mp4";
    public static final String MIME_MP4_VIDEO = "video/mp4";
    /**
     * MOD: A video's picture formats end within this of each other (KHoHFKaZhmE: VP9 at 254.712 s, H.264 at 254.754 s); one that ends sooner
     * is cut short (see #getCutShort)
     */
    private static final int MAX_END_DIFFERENCE_MS = 2_000;
    private static final Pattern CODECS_PATTERN = Pattern.compile(".*codecs=\\\"(.*)\\\"");

    public static boolean isDash(MediaFormat format) {
        if (format.getITag() == null) {
            return false;
        }

        if (format.getGlobalSegmentList() != null) {
            return true;
        }

        String id = format.getITag();

        return Helpers.isDash(id);
    }

    public static boolean checkMediaUrl(MediaFormat format) {
        return format != null && format.getUrl() != null;
    }

    public static String extractMimeType(MediaFormat format) {
        if (format.getGlobalSegmentList() != null) {
            return format.getMimeType();
        }

        String codecs = extractCodecs(format);

        if (codecs.startsWith("vorbis") ||
                codecs.startsWith("opus")) {
            return MIME_WEBM_AUDIO;
        }

        if (codecs.startsWith("vp9") ||
                codecs.startsWith("vp09")) {
            return MIME_WEBM_VIDEO;
        }

        if (codecs.startsWith("mp4a") ||
                codecs.startsWith("ec-3") ||
                codecs.startsWith("ac-3")) {
            return MIME_MP4_AUDIO;
        }

        if (codecs.startsWith("avc") ||
                codecs.startsWith("av01")) {
            return MIME_MP4_VIDEO;
        }

        return null;
    }

    public static String extractCodecs(MediaFormat format) {
        // input example: video/mp4;+codecs="avc1.640033"
        Matcher matcher = CODECS_PATTERN.matcher(format.getMimeType());
        matcher.find();
        return matcher.group(1);
    }

    /**
     * The picture formats that end MAX_END_DIFFERENCE_MS or more before the video's longest one: YouTube has formats of a codec that stop
     * short of the video. DWKAC7K4 #1: all eight AV1 formats of KHoHFKaZhmE end at 244.68 s, its VP9 and H.264 at 254.71 s. The picture
     * stopped there while the sound went on, and a resume past it waited 21 s for a segment the server doesn't have. Compared with the
     * other picture formats, not with the sound, which often goes on longer. The longest isn't one much past the video's length, a
     * bogus one (see MediaItemFormatInfo#getMediaDurationMs). None for a live stream, whose formats have no length.
     *
     * @param lengthSeconds the video's (see MediaItemFormatInfo#getLengthSeconds)
     */
    public static Set<MediaFormat> getCutShort(List<MediaFormat> formats, String lengthSeconds) {
        long lengthMs = Helpers.parseLong(lengthSeconds) * 1_000;

        if (formats == null || lengthMs <= 0) {
            return Collections.emptySet();
        }

        int longestMs = -1;

        for (MediaFormat format : formats) {
            if (isVideo(format.getMimeType()) && format.getApproxDurationMs() <= lengthMs + 1_000) {
                longestMs = Math.max(longestMs, format.getApproxDurationMs());
            }
        }

        Set<MediaFormat> result = Collections.newSetFromMap(new IdentityHashMap<>());

        for (MediaFormat format : formats) {
            if (isVideo(format.getMimeType()) && format.getApproxDurationMs() > 0
                    && longestMs - format.getApproxDurationMs() >= MAX_END_DIFFERENCE_MS) {
                result.add(format);
            }
        }

        return result;
    }

    public static boolean isLiveMedia(MediaFormat format) {
        return isLiveMedia(format.getUrl());
    }

    public static boolean isLiveMedia(String url) {
        return url.contains("live=1") || url.contains("yt_live_broadcast");
    }

    public static boolean isAudio(String mimeType) {
        return Helpers.startsWith(mimeType, "audio");
    }

    public static boolean isVideo(String mimeType) {
        return Helpers.startsWith(mimeType, "video");
    }
}
