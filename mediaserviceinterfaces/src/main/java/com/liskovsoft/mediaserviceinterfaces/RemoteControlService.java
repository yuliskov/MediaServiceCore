package com.liskovsoft.mediaserviceinterfaces;

import com.liskovsoft.mediaserviceinterfaces.data.Command;
import io.reactivex.Observable;

public interface RemoteControlService {
    int STATE_PLAYING = 1;
    int STATE_PAUSED = 2;
    int STATE_IDLE = 3;

    String THEME_YOUTUBE = "cl";
    String THEME_MUSIC = "m";

    String getPairingCode();
    String getPairingCode(String theme);

    /**
     * Pairs a sender that generated its own pairing code (DIAL launch) with this screen.
     */
    boolean registerPairingCode(String pairingCode);
    boolean registerPairingCode(String pairingCode, String theme);

    // RxJava interfaces
    Observable<String> getPairingCodeObserve();
    Observable<String> getPairingCodeObserve(String theme);
    Observable<Command> getCommandObserve();
    Observable<Void> postStartPlayingObserve(String videoId, long positionMs, long durationMs, int state);
    Observable<Void> postStateChangeObserve(long positionMs, long durationMs, int state);
    Observable<Void> postVolumeChangeObserve(int volume);
    Observable<Void> postSubtitleChangeObserve(String vssId, String languageCodee);
    Observable<Void> resetDataObserve();
}
