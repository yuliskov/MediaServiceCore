package com.liskovsoft.youtubeapi.service;

import androidx.annotation.NonNull;

import com.liskovsoft.mediaserviceinterfaces.RemoteControlService;
import com.liskovsoft.mediaserviceinterfaces.data.Command;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.youtubeapi.lounge.LoungeService;
import com.liskovsoft.youtubeapi.service.data.YouTubeCommand;
import io.reactivex.Observable;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

class YouTubeRemoteControlService implements RemoteControlService {
    private static final String TAG = YouTubeRemoteControlService.class.getSimpleName();
    private static YouTubeRemoteControlService sInstance;
    /**
     * The session of the last connected sender. Player state is reported there.
     */
    private volatile LoungeService mActiveService;

    private YouTubeRemoteControlService() {
    }

    public static YouTubeRemoteControlService instance() {
        if (sInstance == null) {
            sInstance = new YouTubeRemoteControlService();
        }

        return sInstance;
    }

    @Override
    public String getPairingCode(String theme) {
        return getService(theme).getPairingCode();
    }

    @Override
    public boolean registerPairingCode(String pairingCode, String theme) {
        return getService(theme).registerPairingCode(pairingCode);
    }

    /**
     * The server connects a sender only to a screen with the same theme
     */
    private static LoungeService getService(String theme) {
        return THEME_MUSIC.equals(theme) ? LoungeService.musicInstance() : LoungeService.instance();
    }

    @Override
    public boolean isMusicSender() {
        LoungeService service = mActiveService;

        return service != null && service.isMusic();
    }

    @Override
    public Observable<String> getPairingCodeObserve(String theme) {
        return RxHelper.fromCallable(() -> getPairingCode(theme));
    }

    @Override
    public Observable<Command> getCommandObserve() {
        // Lazy service access (from a bg thread). Fixes NetworkOnMainThreadException inside proxy init (OkHttpCommons.java:395)
        return Observable.merge(
                createCommandObserve(LoungeService::instance),
                createCommandObserve(LoungeService::musicInstance));
    }

    private Observable<Command> createCommandObserve(Callable<LoungeService> serviceProvider) {
        return RxHelper.<Command>createLong(emitter -> {
            LoungeService service = serviceProvider.call();

            service.startListening(info -> {
                Command command = YouTubeCommand.from(info);

                if (acceptCommand(service, command)) {
                    emitter.onNext(command);
                }
            });

            emitter.onComplete();
        }).repeatWhen(completed -> completed.delay(3, TimeUnit.SECONDS)); // one dead session shouldn't wait for the other one
    }

    /**
     * Only one sender controls the player. The late disconnect of the previous one shouldn't affect the current one.
     */
    boolean acceptCommand(LoungeService service, Command command) {
        switch (command.getType()) {
            case Command.TYPE_UNDEFINED:
            case Command.TYPE_IDLE:
                return true;
            case Command.TYPE_DISCONNECTED:
            case Command.TYPE_STOP:
                return mActiveService == null || service == mActiveService;
            default:
                mActiveService = service;
                return true;
        }
    }

    @Override
    public Observable<Void> postStartPlayingObserve(String videoId, long positionMs, long durationMs, int state) {
        return RxHelper.fromRunnable(() -> getActiveService().postStartPlaying(videoId, positionMs, durationMs, state));
    }

    @Override
    public Observable<Void> postStateChangeObserve(long positionMs, long durationMs, int state) {
        return RxHelper.fromRunnable(() -> getActiveService().postStateChange(positionMs, durationMs, state));
    }

    @Override
    public Observable<Void> postVolumeChangeObserve(int volume) {
        return RxHelper.fromRunnable(() -> getActiveService().postVolumeChange(volume));
    }

    @Override
    public Observable<Void> postSubtitleChangeObserve(String vssId, String languageCodee) {
        return RxHelper.fromRunnable(() -> getActiveService().postSubtitleChange(vssId, languageCodee));
    }

    @Override
    public Observable<Void> resetDataObserve() {
        return RxHelper.fromRunnable(() -> {
            LoungeService.instance().resetData();
            LoungeService.musicInstance().resetData();
        });
    }

    /**
     * Lazy init, called from a bg thread instead of at instance creation. <br/>
     * Fixes NetworkOnMainThreadException that happened inside proxy init (OkHttpCommons.java:395)
     */
    @NonNull
    private LoungeService getActiveService() {
        LoungeService service = mActiveService;

        return service != null ? service : LoungeService.instance();
    }
}
