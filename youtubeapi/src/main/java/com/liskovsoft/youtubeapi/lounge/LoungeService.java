package com.liskovsoft.youtubeapi.lounge;

import com.liskovsoft.mediaserviceinterfaces.RemoteControlService;
import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter.JsonPathTypeAdapter;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.youtubeapi.lounge.models.bind.ScreenIdV2;
import com.liskovsoft.youtubeapi.lounge.models.commands.CommandItem;
import com.liskovsoft.youtubeapi.lounge.models.commands.CommandList;
import com.liskovsoft.youtubeapi.lounge.models.commands.PlaylistParams;
import com.liskovsoft.youtubeapi.lounge.models.bind.PairingCodeV2;
import com.liskovsoft.youtubeapi.lounge.models.info.TokenInfo;
import com.liskovsoft.youtubeapi.lounge.models.info.TokenInfoList;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Request.Builder;
import okhttp3.Response;
import okhttp3.ResponseBody;
import retrofit2.Call;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class LoungeService {
    private static final String TAG = LoungeService.class.getSimpleName();
    private static final long TOKEN_ACTIVE_TIME_MS = 30 * 60 * 1_000;
    private static final long SECRET_RESET_COOLDOWN_MS = 10 * 60 * 1_000;
    private static LoungeService sInstance;
    private final BindManager mBindManager;
    private final InfoManager mInfoManager;
    private final CommandManager mCommandManager;
    private final JsonPathTypeAdapter<CommandList> mLineSkipAdapter;
    private String mScreenName;
    private String mLoungeToken;
    private String mDeviceId;
    private long mTokenInitTimeMs;
    private long mLastSecretResetMs;
    private String mScreenId;
    private String mScreenIdSecret;
    private String mSessionId;
    private String mGSessionId;
    private String mCtt;
    private String mPlaylistIndex;
    private String mPlaylistId;

    private LoungeService() {
        mBindManager = RetrofitHelper.create(BindManager.class);
        mInfoManager = RetrofitHelper.create(InfoManager.class);
        mCommandManager = RetrofitHelper.create(CommandManager.class);
        mLineSkipAdapter = RetrofitHelper.adaptJsonPathSkip(CommandList.class);
    }

    public static LoungeService instance() {
        if (sInstance == null) {
            sInstance = new LoungeService();
        }

        return sInstance;
    }

    public synchronized String getPairingCode() {
        initConstants();

        return getPairingCodeInt(true);
    }

    private String getPairingCodeInt(boolean allowRetry) {
        if (mLoungeToken == null || mScreenId == null) {
            return null;
        }

        Call<PairingCodeV2> pairingCodeWrapper = mBindManager.getPairingCodeV2(
                mLoungeToken,
                mScreenId,
                mScreenIdSecret,
                true,
                mScreenName,
                BindParams.ACCESS_TYPE,
                BindParams.APP,
                mDeviceId,
                BindParams.QR);
        retrofit2.Response<PairingCodeV2> response = RetrofitHelper.getResponse(pairingCodeWrapper);

        if (allowRetry && isInvalidSecret(response) && resetScreenIdIfAllowed()) {
            initConstants();
            return getPairingCodeInt(false);
        }

        if (response != null && !response.isSuccessful()) {
            throw new IllegalStateException(String.format("getPairingCode failed with HTTP %s", response.code()));
        }

        PairingCodeV2 pairingCode = response != null ? response.body() : null;

        mLoungeToken = null; // apply changes (restart the service)

        // Pairing code XXX-XXX-XXX-XXX
        return pairingCode != null ? pairingCode.getPairingCode() : null;
    }

    /**
     * Pairs a sender with this screen using a pairing code the sender generated, as sent in a DIAL launch request
     * ({@code pairingCode=...}). After this the sender joins the lounge of this screen.
     *
     * @return true if the code was accepted
     */
    public synchronized boolean registerPairingCode(String pairingCode) {
        return registerPairingCodeInt(pairingCode, true);
    }

    private boolean registerPairingCodeInt(String pairingCode, boolean allowRetry) {
        if (pairingCode == null || pairingCode.isEmpty()) {
            return false;
        }

        initConstants();

        if (mScreenId == null) {
            Log.e(TAG, "Can't register pairing code: no screen id");
            return false;
        }

        Call<Void> wrapper = mInfoManager.registerPairingCode(
                BindParams.ACCESS_TYPE,
                BindParams.APP,
                pairingCode,
                mScreenId,
                mScreenIdSecret,
                true,
                mScreenName,
                mDeviceId);
        retrofit2.Response<Void> response = RetrofitHelper.getResponse(wrapper);

        if (allowRetry && isInvalidSecret(response) && resetScreenIdIfAllowed()) {
            return registerPairingCodeInt(pairingCode, false);
        }

        boolean success = response != null && response.isSuccessful();
        if (success && !allowRetry) {
            mLoungeToken = null; // restart listener onto the new screenId
        }
        Log.d(TAG, "Register pairing code: %s", success ? "success" : "failure");
        return success;
    }

    /**
     * Process couldn't be stopped, only interrupted.
     */
    public void startListening(OnCommand callback) {
        // It's common to stream to be interrupted multiple times
        while (true) {
            try {
                initConstants();
                startListeningInt(callback);
                Thread.sleep(3_000); // fix too frequent request
            } catch (SocketTimeoutException e) {
                Log.e(TAG, "Connection hanged. Reconnecting...");
            } catch (InterruptedIOException e) {
                Log.e(TAG, "Oops. Stopping. Listening thread interrupted.");
                break;
            } catch (InterruptedException e) {
                Log.e(TAG, "Oops. Stopping. Listening thread interrupted.");
                break;
            } catch (NullPointerException e) {
                Log.e(TAG, "Oops. Stopping. Got NPE.");
                e.printStackTrace();
                break;
            } catch (Exception e) {
                Log.e(TAG, e.getMessage());
                // Continue to listen whichever is happening.
            }
        }
    }

    private synchronized void initConstants() {
        if (mScreenName == null) {
            mScreenName = String.format(
                    "%s (%s)",
                    Helpers.getUserDeviceName(GlobalPreferences.context()),
                    AppInfoHelpers.getAppLabel(GlobalPreferences.context())
            );
        }

        if (mLoungeToken == null || isTokenOutdated()) {
            fetchTokenInfo();
        }

        if (mDeviceId == null) {
            mDeviceId = MediaServiceData.instance().getDeviceId();
        }
    }

    private void startListeningInt(OnCommand callback) throws IOException {
        Log.d(TAG, "Opening session...");

        CommandList sessionInfos = getSessionBind();

        if (sessionInfos == null) {
            Log.e(TAG, "Can't open a session because it's empty. Expired lounge token or too frequent request?");
            mLoungeToken = null;
            return;
        }

        mSessionId = sessionInfos.getParam(CommandItem.TYPE_SESSION_ID);
        mGSessionId = sessionInfos.getParam(CommandItem.TYPE_G_SESSION_ID);

        Log.d(TAG, "SID: %s, gsessionid: %s", mSessionId, mGSessionId);

        String url = BindParams.createBindRpcUrl(
                mScreenName,
                mDeviceId,
                mLoungeToken,
                mScreenIdSecret,
                mSessionId,
                mGSessionId);
        Request request = new Builder().url(url).build();
        OkHttpClient.Builder builder = new OkHttpClient.Builder();

        // No command during one minute could be a sign of hanged connection.
        builder.readTimeout(60_000, TimeUnit.MILLISECONDS);

        OkHttpClient client = builder.build();

        Log.d(TAG, "Starting read session...");

        Response response = client.newCall(request).execute();

        if (!response.isSuccessful()) {
            Log.e(TAG, "Read session failed with HTTP %s", response.code());
            try (ResponseBody errorBody = response.body()) {
                if (response.code() == 403 && errorBody != null && isInvalidSecretBody(errorBody.string())) {
                    resetScreenIdIfAllowed();
                }
            } catch (IOException ignored) {
            }
            return;
        }

        InputStream in = response.body().byteStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in));
        String result = "";
        String line = "";

        // Skip initial commands: TYPE_SESSION_ID, TYPE_G_SESSION_ID, TYPE_LOUNGE_STATUS, TYPE_GET_NOW_PLAYING
        //processCommands(sessionInfos, callback);

        while((line = reader.readLine()) != null) {
            if (mLoungeToken == null) {
                // restart service
                break;
            }

            result += line + "\n";

            boolean isLastLine = line.equals("]") && !result.endsWith("\"noop\"]\n]\n");

            if (isLastLine) {
                Log.d(TAG, "New command: \n" + result);

                CommandList infos = toCommandInfos(result);

                processCommands(infos, callback);

                result = "";
            }
        }

        Log.d(TAG, "Closing session...");

        response.body().close();
    }

    private void processCommands(CommandList commandList, OnCommand callback) {
        for (CommandItem commandItem : commandList.getCommands()) {
            updateData(commandItem);
            callback.onCommand(commandItem);
        }
    }

    public void postStartPlaying(String videoId, long positionMs, long durationMs, int state) {
        Log.d(TAG, "Post nowPlaying id: %s, pos: %s, dur: %s...", videoId, positionMs, durationMs);
        //postCommand(
        //        CommandParams.getNowPlaying(videoId, positionMs, durationMs, CommandParams.STATE_IDLE, mCtt, mPlaylistId, mPlaylistIndex),
        //        createStateChange(positionMs, durationMs, toLoungeState(state))
        //);

        // Live stream fix (negative position)
        if (positionMs < 0) {
            positionMs = durationMs;
        }

        postCommand(CommandParams.getNowPlaying(videoId, positionMs, durationMs, toLoungeState(state), mCtt, mPlaylistId, mPlaylistIndex));
    }

    public void postStateChange(long positionMs, long durationMs, int state) {
        Map<String, String> stateChange = createStateChange(positionMs, durationMs, toLoungeState(state));
        postCommand(stateChange);
    }

    private Map<String, String> createStateChange(long positionMs, long durationMs, int state) {
        // Live stream fix (negative position)
        if (positionMs < 0) {
            //positionMs = Math.abs(positionMs);
            // Live stream has no duration, so we can set position to duration to avoid negative value.
            // In fact, if you want to keep the time on the phone consistent with the time on the TV,
            // you need to synchronize the duration every second; otherwise, the effect will be very poor, and the time will keep flickering.
            // So it's better to set the position directly to duration.
            // Anyway, there is no duration for live broadcasts, and the phone will directly display "live broadcasting" instead of showing the time.
            positionMs = durationMs;
        }

        Map<String, String> stateChange = null;

        if (durationMs > 0 && positionMs <= durationMs) {
            Log.d(TAG, "Post onStateChange pos: %s, dur: %s, state: %s...", positionMs, durationMs, state);

            stateChange = CommandParams.getOnStateChange(
                    positionMs,
                    durationMs,
                    state
            );
        }

        return stateChange;
    }

    public void postVolumeChange(int volume) {
        if (volume == -1) {
            return;
        }
        Log.d(TAG, "Post onVolumeChanged: %s...", volume);
        postCommand(CommandParams.getOnVolumeChanged(volume));
    }

    public void postSubtitleChange(String vssId, String languageCode) {
        vssId = vssId != null ? vssId.trim() : "";

        if (vssId.isEmpty()) {
            Log.d(TAG, "Post onSubtitleChange: cc off");
            postCommand(CommandParams.getOnSubtitlesTrackChanged(null, null));
        } else {
            Log.d(TAG, "Post onSubtitleChange: %s", languageCode);
            postCommand(CommandParams.getOnSubtitlesTrackChanged(vssId, languageCode));
        }
    }

    public synchronized void resetData() {
        MediaServiceData.instance().setScreenId(null);
        MediaServiceData.instance().setDeviceId(null);
        mScreenId = null;
        mScreenIdSecret = null;
        mLoungeToken = null;
    }

    private void postOnPrevNextChange() {
        if (!ServiceHelper.checkNonNull(mSessionId, mGSessionId)) {
            return;
        }

        Log.d(TAG, "Post onPrevNextChange...");

        postCommand(CommandParams.getOnPrevNextChange());
    }

    private void updateData(CommandItem info) {
        if (info != null && info.getPlaylistParams() != null) {
            PlaylistParams playlistData = info.getPlaylistParams();
            mCtt = playlistData.getCtt() != null ? playlistData.getCtt() : mCtt;
            mPlaylistIndex = playlistData.getPlaylistIndex() != null ? playlistData.getPlaylistIndex() : mPlaylistIndex;
            mPlaylistId = playlistData.getPlaylistId() != null ? playlistData.getPlaylistId() : mPlaylistId;
        }
    }

    private void fetchTokenInfo() {
        TokenInfo tokenInfo = null;
        ScreenIdV2 screenId = MediaServiceData.instance().getScreenId();

        if (screenId != null) {
            mScreenId = screenId.getScreenId();
            mScreenIdSecret = screenId.getScreenIdSecret();
        }

        if (mScreenId == null || mScreenIdSecret == null) {
            Call<ScreenIdV2> screenIdWrapper = mBindManager.createScreenIdV2();
            screenId = RetrofitHelper.get(screenIdWrapper);
            if (screenId != null) {
                mScreenId = screenId.getScreenId();
                mScreenIdSecret = screenId.getScreenIdSecret();
                MediaServiceData.instance().setScreenId(screenId);
            }
        }

        if (mScreenId != null) {
            Call<TokenInfoList> tokenInfoListWrapper = mInfoManager.getTokenInfo(mScreenId);
            TokenInfoList tokenInfoList = RetrofitHelper.get(tokenInfoListWrapper);

            if (tokenInfoList != null && tokenInfoList.getTokenInfos() != null) {
                tokenInfo = tokenInfoList.getTokenInfos().get(0);
            }
        }

        if (tokenInfo != null) {
            mLoungeToken = tokenInfo.getLoungeToken();
            mTokenInitTimeMs = System.currentTimeMillis();
        }
    }

    private CommandList getSessionBind() {
        return getSessionBindInt(true);
    }

    private CommandList getSessionBindInt(boolean allowRetry) {
        Call<CommandList> bindDataWrapper = mCommandManager.getSessionData(mScreenName, mDeviceId, mLoungeToken, mScreenIdSecret, 0);
        retrofit2.Response<CommandList> response = RetrofitHelper.getResponse(bindDataWrapper);

        if (allowRetry && isInvalidSecret(response) && resetScreenIdIfAllowed()) {
            initConstants();
            return getSessionBindInt(false);
        }

        return response != null && response.isSuccessful() ? response.body() : null;
    }

    private synchronized boolean resetScreenIdIfAllowed() {
        long now = System.currentTimeMillis();
        if (now - mLastSecretResetMs < SECRET_RESET_COOLDOWN_MS) {
            Log.w(TAG, "Skipping screenId reset (cooldown active)");
            return false;
        }

        Log.w(TAG, "Invalid/expired screenIdSecret detected; resetting screenId");
        mLastSecretResetMs = now;
        MediaServiceData.instance().setScreenId(null);
        mScreenId = null;
        mScreenIdSecret = null;
        mLoungeToken = null;
        mSessionId = null;
        mGSessionId = null;
        return true;
    }

    private static boolean isInvalidSecret(retrofit2.Response<?> response) {
        if (response == null || response.code() != 403 || response.errorBody() == null) {
            return false;
        }

        try {
            return isInvalidSecretBody(response.errorBody().string());
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isInvalidSecretBody(String body) {
        return body != null && body.toLowerCase(Locale.ROOT).contains("screen id secret");
    }

    private CommandList toCommandInfos(String result) {
        return mLineSkipAdapter.read(new ByteArrayInputStream(result.getBytes(Charset.forName("UTF-8"))));
    }

    @SafeVarargs
    private final void postCommand(Map<String, String>... commands) {
        if (!ServiceHelper.checkNonNull(mSessionId, mGSessionId)) {
            Log.e(TAG, "Can't send command. Error: mSessionId, mGSessionId is null");
            return;
        }

        Map<String, String> packaged = CommandParams.packageCommands(commands);

        if (packaged == null) {
            return;
        }

        Call<Void> wrapper = mCommandManager.postCommand(
                mScreenName, mDeviceId, mLoungeToken, mScreenIdSecret, mSessionId, mGSessionId, packaged);
        RetrofitHelper.get(wrapper);
    }

    private boolean isTokenOutdated() {
        return System.currentTimeMillis() - mTokenInitTimeMs > TOKEN_ACTIVE_TIME_MS;
    }

    public interface OnCommand {
        void onCommand(CommandItem info);
    }

    private int toLoungeState(int state) {
        switch (state) {
            case RemoteControlService.STATE_PLAYING:
                return CommandParams.STATE_PLAYING;
            case RemoteControlService.STATE_PAUSED:
                return CommandParams.STATE_PAUSED;
            default:
                return CommandParams.STATE_IDLE;
        }
    }
}
