package com.liskovsoft.mediaserviceinterfaces.data;

public interface MediaSubtitle {
    String getBaseUrl();
    boolean isTranslatable();
    String getLanguageCode();
    String getVssId();
    String getName();
    String getMimeType();
    String getCodecs();
    String getType();

    /**
     * In the language the video was made in: its uploaded subtitles in that language, else its auto-generated ones of its own audio (not
     * a dub's). One of a video's at most, none when its language isn't known. Never a translation.
     */
    default boolean isOriginal() {
        return false;
    }

    /**
     * In the language the video was made in, as #isOriginal, for the auto-generated subtitles: its auto-generated ones of its own audio
     * (not a dub's), else its uploaded ones in that language. One of a video's at most, none when its language isn't known. Never a
     * translation.
     */
    default boolean isOriginalAuto() {
        return false;
    }

    /**
     * The auto-generated subtitles of an auto-dubbed audio track: the transcript of the dub, which YouTube names "English
     * (auto-generated)" as it does the video's own. Never a translation.
     */
    default boolean isAutoDub() {
        return false;
    }
}
