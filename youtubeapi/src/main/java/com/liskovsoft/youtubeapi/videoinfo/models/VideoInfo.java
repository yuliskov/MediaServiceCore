package com.liskovsoft.youtubeapi.videoinfo.models;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryString;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryStringFactory;
import com.liskovsoft.googlecommon.common.converters.jsonpath.JsonPath;
import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.googlecommon.common.models.V2.TextItem;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.videoinfo.models.formats.AdaptiveVideoFormat;
import com.liskovsoft.youtubeapi.videoinfo.models.formats.RegularVideoFormat;

import java.util.ArrayList;
import java.util.List;

public class VideoInfo {
    private static final String PARAM_EVENT_ID = "ei";
    private static final String PARAM_VM = "vm";
    private static final String PARAM_OF = "of";
    private static final String STATUS_OK = "OK";
    /**
     * Of an unplayable one whose status doesn't say why (see #getUnplayableCause, #isPostLiveSabrOnly)
     */
    public static final String UNPLAYABLE_POST_LIVE_SABR_ONLY = "post_live_sabr_only";
    private static final String STATUS_UNPLAYABLE = "UNPLAYABLE";
    private static final String STATUS_ERROR = "ERROR";
    private static final String STATUS_OFFLINE = "LIVE_STREAM_OFFLINE";
    private static final String STATUS_LOGIN_REQUIRED = "LOGIN_REQUIRED";
    private static final String STATUS_AGE_CHECK_REQUIRED = "AGE_CHECK_REQUIRED";
    private static final String STATUS_AGE_VERIFICATION_REQUIRED = "AGE_VERIFICATION_REQUIRED";
    private static final String STATUS_CONTENT_CHECK_REQUIRED = "CONTENT_CHECK_REQUIRED";
    /**
     * The offer of a video only the channel's members watch, now or before everyone else (members only, members first), to an account
     * that isn't one: "Join this channel…"
     */
    private static final String OFFER_MEMBERS = "sponsors_only_video";

    @JsonPath("$.streamingData.formats[*]")
    private List<RegularVideoFormat> mRegularFormats;

    @JsonPath("$.streamingData.adaptiveFormats[*]")
    private List<AdaptiveVideoFormat> mAdaptiveFormats;

    //@JsonPath("$.playabilityStatus.paygatedQualitiesMetadata.restrictedAdaptiveFormats[*]")
    private List<AdaptiveVideoFormat> mRestrictedFormats;

    @JsonPath("$.captions.playerCaptionsTracklistRenderer.captionTracks[*]")
    private List<CaptionTrack> mCaptionTracks;

    @JsonPath("$.captions.playerCaptionsTracklistRenderer.translationLanguages[*]")
    private List<TranslationLanguage> mTranslationLanguages;

    @JsonPath("$.captions.playerCaptionsTracklistRenderer.audioTracks[*]")
    private List<CaptionAudioTrack> mCaptionAudioTracks;

    @JsonPath("$.captions.playerCaptionsTracklistRenderer.defaultAudioTrackIndex")
    private int mDefaultAudioTrackIndex = -1;

    public static class CaptionAudioTrack {
        @JsonPath("$.defaultCaptionTrackIndex")
        private int mDefaultCaptionTrackIndex = -1;

        @JsonPath("$.audioTrackId")
        private String mAudioTrackId;

        public int getDefaultCaptionTrackIndex() {
            return mDefaultCaptionTrackIndex;
        }

        public String getAudioTrackId() {
            return mAudioTrackId;
        }
    }

    @JsonPath("$.streamingData.hlsManifestUrl")
    private String mHlsManifestUrl;

    @JsonPath("$.playbackTracking.videostatsWatchtimeUrl.baseUrl")
    private String mVideoStatsWatchTimeUrl;

    @JsonPath("$.streamingData.dashManifestUrl")
    private String mDashManifestUrl;

    @JsonPath("$.videoDetails")
    private VideoDetails mVideoDetails;

    @JsonPath("$.playbackTracking.videostatsPlaybackUrl.baseUrl")
    private String mPlaybackUrl;

    @JsonPath("$.playbackTracking.videostatsWatchtimeUrl.baseUrl")
    private String mWatchTimeUrl;

    @JsonPath("$.playabilityStatus.status")
    private String mPlayabilityStatus;

    @JsonPath("$.playabilityStatus.reason")
    private String mPlayabilityReason;

    @JsonPath("$.playabilityStatus.playableInEmbed")
    private boolean mIsPlayableInEmbed;

    @JsonPath("$.playabilityStatus.errorScreen.playerErrorMessageRenderer.subreason")
    private TextItem mPlayabilityDescription;

    /**
     * Of one refused for the viewer's age: why (1 seen). Not translated, unlike the reason, and not in a bot check's answer, which has
     * the same status (LOGIN_REQUIRED).
     */
    @JsonPath("$.playabilityStatus.desktopLegacyAgeGateReason")
    private int mAgeGateReason;

    @JsonPath({"$.storyboards.playerStoryboardSpecRenderer.spec",
               "$.storyboards.playerLiveStoryboardSpecRenderer.spec",
    })
    private String mStoryboardSpec;

    @JsonPath("$.playabilityStatus.errorScreen.playerLegacyDesktopYpcTrailerRenderer.trailerVideoId")
    private String mTrailerVideoId;

    /**
     * Of what the video is sold with, when it isn't played: {@link #OFFER_MEMBERS} for a members' one. Not translated, unlike the reason.
     */
    @JsonPath("$.playabilityStatus.errorScreen.playerLegacyDesktopYpcOfferRenderer.offerId")
    private String mOfferId;

    @JsonPath("$.microformat.playerMicroformatRenderer.liveBroadcastDetails.startTimestamp")
    private String mStartTimestamp;

    @JsonPath("$.microformat.playerMicroformatRenderer.uploadDate")
    private String mUploadDate;

    @JsonPath("$.playerConfig.audioConfig.loudnessDb")
    private float mLoudnessDb;

    @JsonPath("$.paidContentOverlay.paidContentOverlayRenderer.text")
    private TextItem mPaidContentText;

    @JsonPath("$.streamingData.serverAbrStreamingUrl")
    private String mServerAbrStreamingUrl; // SABR format url

    @JsonPath("$.playerConfig.mediaCommonConfig.mediaUstreamerRequestConfig.videoPlaybackUstreamerConfig")
    private String mVideoPlaybackUstreamerConfig; // SABR config

    @JsonPath("$.endscreen.endscreenRenderer.elements[*].endscreenElementRenderer")
    private List<EndScreenElement> mEndScreenElements;

    // Set when the response has an end screen, even one without cards
    @JsonPath("$.endscreen.endscreenRenderer.startMs")
    private String mEndScreenStartMs;

    // Values used in tracking actions
    private String mEventId;
    private String mVisitorMonitoringData;
    private String mOfParam;

    private long mStartTimeMs;
    private int mStartSegmentNum;
    private long mStartSegmentTimeUs = -1;
    private int mSegmentDurationUs;
    private boolean mIsStreamSeekable;
    private List<CaptionTrack> mMergedCaptionTracks;
    private boolean mIsAuth;
    private String mPoToken;
    private String mVisitorCookie;
    private AppClient mClient;
    private VideoUrlHolder mUrlHolder;

    public List<AdaptiveVideoFormat> getAdaptiveFormats() {
        return mAdaptiveFormats;
    }

    public List<RegularVideoFormat> getRegularFormats() {
        return mRegularFormats;
    }

    public List<AdaptiveVideoFormat> getRestrictedFormats() {
        return mRestrictedFormats;
    }

    public String getHlsManifestUrl() {
        return mHlsManifestUrl;
    }

    public String getVideoStatsWatchTimeUrl() {
        return mVideoStatsWatchTimeUrl;
    }

    public List<CaptionTrack> getCaptionTracks() {
        return mergeCaptionTracks();
    }

    public List<CaptionTrack> getRawCaptionTracks() {
        return mCaptionTracks;
    }

    public void mergeRawCaptionTracks(List<CaptionTrack> extraTracks) {
        if (extraTracks == null || extraTracks.isEmpty()) {
            return;
        }

        if (mCaptionTracks == null) {
            mCaptionTracks = new ArrayList<>(extraTracks);
            mMergedCaptionTracks = null;
            return;
        }

        boolean added = false;
        for (CaptionTrack extra : extraTracks) {
            if (extra == null) {
                continue;
            }
            boolean exists = false;
            for (CaptionTrack existing : mCaptionTracks) {
                if (existing == null) {
                    continue;
                }
                if (existing.getVssId() != null && existing.getVssId().equalsIgnoreCase(extra.getVssId())) {
                    exists = true;
                    break;
                }
                if (existing.getVssId() == null && extra.getVssId() == null
                        && Helpers.equals(existing.getLanguageCode(), extra.getLanguageCode())
                        && existing.isAutogenerated() == extra.isAutogenerated()) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                mCaptionTracks.add(extra);
                added = true;
            }
        }

        if (added) {
            mMergedCaptionTracks = null;
        }
    }

    public void setCaptionTracks(List<CaptionTrack> tracks) {
        mMergedCaptionTracks = tracks;
    }

    public List<TranslationLanguage> getTranslationLanguages() {
        return mTranslationLanguages;
    }

    public void setTranslationLanguages(List<TranslationLanguage> translationLanguages) {
        mTranslationLanguages = translationLanguages;
    }

    public String getDashManifestUrl() {
        return mDashManifestUrl;
    }

    public void setDashManifestUrl(String dashManifestUrl) {
        mDashManifestUrl = dashManifestUrl;
    }

    public void setHlsManifestUrl(String hlsManifestUrl) {
        mHlsManifestUrl = hlsManifestUrl;
    }

    public void setStoryboardSpec(String storyboardSpec) {
        mStoryboardSpec = storyboardSpec;
    }

    public VideoDetails getVideoDetails() {
        return mVideoDetails;
    }

    public String getEventId() {
        parseTrackingParams();

        return mEventId;
    }

    public String getVisitorMonitoringData() {
        parseTrackingParams();

        return mVisitorMonitoringData;
    }

    public String getOfParam() {
        parseTrackingParams();

        return mOfParam;
    }

    public String getPlaybackUrl() {
        return mPlaybackUrl;
    }

    public String getWatchTimeUrl() {
        return mWatchTimeUrl;
    }

    public boolean isRent() {
        return isUnplayable() && getTrailerVideoId() != null;
    }

    public boolean isUnplayable() {
        return isUnknownRestricted() || isVisibilityRestricted() || isAgeRestricted() || isPostLiveSabrOnly();
    }

    /**
     * Why it's unplayable when its status doesn't say (OK): the check that judged it so. Null when the status says it, or it's
     * playable.
     */
    @Nullable
    public String getUnplayableCause() {
        if (isUnknownRestricted() || isVisibilityRestricted() || isAgeRestricted()) {
            return null;
        }

        return isPostLiveSabrOnly() ? UNPLAYABLE_POST_LIVE_SABR_ONLY : null;
    }

    /**
     * A stream that ended minutes ago and isn't processed yet: its formats are only the SABR URL's, still the live stream's segments
     * (no index range). Neither a live stream for SABR (the player's live timeline) nor a video (no segment durations): untried, so
     * another client's answer is taken, as for any SABR-only answer of a live or finished stream before 2026-11-15. A finished
     * stream's (an index range, seen up to 12 h long and 4 h after its end) and a live one's play over SABR.
     */
    private boolean isPostLiveSabrOnly() {
        if (isLive() || !isLiveContent() || mAdaptiveFormats == null || mAdaptiveFormats.isEmpty()) {
            return false;
        }

        AdaptiveVideoFormat format = mAdaptiveFormats.get(0);

        return format.isBroken() && format.getIndex() == null;
    }

    /**
     * Video cannot be embedded
     */
    public boolean isEmbedRestricted() {
        return !mIsPlayableInEmbed;
    }

    /**
     * Reason of unavailability unknown or we received a temporal ban
     */
    public boolean isUnknownRestricted() {
        return ServiceHelper.atLeastOneEquals(mPlayabilityStatus, STATUS_UNPLAYABLE);
    }

    /**
     * Only the channel's members watch it, and the account isn't one (or the client didn't send it): no client plays it then
     */
    public boolean isMembersOnly() {
        return OFFER_MEMBERS.equals(mOfferId);
    }

    /**
     * Refused for the viewer's age (the account's, or none signed in): it won't play for them in a while either. Unlike
     * #isAgeRestricted, not a bot check (see #mAgeGateReason).
     */
    public boolean isAgeGated() {
        return mAgeGateReason > 0;
    }

    /**
     * Removed or hidden by the user
     */
    public boolean isVisibilityRestricted() {
        return ServiceHelper.atLeastOneEquals(mPlayabilityStatus, STATUS_ERROR);
    }

    /**
     * Age restricted video
     */
    public boolean isAgeRestricted() {
        return ServiceHelper.atLeastOneEquals(mPlayabilityStatus, STATUS_LOGIN_REQUIRED, STATUS_AGE_CHECK_REQUIRED, STATUS_CONTENT_CHECK_REQUIRED);
    }

    public boolean isExtendedHlsFormatsBroken() {
        return !isLive() && getHlsManifestUrl() == null && isAdaptiveFullHD();
    }

    //public boolean hasExtendedHlsFormats() {
    //    if (!isLive() && getHlsManifestUrl() != null && isAdaptiveFullHD()) {
    //        long uploadTimeMs = DateHelper.toUnixTimeMs(getUploadDate());
    //        // Extended formats may not work during 3 days after publication
    //        return uploadTimeMs > 0 && System.currentTimeMillis() - uploadTimeMs > 4*24*60*60*1_000;
    //    }
    //
    //    return false;
    //}

    public boolean hasExtendedHlsFormats() {
        // Need upload date check?
        // Extended formats may not work up to 3 days after publication.
        return !isLive() && getHlsManifestUrl() != null && isAdaptiveFullHD();
    }

    public boolean containsAdaptiveVideoInfo() {
        if (getAdaptiveFormats() == null || isPostLiveSabrOnly()) {
            return false;
        }

        boolean result = false;

        for (AdaptiveVideoFormat format : getAdaptiveFormats()) {
            String mimeType = format.getMimeType();
            if (mimeType != null && mimeType.startsWith("video/")) {
                result = true;
                break;
            }
        }

        return result;
    }

    public boolean containsRegularVideoInfo() {
        if (getRegularFormats() == null) {
            return false;
        }

        boolean result = false;

        for (RegularVideoFormat format : getRegularFormats()) {
            String mimeType = format.getMimeType();
            if (mimeType != null && mimeType.startsWith("video/")) {
                result = true;
                break;
            }
        }

        return result;
    }

    public boolean isStoryboardBroken() {
        return !isLive() && getStoryboardSpec() == null && (containsAdaptiveVideoInfo() || containsRegularVideoInfo());
    }

    public boolean isLive() {
        return getVideoDetails() != null && getVideoDetails().isLive();
    }

    public boolean isLiveContent() {
        return getVideoDetails() != null && getVideoDetails().isLiveContent();
    }

    public boolean hasSubtitles() {
        return mCaptionTracks != null;
    }

    public String getPlayabilityReason() {
        return Helpers.toString(ServiceHelper.createInfo(mPlayabilityReason, mPlayabilityDescription));
    }

    public String getStoryboardSpec() {
        return mStoryboardSpec;
    }

    public String getTrailerVideoId() {
        return mTrailerVideoId;
    }

    public String getStartTimestamp() {
        return mStartTimestamp;
    }

    public String getUploadDate() {
        return mUploadDate;
    }

    public long getStartTimeMs() {
        return mStartTimeMs;
    }

    public int getStartSegmentNum() {
        return mStartSegmentNum;
    }

    public int getSegmentDurationUs() {
        return mSegmentDurationUs;
    }

    /**
     * See DashInfo#getStartSegmentTimeUs
     */
    public long getStartSegmentTimeUs() {
        return mStartSegmentTimeUs;
    }

    public float getLoudnessDb() {
        return mLoudnessDb;
    }

    public boolean isStreamSeekable() {
        return mIsStreamSeekable;
    }

    public boolean isHfr() {
        return mDashManifestUrl != null && mDashManifestUrl.contains("/hfr/all");
    }

    public String getPaidContentText() {
        return mPaidContentText != null ? Helpers.toString(mPaidContentText.getText()) : null;
    }

    public String getServerAbrStreamingUrl() {
        return getUrlHolder().getUrl();
    }

    public String getVideoPlaybackUstreamerConfig() {
        return mVideoPlaybackUstreamerConfig;
    }

    /**
     * The cards over the end of the video. A web client and the TV one send them whenever the video has them (TV without the links,
     * which it can't open): their response without them means none (empty). Another client's (e.g. iOS) without them tells nothing
     * (null): they're asked of the web client apart (see VideoInfoService#getEndScreen).
     */
    @Nullable
    public List<EndScreenElement> getEndScreen() {
        if (mEndScreenElements != null) {
            return mEndScreenElements;
        }

        if (mEndScreenStartMs != null || isEndScreenClient(mClient)) {
            return new ArrayList<>();
        }

        return null;
    }

    /**
     * Sends the end screen whenever the video has one: seen of TV (7.x) on the emulator, 2026-11-13
     */
    private static boolean isEndScreenClient(@Nullable AppClient client) {
        return client != null && (client.isWebClient() || client == AppClient.TV || client == AppClient.TV_LEGACY);
    }

    /**
     * Sync live data
     */
    public void sync(DashInfo dashInfo) {
        if (dashInfo == null) {
            return;
        }

        mSegmentDurationUs = dashInfo.getSegmentDurationUs();
        mStartTimeMs = dashInfo.getStartTimeMs();
        mStartSegmentNum = dashInfo.getStartSegmentNum();
        mStartSegmentTimeUs = dashInfo.getStartSegmentTimeUs();
        mIsStreamSeekable = dashInfo.isSeekable();
    }

    public void setAuth(boolean auth) {
        mIsAuth = auth;
    }

    public boolean isAuth() {
        return mIsAuth;
    }

    private void parseTrackingParams() {
        boolean parseDone = mEventId != null || mVisitorMonitoringData != null;

        if (!parseDone && mWatchTimeUrl != null) {
            UrlQueryString queryString = UrlQueryStringFactory.parse(mWatchTimeUrl);

            mEventId = queryString.get(PARAM_EVENT_ID);
            mVisitorMonitoringData = queryString.get(PARAM_VM);
            mOfParam = queryString.get(PARAM_OF);
        }
    }

    private List<CaptionTrack> mergeCaptionTracks() {
        if (mMergedCaptionTracks == null) {
            mMergedCaptionTracks = mCaptionTracks != null ? new ArrayList<>(mCaptionTracks) : new ArrayList<>();

            if (!Helpers.isNullOrEmpty(mTranslationLanguages) && !Helpers.isNullOrEmpty(mCaptionTracks)) {
                CaptionTrack originTrack = findOriginTrack(mCaptionTracks);
                String originBaseLang = getBaseLanguage(originTrack != null ? originTrack.getLanguageCode() : null);

                for (TranslationLanguage language : mTranslationLanguages) {
                    if (language == null || language.getLanguageCode() == null) {
                        continue;
                    }
                    String transBaseLang = getBaseLanguage(language.getLanguageCode());
                    // NEVER translate into the origin track's own language!
                    // This eliminates the weird monstrosity where "English" was auto-translated into "English",
                    // and avoids HTTP 403 Forbidden errors when requesting timedtext with identical tlang.
                    if (!originBaseLang.isEmpty() && originBaseLang.equalsIgnoreCase(transBaseLang)) {
                        continue;
                    }
                    mMergedCaptionTracks.add(new TranslatedCaptionTrack(originTrack, language));
                }
            }
        }

        return mMergedCaptionTracks;
    }

    private static String getBaseLanguage(String lang) {
        if (lang == null) {
            return "";
        }
        int idx = lang.indexOf('-');
        if (idx != -1) {
            lang = lang.substring(0, idx);
        }
        idx = lang.indexOf('_');
        if (idx != -1) {
            lang = lang.substring(0, idx);
        }
        return lang.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * We need auto sub because the lang param doesn't contain country name (e.g. en instead of en-US)<br/>
     * This needed to exclude already translated tracks later in {@link TranslatedCaptionTrack}<br/>
     * Auto-dubbed videos have an extra auto sub per dub (e.g. a.de-DE for the de-DE.10 audio), sorted by the localized name
     * Skipped or the translations will be made from the dub transcript
     */
    private CaptionTrack findOriginTrack(List<CaptionTrack> captionTracks) {
        // 1. Prefer YouTube's designated default caption track for the default audio track
        // (avoids picking an auto-dubbed ASR track like Arabic on multi-audio videos)
        if (mCaptionAudioTracks != null && mDefaultAudioTrackIndex >= 0 && mDefaultAudioTrackIndex < mCaptionAudioTracks.size()) {
            CaptionAudioTrack defaultAudioTrack = mCaptionAudioTracks.get(mDefaultAudioTrackIndex);
            if (defaultAudioTrack != null) {
                int defaultCaptionIdx = defaultAudioTrack.getDefaultCaptionTrackIndex();
                if (defaultCaptionIdx >= 0 && defaultCaptionIdx < captionTracks.size()) {
                    CaptionTrack defaultTrack = captionTracks.get(defaultCaptionIdx);
                    if (defaultTrack != null && defaultTrack.isTranslatable()) {
                        return defaultTrack;
                    }
                }
            }
        }

        // 2. Match the original audio track language from adaptive formats
        String originalAudioLang = findOriginalAudioBaseLanguage();
        if (originalAudioLang != null) {
            CaptionTrack manualFallback = null;
            for (CaptionTrack track : captionTracks) {
                if (track != null && originalAudioLang.equals(getBaseLanguage(track.getLanguageCode()))) {
                    if (track.isAutogenerated() && track.isTranslatable()) {
                        return track;
                    }
                    if (manualFallback == null && track.isTranslatable()) {
                        manualFallback = track;
                    }
                }
            }
            if (manualFallback != null) {
                return manualFallback;
            }
        }

        List<String> dubbedLanguages = getAutoDubbedLanguages();
        CaptionTrack result = null;

        for (CaptionTrack track : captionTracks) {
            if (track.isAutogenerated()) {
                if (result == null) {
                    result = track;
                }

                if (!track.isDubTranscript() && !Helpers.containsIgnoreCase(dubbedLanguages, track.getLanguageCode())) {
                    result = track;
                    break;
                }
            }
        }

        return result != null ? result : captionTracks.get(0);
    }

    private String findOriginalAudioBaseLanguage() {
        if (mAdaptiveFormats == null) {
            return null;
        }

        for (AdaptiveVideoFormat format : mAdaptiveFormats) {
            if (format != null && format.getMimeType() != null && format.getMimeType().startsWith("audio/")) {
                String lang = format.getLanguage();
                if (lang != null && lang.toLowerCase(java.util.Locale.ROOT).contains("original")) {
                    int parenIdx = lang.indexOf(" (");
                    String code = parenIdx != -1 ? lang.substring(0, parenIdx) : lang;
                    String base = getBaseLanguage(code);
                    if (!base.isEmpty()) {
                        return base;
                    }
                }
            }
        }

        return null;
    }

    private List<String> getAutoDubbedLanguages() {
        List<String> result = new ArrayList<>();

        if (mAdaptiveFormats == null) {
            return result;
        }

        for (AdaptiveVideoFormat format : mAdaptiveFormats) {
            String audioTrackId = format.getAudioTrackId();

            if (format.isAutoDubbed() && audioTrackId != null) {
                result.add(YouTubeHelper.extractLang(audioTrackId));
            }
        }

        return result;
    }

    private boolean isAdaptiveFullHD() {
        return getAdaptiveFormats() != null && !getAdaptiveFormats().isEmpty() && "1080p".equals(getAdaptiveFormats().get(0).getQualityLabel());
    }

    /**
     * TODO: remove when SABR parser will be fixed
     */
    private boolean isAdaptiveFormatsBroken() {
        // NOTE: live SABR formats are experimental
        if (mAdaptiveFormats == null || mAdaptiveFormats.isEmpty() || MediaServiceData.instance().isSabrLiveEnabled()) {
            return false;
        }

        // Reportedly, live SABR formats do not work on some accounts
        return mAdaptiveFormats.get(0).isBroken() && isLive();
    }


    public String getPoToken() {
        return mPoToken;
    }

    public void setPoToken(String poToken) {
        mPoToken = poToken;
    }

    public String getVisitorCookie() {
        return mVisitorCookie;
    }

    public void setVisitorCookie(String cookie) {
        mVisitorCookie = cookie;
    }

    public AppClient getClient() {
        return mClient;
    }

    public void setClient(AppClient client) {
        mClient = client;
    }

    public VideoUrlHolder getUrlHolder() {
        if (mUrlHolder == null) {
            mUrlHolder = new VideoUrlHolder(mServerAbrStreamingUrl, null, null);
        }

        return mUrlHolder;
    }
}
