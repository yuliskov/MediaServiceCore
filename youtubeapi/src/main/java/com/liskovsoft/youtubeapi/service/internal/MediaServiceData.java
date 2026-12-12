package com.liskovsoft.youtubeapi.service.internal;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.youtubeapi.app.PoTokenGate;
import com.liskovsoft.youtubeapi.app.models.cached.AppInfoCached;
import com.liskovsoft.youtubeapi.app.models.cached.ClientDataCached;
import com.liskovsoft.youtubeapi.app.playerdata.PlayerExtractorCache;
import com.liskovsoft.youtubeapi.app.potokencloud.PoTokenResponse;

import java.util.UUID;

import io.reactivex.disposables.Disposable;

public class MediaServiceData {
    private static final String TAG = MediaServiceData.class.getSimpleName();
    private static final int FORMATS_NONE = 0;
    public static final int FORMATS_ALL = Integer.MAX_VALUE;
    public static final int FORMATS_ADAPTIVE = 1;
    public static final int FORMATS_URL = 1 << 1;
    public static final int FORMATS_EXTENDED_HLS = 1 << 2;
    public static final int CONTENT_NONE = 0;
    public static final int CONTENT_MIXES = 1;
    public static final int CONTENT_WATCHED_HOME = 1 << 1;
    public static final int CONTENT_WATCHED_SUBSCRIPTIONS = 1 << 2;
    public static final int CONTENT_SHORTS_HOME = 1 << 3;
    public static final int CONTENT_SHORTS_SEARCH = 1 << 4;
    public static final int CONTENT_WATCHED_WATCH_LATER = 1 << 5;
    public static final int CONTENT_SHORTS_SUBSCRIPTIONS = 1 << 6;
    public static final int CONTENT_SHORTS_HISTORY = 1 << 7;
    public static final int CONTENT_UPCOMING_CHANNEL = 1 << 8;
    public static final int CONTENT_UPCOMING_HOME = 1 << 9;
    public static final int CONTENT_SHORTS_TRENDING = 1 << 10;
    public static final int CONTENT_UPCOMING_SUBSCRIPTIONS = 1 << 11;
    public static final int CONTENT_STREAMS_SUBSCRIPTIONS = 1 << 12;
    public static final int CONTENT_SHORTS_CHANNEL = 1 << 13;
    public static final int CONTENT_SHORTS_NEWS = 1 << 14;
    public static final int CONTENT_SHORTS_ALL = CONTENT_SHORTS_HOME | CONTENT_SHORTS_SEARCH
            | CONTENT_SHORTS_SUBSCRIPTIONS | CONTENT_SHORTS_HISTORY | CONTENT_SHORTS_TRENDING
            | CONTENT_SHORTS_CHANNEL | CONTENT_SHORTS_NEWS;
    private static MediaServiceData sInstance;
    private String mScreenId;
    private String mDeviceId;
    private String mMusicScreenId;
    private String mMusicDeviceId;
    private String mOldAppVersion;
    private int mClientType;
    private String mVisitorCookie;
    private int mEnabledFormats;
    private int mHiddenContent;
    private Disposable mPersistAction;
    private MediaServiceCache mCachedPrefs;
    private GlobalPreferences mGlobalPrefs;
    private PoTokenResponse mPoToken;
    private AppInfoCached mAppInfo;
    private AppInfoCached mFailedAppInfo;
    private PlayerExtractorCache mPlayerExtractorCache;
    private PlayerExtractorCache mTclPlayerExtractorCache;
    private ClientDataCached mClientData;
    private boolean mIsMoreSubtitlesUnlocked;
    private boolean mIsLegacyUIEnabled;
    private boolean mIsSabrLiveEnabled;
    private String mKeptAuthHeader;
    private String mKeptTvPoToken;

    private static class MediaServiceCache extends SharedPreferencesBase {
        private static final String PREF_NAME = MediaServiceCache.class.getSimpleName();
        private static final String MEDIA_SERVICE_CACHE = "media_service_cache";

        public MediaServiceCache(Context context) {
            super(context, PREF_NAME, true);
        }

        public String getMediaServiceCache() {
            return getString(MEDIA_SERVICE_CACHE, null);
        }

        public void setMediaServiceCache(String cache) {
            putString(MEDIA_SERVICE_CACHE, cache);
        }
    }

    private MediaServiceData() {
        if (Helpers.isJUnitTest()) {
            Log.d(TAG, "JUnit test is running. Skipping data restore...");
            mEnabledFormats = FORMATS_ALL; // Debug
            mClientType = -1; // Required for testing
            return;
        }

        mGlobalPrefs = GlobalPreferences.sInstance;
        mCachedPrefs = new MediaServiceCache(mGlobalPrefs.getContext());

        restoreData();
        restoreCachedData();
    }

    @NonNull
    public static MediaServiceData instance() {
        if (sInstance == null) {
            if (GlobalPreferences.sInstance == null && !Helpers.isJUnitTest()) {
                throw new IllegalStateException("Can't init MediaServiceData. GlobalPreferences isn't initialized yet.");
            }
            sInstance = new MediaServiceData();
        }

        return sInstance;
    }

    public String getScreenId() {
        return mScreenId;
    }

    public void setScreenId(String screenId) {
        mScreenId = screenId;
        persistData();
    }

    /**
     * Unique per app instance
     */
    public String getDeviceId() {
        if (mDeviceId == null) {
            mDeviceId = UUID.randomUUID().toString();
            persistData();
        }

        return mDeviceId;
    }

    public void setDeviceId(String deviceId) {
        mDeviceId = deviceId;
        persistData();
    }

    public String getMusicScreenId() {
        return mMusicScreenId;
    }

    public void setMusicScreenId(String screenId) {
        mMusicScreenId = screenId;
        persistData();
    }

    public String getMusicDeviceId() {
        if (mMusicDeviceId == null) {
            mMusicDeviceId = UUID.randomUUID().toString();
            persistData();
        }

        return mMusicDeviceId;
    }

    public void setMusicDeviceId(String deviceId) {
        mMusicDeviceId = deviceId;
        persistData();
    }
    
    public int getClientType() {
        return mClientType;
    }

    public void setClientType(int clientType) {
        mClientType = clientType;
        persistData();
    }

    @Nullable
    public PlayerExtractorCache getPlayerExtractorCache() {
        return mPlayerExtractorCache;
    }

    public void setPlayerExtractorCache(PlayerExtractorCache playerCache) {
        mPlayerExtractorCache = playerCache;
        persistData();
    }

    @Nullable
    public PlayerExtractorCache getTclPlayerExtractorCache() {
        return mTclPlayerExtractorCache;
    }

    public void setTclPlayerExtractorCache(PlayerExtractorCache playerCache) {
        mTclPlayerExtractorCache = playerCache;
        persistData();
    }

    public String getVisitorCookie() {
        return mVisitorCookie;
    }

    public void setVisitorCookie(String visitorCookie) {
        mVisitorCookie = visitorCookie;
        persistData();
    }

    public boolean isFormatEnabled(int formats) {
        if (mEnabledFormats == FORMATS_NONE) {
            setFormatEnabled(FORMATS_ADAPTIVE, true);
        }

        return (mEnabledFormats & formats) == formats;
    }

    public void setFormatEnabled(int formats, boolean enable) {
        if (enable) {
            mEnabledFormats |= formats;
        } else {
            mEnabledFormats &= ~formats;
        }

        persistData();

        FormatInfoWrapper.invalidateCache();
    }

    public boolean isContentHidden(int content) {
        return (mHiddenContent & content) == content;
    }

    public void setContentHidden(int content, boolean hide) {
        if (hide) {
            mHiddenContent |= content;
        } else {
            mHiddenContent &= ~content;
        }

        persistData();
    }

    public PoTokenResponse getPoToken() {
        return mPoToken;
    }

    public void setPoToken(PoTokenResponse poToken) {
        mPoToken = poToken;

        persistData();
    }

    public AppInfoCached getAppInfo() {
        return mAppInfo;
    }

    public void setAppInfo(AppInfoCached appInfo) {
        if (Helpers.equals(mAppInfo, appInfo)) {
            return;
        }

        mAppInfo = appInfo;

        persistData();
    }

    public AppInfoCached getFailedAppInfo() {
        return mFailedAppInfo;
    }

    public void setFailedAppInfo(AppInfoCached appInfo) {
        if (Helpers.equals(mFailedAppInfo, appInfo)) {
            return;
        }

        mFailedAppInfo = appInfo;

        persistData();
    }

    public ClientDataCached getClientData() {
        return mClientData;
    }

    public void setClientData(ClientDataCached clientData) {
        mClientData = clientData;

        persistData();
    }

    public boolean isMoreSubtitlesUnlocked() {
        return mIsMoreSubtitlesUnlocked;
    }

    public void setMoreSubtitlesUnlocked(boolean unlock) {
        mIsMoreSubtitlesUnlocked = unlock;
        persistData();

        FormatInfoWrapper.invalidateCache();
    }

    public boolean isPotSupported() {
        return PoTokenGate.isPotSupported();
    }

    public boolean isLegacyUIEnabled() {
        return mIsLegacyUIEnabled;
    }

    public void setLegacyUIEnabled(boolean enable) {
        mIsLegacyUIEnabled = enable;

        persistData();
    }

    public boolean isSabrLiveEnabled() {
        return mIsSabrLiveEnabled;
    }

    public void setSabrLiveEnabled(boolean enable) {
        mIsSabrLiveEnabled = enable;
        persistData();
    }

    /**
     * The authorization header a run made, for the next one (see KeptTokens)
     */
    public String getKeptAuthHeader() {
        return mKeptAuthHeader;
    }

    public void setKeptAuthHeader(String keptAuthHeader) {
        mKeptAuthHeader = keptAuthHeader;

        persistData();
    }

    /**
     * The TV client's poToken a run made, for the next one (see KeptTokens)
     */
    public String getKeptTvPoToken() {
        return mKeptTvPoToken;
    }

    public void setKeptTvPoToken(String keptTvPoToken) {
        mKeptTvPoToken = keptTvPoToken;

        persistData();
    }

    private void restoreData() {
        String data = mGlobalPrefs.getMediaServiceData();

        String[] split = Helpers.splitData(data);

        String appVersion = AppInfoHelpers.getAppVersionName(mGlobalPrefs.getContext());

        // null for ScreenItem
        mScreenId = Helpers.parseStr(split, 1);
        mDeviceId = Helpers.parseStr(split, 2);
        //String lastPlayerUrl = AppConstants.playerUrls.get(0); // fallback url for nfunc extractor
        mOldAppVersion = Helpers.parseStr(split, 3);
        mClientType = Helpers.parseInt(split, 4, -1);
        //mSkipAuth = Helpers.parseBoolean(split, 5);
        // entries here moved to the cache
        mEnabledFormats = Helpers.parseInt(split, 11, FORMATS_ADAPTIVE);
        // null
        mPoToken = Helpers.parseItem(split, 14, PoTokenResponse::fromString);
        mAppInfo = Helpers.parseItem(split, 15, AppInfoCached::fromString);
        //mPlayerData = Helpers.parseItem(split, 16, PlayerDataCached::fromString);
        mClientData = Helpers.parseItem(split, 17, ClientDataCached::fromString);
        mHiddenContent = Helpers.parseInt(split, 18,
                CONTENT_SHORTS_SUBSCRIPTIONS | CONTENT_SHORTS_HISTORY | CONTENT_SHORTS_NEWS | CONTENT_UPCOMING_HOME);
        mIsMoreSubtitlesUnlocked = Helpers.parseBoolean(split, 19);
        //mIsPremiumFixEnabled = Helpers.parseBoolean(split, 20);
        mVisitorCookie = Helpers.parseStr(split, 21);
        //mIsLegacyUIEnabled = Helpers.parseBoolean(split, 23);
        mFailedAppInfo = Helpers.parseItem(split, 24, AppInfoCached::fromString);
        mIsLegacyUIEnabled = Helpers.parseBoolean(split, 25);
        mIsSabrLiveEnabled = Helpers.parseBoolean(split, 26);
        mKeptAuthHeader = Helpers.parseStr(split, 27);
        mKeptTvPoToken = Helpers.parseStr(split, 28);
        mMusicScreenId = Helpers.parseStr(split, 29);
        mMusicDeviceId = Helpers.parseStr(split, 30);

        boolean isAppUpdated = mOldAppVersion != null && !Helpers.equals(mOldAppVersion, appVersion);

        if (isAppUpdated) {
            resetSensitiveData();
        }

        mOldAppVersion = appVersion;
    }

    private void restoreCachedData() {
        String cache = mCachedPrefs.getMediaServiceCache();

        String[] split = Helpers.splitData(cache);
        
        mPlayerExtractorCache = Helpers.parseItem(split, 11, PlayerExtractorCache::fromString);
        mTclPlayerExtractorCache = Helpers.parseItem(split, 12, PlayerExtractorCache::fromString);
    }

    private void persistDataInt() {
        if (mGlobalPrefs == null) {
            return;
        }

        mGlobalPrefs.setMediaServiceData(
                Helpers.mergeData(null, mScreenId, mDeviceId, mOldAppVersion,
                        mClientType, null, null, null, null, null,
                        null, mEnabledFormats, null, null, mPoToken, mAppInfo,
                        null, mClientData, mHiddenContent, mIsMoreSubtitlesUnlocked,
                        null, mVisitorCookie, null, null, mFailedAppInfo, mIsLegacyUIEnabled,
                        mIsSabrLiveEnabled, mKeptAuthHeader, mKeptTvPoToken,
                        mMusicScreenId, mMusicDeviceId));
    }

    private void persistCachedDataInt() {
        if (mCachedPrefs == null) {
            return;
        }

        mCachedPrefs.setMediaServiceCache(
                Helpers.mergeData(null, null, null, null, null, null,
                        null, null, null, null, null, mPlayerExtractorCache, mTclPlayerExtractorCache));
    }

    public void persistNow() {
        RxHelper.disposeActions(mPersistAction);

        mPersistAction = RxHelper.runAsync(() -> { persistDataInt(); persistCachedDataInt(); });
    }

    private void persistData() {
        RxHelper.disposeActions(mPersistAction);

        // Improve memory usage by merging multiple persist requests
        mPersistAction = RxHelper.runAsync(() -> { persistDataInt(); persistCachedDataInt(); }, 5_000);
    }

    private void resetSensitiveData() {
        mClientType = -1;
        mFailedAppInfo = null;
    }
}
