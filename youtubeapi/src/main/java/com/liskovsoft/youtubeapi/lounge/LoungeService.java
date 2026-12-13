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
    private final Object mCallbackLock = new Object();
    private final LoungeSession mYoutubeSession = new LoungeSession(RemoteControlService.THEME_YOUTUBE);
    private final LoungeSession mMusicSession = new LoungeSession(RemoteControlService.THEME_MUSIC);
    private volatile LoungeSession mActiveSession = mYoutubeSession;
    private volatile String mScreenName;

    private static class LoungeSession {
        final String mTheme;
        volatile String mLoungeToken;
        String mDeviceId;
        long mTokenInitTimeMs;
        String mScreenId;
        String mSessionId;
        String mGSessionId;
        String mCtt;
        String mPlaylistIndex;
        String mPlaylistId;
        boolean mHasRemote;

        LoungeSession(String theme) {
            mTheme = theme;
        }

        boolean isMusic() {
            return RemoteControlService.THEME_MUSIC.equals(mTheme);
        }

        boolean isTokenOutdated() {
            return System.currentTimeMillis() - mTokenInitTimeMs > TOKEN_ACTIVE_TIME_MS;
        }
    }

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
        return getPairingCode(RemoteControlService.THEME_YOUTUBE);
    }

    public String getPairingCode(String theme) {
        LoungeSession session = getSession(theme);
        initConstants(session);

        return getPairingCodeInt(session);
    }

    private String getPairingCodeInt(LoungeSession session) {
        if (session.mLoungeToken == null || session.mScreenId == null) {
            return null;
        }

        Call<PairingCodeV2> pairingCodeWrapper = mBindManager.getPairingCodeV2(
                session.mLoungeToken,
                session.mScreenId,
                mScreenName,
                BindParams.ACCESS_TYPE,
                BindParams.APP,
                session.mDeviceId,
                BindParams.QR);
        PairingCodeV2 pairingCode = RetrofitHelper.get(pairingCodeWrapper);

        session.mLoungeToken = null; // apply changes (restart the service)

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
        return registerPairingCode(pairingCode, RemoteControlService.THEME_YOUTUBE);
    }

    public boolean registerPairingCode(String pairingCode, String theme) {
        if (pairingCode == null || pairingCode.isEmpty()) {
            return false;
        }

        LoungeSession session = getSession(theme);
        initConstants(session);

        if (session.mScreenId == null) {
            Log.e(TAG, "Can't register pairing code: no screen id");
            return false;
        }

        Call<Void> wrapper = mInfoManager.registerPairingCode(
                BindParams.ACCESS_TYPE,
                BindParams.APP,
                pairingCode,
                session.mScreenId,
                mScreenName,
                session.mDeviceId);
        retrofit2.Response<Void> response = RetrofitHelper.getResponse(wrapper);

        boolean success = response != null && response.isSuccessful();
        if (success) {
            switchActiveSession(session);
        }
        Log.d(TAG, "Register pairing code (%s): %s", session.mTheme, success ? "success" : "failure");
        return success;
    }

    /**
     * Process couldn't be stopped, only interrupted.
     */
    public void startListening(OnCommand callback) {
        Thread musicThread = new Thread(() -> listenLoop(mMusicSession, callback), "LoungeMusic");
        musicThread.setDaemon(true);
        musicThread.start();

        try {
            listenLoop(mYoutubeSession, callback);
        } finally {
            musicThread.interrupt();
        }
    }

    private void listenLoop(LoungeSession session, OnCommand callback) {
        // It's common to stream to be interrupted multiple times
        while (true) {
            try {
                initConstants(session);
                startListeningInt(session, callback);
                Thread.sleep(3_000); // fix too frequent request
            } catch (SocketTimeoutException e) {
                Log.e(TAG, "Connection hanged (%s). Reconnecting...", session.mTheme);
            } catch (InterruptedIOException e) {
                Log.e(TAG, "Oops. Stopping (%s). Listening thread interrupted.", session.mTheme);
                break;
            } catch (InterruptedException e) {
                Log.e(TAG, "Oops. Stopping (%s). Listening thread interrupted.", session.mTheme);
                break;
            } catch (NullPointerException e) {
                Log.e(TAG, "Oops. Stopping (%s). Got NPE.", session.mTheme);
                e.printStackTrace();
                break;
            } catch (Exception e) {
                Log.e(TAG, e.getMessage());
                // Continue to listen whichever is happening.
            }
        }
    }

    private void initConstants(LoungeSession session) {
        synchronized (session) {
            if (mScreenName == null) {
                mScreenName = String.format(
                        "%s (%s)",
                        Helpers.getUserDeviceName(GlobalPreferences.context()),
                        AppInfoHelpers.getAppLabel(GlobalPreferences.context())
                );
            }

            if (session.mLoungeToken == null || session.isTokenOutdated()) {
                TokenInfo screen = getTokenInfo(session);

                if (screen != null) {
                    session.mLoungeToken = screen.getLoungeToken();
                    session.mScreenId = screen.getScreenId();
                    session.mTokenInitTimeMs = System.currentTimeMillis();
                }
            }

            if (session.mDeviceId == null) {
                session.mDeviceId = session.isMusic()
                        ? MediaServiceData.instance().getMusicDeviceId()
                        : MediaServiceData.instance().getDeviceId();
            }
        }
    }

    private void startListeningInt(LoungeSession session, OnCommand callback) throws IOException {
        Log.d(TAG, "Opening session (%s)...", session.mTheme);

        CommandList sessionInfos = getSessionBind(session);

        if (sessionInfos == null) {
            Log.e(TAG, "Can't open a session (%s) because it's empty. Expired lounge token or too frequent request?", session.mTheme);
            session.mLoungeToken = null;
            return;
        }

        session.mSessionId = sessionInfos.getParam(CommandItem.TYPE_SESSION_ID);
        session.mGSessionId = sessionInfos.getParam(CommandItem.TYPE_G_SESSION_ID);

        Log.d(TAG, "SID (%s): %s, gsessionid: %s", session.mTheme, session.mSessionId, session.mGSessionId);

        String url = BindParams.createBindRpcUrl(
                session.mTheme,
                mScreenName,
                session.mDeviceId,
                session.mLoungeToken,
                session.mSessionId,
                session.mGSessionId);
        Request request = new Builder().url(url).build();
        OkHttpClient.Builder builder = new OkHttpClient.Builder();

        // No command during one minute could be a sign of hanged connection.
        builder.readTimeout(60_000, TimeUnit.MILLISECONDS);

        OkHttpClient client = builder.build();

        Log.d(TAG, "Starting read session (%s)...", session.mTheme);

        Response response = client.newCall(request).execute();

        InputStream in = response.body().byteStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in));
        String result = "";
        String line = "";

        // Skip initial commands: TYPE_SESSION_ID, TYPE_G_SESSION_ID, TYPE_LOUNGE_STATUS, TYPE_GET_NOW_PLAYING
        //processCommands(session, sessionInfos, callback);

        while((line = reader.readLine()) != null) {
            if (session.mLoungeToken == null) {
                // restart service
                break;
            }

            result += line + "\n";

            boolean isLastLine = line.equals("]") && !result.endsWith("\"noop\"]\n]\n");

            if (isLastLine) {
                Log.d(TAG, "New command (%s): \n%s", session.mTheme, result);

                CommandList infos = toCommandInfos(result);

                processCommands(session, infos, callback);

                result = "";
            }
        }

        Log.d(TAG, "Closing session (%s)...", session.mTheme);

        response.body().close();
    }

    private void processCommands(LoungeSession session, CommandList commandList, OnCommand callback) {
        if (commandList == null || commandList.getCommands() == null) {
            return;
        }

        for (CommandItem commandItem : commandList.getCommands()) {
            updateData(session, commandItem);

            String type = commandItem.getType();
            if (CommandItem.TYPE_REMOTE_DISCONNECTED.equals(type)) {
                session.mHasRemote = false;
                if (session != mActiveSession) {
                    continue;
                }
            } else if (isSessionActivationCommand(type)) {
                session.mHasRemote = true;
                switchActiveSession(session);
            }

            synchronized (mCallbackLock) {
                callback.onCommand(commandItem);
            }
        }
    }

    private void switchActiveSession(LoungeSession newSession) {
        LoungeSession sessionToDisconnect = null;
        synchronized (this) {
            if (mActiveSession != newSession) {
                LoungeSession oldSession = mActiveSession;
                mActiveSession = newSession;
                if (oldSession.mHasRemote) {
                    oldSession.mHasRemote = false;
                    sessionToDisconnect = oldSession;
                }
            }
        }

        if (sessionToDisconnect != null) {
            Log.d(TAG, "Disconnecting previous session (%s)...", sessionToDisconnect.mTheme);
            postCommand(sessionToDisconnect, CommandParams.getLoungeScreenDisconnected());
        }
    }

    private boolean isSessionActivationCommand(String type) {
        return !Helpers.equalsAny(
                type,
                null,
                CommandItem.TYPE_NOOP,
                CommandItem.TYPE_LOUNGE_STATUS,
                CommandItem.TYPE_REMOTE_DISCONNECTED,
                CommandItem.TYPE_SESSION_ID,
                CommandItem.TYPE_G_SESSION_ID);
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

        LoungeSession session = mActiveSession;
        postCommand(session, CommandParams.getNowPlaying(
                videoId, positionMs, durationMs, toLoungeState(state),
                session.mCtt, session.mPlaylistId, session.mPlaylistIndex));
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
        MediaServiceData.instance().setMusicScreenId(null);
        MediaServiceData.instance().setMusicDeviceId(null);
        mYoutubeSession.mLoungeToken = null;
        mMusicSession.mLoungeToken = null;
    }

    private void postOnPrevNextChange() {
        LoungeSession session = mActiveSession;
        if (!ServiceHelper.checkNonNull(session.mSessionId, session.mGSessionId)) {
            return;
        }

        Log.d(TAG, "Post onPrevNextChange...");

        postCommand(session, CommandParams.getOnPrevNextChange());
    }

    private void updateData(LoungeSession session, CommandItem info) {
        if (info != null && info.getPlaylistParams() != null) {
            PlaylistParams playlistData = info.getPlaylistParams();
            session.mCtt = playlistData.getCtt() != null ? playlistData.getCtt() : session.mCtt;
            session.mPlaylistIndex = playlistData.getPlaylistIndex() != null ? playlistData.getPlaylistIndex() : session.mPlaylistIndex;
            session.mPlaylistId = playlistData.getPlaylistId() != null ? playlistData.getPlaylistId() : session.mPlaylistId;
        }
    }

    private TokenInfo getTokenInfo(LoungeSession session) {
        TokenInfo tokenInfo = null;
        String screenId = session.isMusic()
                ? MediaServiceData.instance().getMusicScreenId()
                : MediaServiceData.instance().getScreenId();

        if (screenId == null) {
            Call<ScreenId> screenIdWrapper = mBindManager.createScreenId();
            ScreenId screenIdContainer = RetrofitHelper.get(screenIdWrapper);
            if (screenIdContainer != null) {
                screenId = screenIdContainer.getScreenId();
                if (session.isMusic()) {
                    MediaServiceData.instance().setMusicScreenId(screenId);
                } else {
                    MediaServiceData.instance().setScreenId(screenId);
                }
            }
        }

        if (screenId != null) {
            Call<TokenInfoList> tokenInfoListWrapper = mInfoManager.getTokenInfo(screenId);
            TokenInfoList tokenInfoList = RetrofitHelper.get(tokenInfoListWrapper);

            if (tokenInfoList != null && tokenInfoList.getTokenInfos() != null) {
                tokenInfo = tokenInfoList.getTokenInfos().get(0);
            }
        }

        return tokenInfo;
    }

    private CommandList getSessionBind(LoungeSession session) {
        Call<CommandList> bindDataWrapper = mCommandManager.getSessionData(
                session.mTheme, mScreenName, session.mDeviceId, session.mLoungeToken, 0);

        return RetrofitHelper.get(bindDataWrapper);
    }

    private CommandList toCommandInfos(String result) {
        return mLineSkipAdapter.read(new ByteArrayInputStream(result.getBytes(Charset.forName("UTF-8"))));
    }

    @SafeVarargs
    private final void postCommand(Map<String, String>... commands) {
        postCommand(mActiveSession, commands);
    }

    @SafeVarargs
    private final void postCommand(LoungeSession session, Map<String, String>... commands) {
        if (!ServiceHelper.checkNonNull(session.mSessionId, session.mGSessionId)) {
            Log.e(TAG, "Can't send command (%s). Error: mSessionId, mGSessionId is null", session.mTheme);
            return;
        }

        Map<String, String> packaged = CommandParams.packageCommands(commands);

        if (packaged == null) {
            return;
        }

        Call<Void> wrapper = mCommandManager.postCommand(
                session.mTheme, mScreenName, session.mDeviceId, session.mLoungeToken,
                session.mSessionId, session.mGSessionId, packaged);
        RetrofitHelper.get(wrapper);
    }

    private LoungeSession getSession(String theme) {
        return RemoteControlService.THEME_MUSIC.equals(theme) ? mMusicSession : mYoutubeSession;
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
