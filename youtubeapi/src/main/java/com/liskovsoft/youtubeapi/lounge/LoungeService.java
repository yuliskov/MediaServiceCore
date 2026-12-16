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
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import retrofit2.Call;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LoungeService {
    private static final String TAG = LoungeService.class.getSimpleName();
    private static final long TOKEN_ACTIVE_TIME_MS = 30 * 60 * 1_000;
    private static final long MAX_RETRY_DELAY_MS = 30_000;
    // Index of a server message: [[12,["setPlaylist",{...}]]
    private static final Pattern ARRAY_ID = Pattern.compile("\\[(\\d+),\\[\"");
    private OkHttpClient mListenClient;
    private int mLastArrayId = -1;
    private static LoungeService sInstance;
    private final BindManager mBindManager;
    private final InfoManager mInfoManager;
    private final CommandManager mCommandManager;
    private final JsonPathTypeAdapter<CommandList> mLineSkipAdapter;
    private String mScreenName;
    private String mLoungeToken;
    private String mDeviceId;
    private long mTokenInitTimeMs;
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

    public String getPairingCode() {
        initConstants();

        return getPairingCodeInt();
    }

    private String getPairingCodeInt() {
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
        PairingCodeV2 pairingCode = RetrofitHelper.getWithErrors(pairingCodeWrapper);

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
    public boolean registerPairingCode(String pairingCode) {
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

        boolean success = response != null && response.isSuccessful();
        Log.d(TAG, "Register pairing code: %s", success ? "success" : "failure");
        return success;
    }

    /**
     * Process couldn't be stopped, only interrupted.
     */
    public void startListening(OnCommand callback) {
        // The server ends every read session after a while: the next one resumes the same session right away, so
        // nothing sent in between is lost. Only failures wait before retrying, longer each time.
        int failures = 0;

        while (true) {
            try {
                initConstants();
                failures = listen(callback) ? 0 : failures + 1;
            } catch (SocketTimeoutException e) {
                Log.e(TAG, "Connection hanged. Reconnecting...");
            } catch (InterruptedIOException e) {
                Log.e(TAG, "Oops. Stopping. Listening thread interrupted.");
                break;
            } catch (NullPointerException e) {
                Log.e(TAG, "Oops. Stopping. Got NPE.");
                e.printStackTrace();
                break;
            } catch (Exception e) {
                Log.e(TAG, e.getMessage());
                failures++;
                // Continue to listen whichever is happening.
            }

            if (failures > 0) {
                try {
                    Thread.sleep(Math.min(MAX_RETRY_DELAY_MS, 1_000L << Math.min(failures - 1, 5)));
                } catch (InterruptedException e) {
                    Log.e(TAG, "Oops. Stopping. Listening thread interrupted.");
                    break;
                }
            }
        }
    }

    private void initConstants() {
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

    /**
     * Reads one session's worth of commands. Opens a session first if there is none.
     *
     * @return false when the session couldn't be opened or was refused
     */
    private boolean listen(OnCommand callback) throws IOException {
        if (mLoungeToken == null) {
            Log.e(TAG, "No lounge token");
            mSessionId = null;
            return false;
        }

        if (mSessionId == null || mGSessionId == null) {
            if (!openSession()) {
                Log.e(TAG, "Can't open a session. Expired lounge token or too frequent request?");
                mSessionId = null;
                mLoungeToken = null;
                return false;
            }
        }

        // AID: the last message seen. The server sends again whatever came after it, also while no read was open.
        String url = BindParams.createBindRpcUrl(
                mScreenName,
                mDeviceId,
                mLoungeToken,
                mScreenIdSecret,
                mSessionId,
                mGSessionId,
                mLastArrayId);

        Log.d(TAG, "Starting read session (AID %s)...", mLastArrayId);

        try (Response response = getListenClient().newCall(new Request.Builder().url(url).build()).execute()) {
            if (!response.isSuccessful()) {
                // The session expired on the server (e.g. 400 Unknown SID) or the token is no longer valid
                Log.e(TAG, "Read session refused: HTTP %s. Opening a new session...", response.code());
                mSessionId = null;
                if (response.code() == 401 || response.code() == 403) {
                    mLoungeToken = null;
                }
                return false;
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(response.body().byteStream()));
            StringBuilder result = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                if (mLoungeToken == null) {
                    // restart service
                    mSessionId = null;
                    break;
                }

                result.append(line).append('\n');

                if (line.equals("]")) {
                    String chunk = result.toString();
                    result.setLength(0);
                    int count = updateLastArrayId(chunk);

                    if (count > countOccurrences(chunk, "[\"noop\"]")) { // skip keep-alive chunks
                        Log.d(TAG, "New command: \n" + chunk);
                        processCommands(toCommandInfos(chunk), callback);
                    }
                }
            }
        }

        Log.d(TAG, "Read session ended");

        return true;
    }

    private boolean openSession() throws IOException {
        Log.d(TAG, "Opening session...");

        HttpUrl url = HttpUrl.get(BindParams.BIND_DATA_URL).newBuilder()
                .addQueryParameter("name", mScreenName)
                .addQueryParameter("id", mDeviceId)
                .addQueryParameter("loungeIdToken", mLoungeToken)
                .addQueryParameter("screenIdSecret", mScreenIdSecret)
                .build();
        Request request = new Request.Builder().url(url).post(new FormBody.Builder().add("count", "0").build()).build();

        try (Response response = getListenClient().newCall(request).execute()) {
            if (!response.isSuccessful()) {
                Log.e(TAG, "Open session: HTTP %s", response.code());
                return false;
            }

            String body = response.body().string();
            CommandList sessionInfos = toCommandInfos(body);

            if (sessionInfos == null) {
                return false;
            }

            mSessionId = sessionInfos.getParam(CommandItem.TYPE_SESSION_ID);
            mGSessionId = sessionInfos.getParam(CommandItem.TYPE_G_SESSION_ID);
            // Skip initial commands: TYPE_SESSION_ID, TYPE_G_SESSION_ID, TYPE_LOUNGE_STATUS, TYPE_GET_NOW_PLAYING
            mLastArrayId = -1;
            updateLastArrayId(body);

            Log.d(TAG, "SID: %s, gsessionid: %s", mSessionId, mGSessionId);

            return mSessionId != null && mGSessionId != null;
        }
    }

    /**
     * @return how many messages the chunk has
     */
    private int updateLastArrayId(String chunk) {
        Matcher matcher = ARRAY_ID.matcher(chunk);
        int count = 0;

        while (matcher.find()) {
            count++;
            try {
                mLastArrayId = Math.max(mLastArrayId, Integer.parseInt(matcher.group(1)));
            } catch (NumberFormatException e) {
                // ignore
            }
        }

        return count;
    }

    private static int countOccurrences(String text, String part) {
        int count = 0;

        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) {
            count++;
        }

        return count;
    }

    private OkHttpClient getListenClient() {
        if (mListenClient == null) {
            // No command during one minute could be a sign of hanged connection.
            mListenClient = new OkHttpClient.Builder()
                    .connectTimeout(15_000, TimeUnit.MILLISECONDS)
                    .readTimeout(60_000, TimeUnit.MILLISECONDS)
                    .build();
        }

        return mListenClient;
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

    public void resetData() {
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
