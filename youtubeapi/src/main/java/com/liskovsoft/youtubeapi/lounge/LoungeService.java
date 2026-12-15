package com.liskovsoft.youtubeapi.lounge;

import com.liskovsoft.mediaserviceinterfaces.RemoteControlService;
import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter.JsonPathTypeAdapter;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.youtubeapi.lounge.models.bind.ScreenId;
import com.liskovsoft.youtubeapi.lounge.models.commands.CommandItem;
import com.liskovsoft.youtubeapi.lounge.models.commands.CommandList;
import com.liskovsoft.youtubeapi.lounge.models.commands.PlaylistParams;
import com.liskovsoft.youtubeapi.lounge.models.info.PairingCodeV2;
import com.liskovsoft.youtubeapi.lounge.models.info.TokenInfo;
import com.liskovsoft.youtubeapi.lounge.models.info.TokenInfoList;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Request.Builder;
import okhttp3.Response;
import retrofit2.Call;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class LoungeService {
    private static final String TAG = LoungeService.class.getSimpleName();
    private static final long TOKEN_ACTIVE_TIME_MS = 30 * 60 * 1_000;
    private static LoungeService sInstance;
    private final BindManager mBindManager;
    private final InfoManager mInfoManager;
    private final CommandManager mCommandManager;
    private final JsonPathTypeAdapter<CommandList> mLineSkipAdapter;
    private String mScreenName;
    private volatile String mLoungeToken;
    private String mDeviceId;
    private long mTokenInitTimeMs;
    private String mScreenId;
    private String mScreenSecret;
    private String mSessionId;
    private String mGSessionId;
    private String mCtt;
    private String mPlaylistIndex;
    private String[] mQueueIds;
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
                mScreenName,
                BindParams.ACCESS_TYPE,
                BindParams.APP,
                mDeviceId,
                BindParams.QR,
                BindParams.pairingIdentity(mScreenId, mScreenSecret));
        PairingCodeV2 pairingCode = RetrofitHelper.get(pairingCodeWrapper);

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

        if (mScreenId == null || mScreenSecret == null || mLoungeToken == null) {
            Log.e(TAG, "Can't register pairing code: no screen id");
            return false;
        }

        Call<Void> wrapper = mInfoManager.registerPairingCode(
                BindParams.ACCESS_TYPE,
                BindParams.APP,
                pairingCode,
                mScreenId,
                mScreenName,
                mDeviceId,
                BindParams.pairingIdentity(mScreenId, mScreenSecret));
        retrofit2.Response<Void> response = RetrofitHelper.getResponse(wrapper);

        boolean success = response != null && response.isSuccessful();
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
                Log.e(TAG, "Lounge connection failed: %s", e.getClass().getSimpleName());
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
            mLoungeToken = null;
            TokenInfo screen = getTokenInfo();

            if (screen != null) {
                mScreenId = screen.getScreenId();
                mLoungeToken = screen.getLoungeToken();
                mTokenInitTimeMs = System.currentTimeMillis();
            }
        }

        if (mDeviceId == null) {
            mDeviceId = MediaServiceData.instance().getDeviceId();
        }
    }

    private void startListeningInt(OnCommand callback) throws IOException {
        if (mLoungeToken == null) {
            return;
        }

        Log.d(TAG, "Opening session...");

        CommandList sessionInfos = getSessionBind();

        if (sessionInfos == null || sessionInfos.getParam(CommandItem.TYPE_SESSION_ID) == null ||
                sessionInfos.getParam(CommandItem.TYPE_G_SESSION_ID) == null) {
            Log.e(TAG, "Missing Lounge session identifiers");
            mLoungeToken = null;
            return;
        }

        mSessionId = sessionInfos.getParam(CommandItem.TYPE_SESSION_ID);
        mGSessionId = sessionInfos.getParam(CommandItem.TYPE_G_SESSION_ID);

        String url = BindParams.createBindRpcUrl(
                mScreenName,
                mDeviceId,
                mLoungeToken,
                mScreenSecret,
                mSessionId,
                mGSessionId);
        Request request = new Builder().url(url).build();
        OkHttpClient.Builder builder = new OkHttpClient.Builder();

        // No command during one minute could be a sign of hanged connection.
        builder.readTimeout(60_000, TimeUnit.MILLISECONDS);

        OkHttpClient client = builder.build();

        Log.d(TAG, "Starting read session...");

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                Log.e(TAG, "Lounge stream HTTP %s", response.code());
                return;
            }
            InputStream in = response.body().byteStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in));
            String result = "";
            String line;

            // Reconcile once without replaying buffered playback commands.
            notifySessionReady(sessionInfos, callback);

            while((line = reader.readLine()) != null) {
                if (mLoungeToken == null) {
                    // restart service
                    break;
                }

                result += line + "\n";

                boolean isLastLine = line.equals("]") && !result.endsWith("\"noop\"]\n]\n");

                if (isLastLine) {
                    CommandList infos = toCommandInfos(result);

                    processCommands(infos, callback);

                    result = "";
                }
            }
        } finally {
            Log.d(TAG, "Closing session...");
        }
    }

    private static void notifySessionReady(CommandList initial, OnCommand callback) {
        CommandItem ready = null;
        for (CommandItem item : initial.getCommands()) {
            if (item == null) continue;
            if (CommandItem.TYPE_GET_NOW_PLAYING.equals(item.getType())) {
                callback.onCommand(item);
                return;
            }
            if (CommandItem.TYPE_G_SESSION_ID.equals(item.getType())) ready = item;
        }
        if (ready != null) callback.onCommand(ready);
    }

    private void processCommands(CommandList commandList, OnCommand callback) {
        if (commandList == null || commandList.getCommands() == null) return;
        for (CommandItem commandItem : commandList.getCommands()) {
            if (commandItem == null || commandItem.getType() == null) continue;
            updateData(commandItem);
            callback.onCommand(commandItem);
        }
    }

    public void postStartPlaying(String videoId, long positionMs, long durationMs, int state) {
        Log.d(TAG, "Reporting playback: video=%s, state=%s", videoId != null, state);
        Map<String, String> snapshot;
        synchronized (this) {
            if (videoId == null) {
                // Do not attach a previous playlist, index or tracking token to an empty player.
                snapshot = CommandParams.getNowPlaying(null, 0, 0, CommandParams.STATE_PAUSED, null, null, null);
            } else {
                String index = currentIndex(videoId, mQueueIds, mPlaylistIndex);
                long position = positionMs < 0 ? durationMs : positionMs;
                snapshot = CommandParams.getNowPlaying(videoId, position, durationMs, toLoungeState(state),
                        mCtt, mPlaylistId, index);
            }
        }
        postCommand(snapshot);
    }

    static String currentIndex(String id, String[] ids, String fallback) {
        if (ids == null || ids.length == 0) return fallback;
        int found = -1;
        for (int i = 0; i < ids.length; i++) {
            if (!id.equals(ids[i])) continue;
            if (found >= 0) {
                // A duplicate is ambiguous unless the sender already selected one occurrence.
                for (int j = 0; j < ids.length; j++) {
                    if (String.valueOf(j).equals(fallback) && id.equals(ids[j])) return fallback;
                }
                return null;
            }
            found = i;
        }
        return found < 0 ? null : String.valueOf(found);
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

        if (state == CommandParams.STATE_PAUSED && durationMs > 0 && positionMs > durationMs) {
            positionMs = durationMs;
        }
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
        mScreenId = mScreenSecret = mSessionId = mGSessionId = mDeviceId = null;
        mCtt = mPlaylistIndex = mPlaylistId = null;
        mQueueIds = null;
        MediaServiceData.instance().setScreenIdentity(null, null);
        MediaServiceData.instance().setDeviceId(null);
        mLoungeToken = null;
    }

    private void postOnPrevNextChange() {
        if (!ServiceHelper.checkNonNull(mSessionId, mGSessionId, mLoungeToken, mScreenSecret)) {
            return;
        }

        Log.d(TAG, "Post onPrevNextChange...");

        postCommand(CommandParams.getOnPrevNextChange());
    }

    private synchronized void updateData(CommandItem info) {
        boolean replace = CommandItem.TYPE_SET_PLAYLIST.equals(info.getType());
        if (!replace && !CommandItem.TYPE_UPDATE_PLAYLIST.equals(info.getType())) return;
        PlaylistParams data = info.getPlaylistParams();
        if (data == null) return;
        String list = data.getPlaylistId();
        boolean reset = replace || (list != null && !list.isEmpty() && !list.equals(mPlaylistId));
        if (reset || data.getCtt() != null) mCtt = data.getCtt();
        if (reset || data.getPlaylistIndex() != null) mPlaylistIndex = data.getPlaylistIndex();
        if (reset || (list != null && !list.isEmpty())) mPlaylistId = list;
        String[] ids = data.getVideoIds();
        if (reset || ids != null) mQueueIds = ids;
        Log.d(TAG, "Queue snapshot: replace=%s, size=%s", replace, ids == null ? -1 : ids.length);
    }

    private TokenInfo getTokenInfo() {
        MediaServiceData data = MediaServiceData.instance();
        String id = data.getScreenId();
        String secret = data.getScreenSecret();

        // A pre-migration ID has no matching secret. Never combine it with a new secret.
        if (id == null || id.isEmpty() || secret == null || secret.isEmpty()) {
            ScreenId identity = RetrofitHelper.get(mInfoManager.createScreenId());
            if (identity == null || !identity.isComplete()) {
                return null;
            }
            id = identity.getScreenId();
            secret = identity.getSecret();
            data.setScreenIdentity(id, secret);
        }

        TokenInfoList tokens = RetrofitHelper.get(mInfoManager.getTokenInfo(id));
        if (tokens == null || tokens.getTokenInfos() == null || tokens.getTokenInfos().isEmpty()) {
            return null;
        }
        TokenInfo token = tokens.getTokenInfos().get(0);
        if (token == null || !id.equals(token.getScreenId()) || token.getLoungeToken() == null) {
            return null;
        }
        mScreenSecret = secret;
        return token;
    }

    private CommandList getSessionBind() {
        Call<CommandList> bindDataWrapper = mCommandManager.getSessionData(mScreenName, mDeviceId, mLoungeToken, mScreenSecret, 0);

        return RetrofitHelper.get(bindDataWrapper);
    }

    private CommandList toCommandInfos(String result) {
        return mLineSkipAdapter.read(new ByteArrayInputStream(result.getBytes(Charset.forName("UTF-8"))));
    }

    @SafeVarargs
    private final void postCommand(Map<String, String>... commands) {
        if (!ServiceHelper.checkNonNull(mSessionId, mGSessionId, mLoungeToken, mScreenSecret)) {
            Log.e(TAG, "Cannot send a command without an active Lounge session");
            return;
        }

        Map<String, String> packaged = CommandParams.packageCommands(commands);

        if (packaged == null) {
            return;
        }

        Call<Void> wrapper = mCommandManager.postCommand(
                mScreenName, mDeviceId, mLoungeToken, mScreenSecret, mSessionId, mGSessionId, packaged);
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
