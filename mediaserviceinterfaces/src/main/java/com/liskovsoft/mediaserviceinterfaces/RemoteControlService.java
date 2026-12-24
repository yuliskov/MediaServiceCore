package com.liskovsoft.mediaserviceinterfaces;

import com.liskovsoft.mediaserviceinterfaces.data.Command;
import io.reactivex.Observable;

public interface RemoteControlService {
    int STATE_PLAYING = 1;
    int STATE_PAUSED = 2;
    int STATE_IDLE = 3;
    String THEME_YOUTUBE = "cl";
    String THEME_MUSIC = "m";

    /**
     * @param theme the sender app that the code is for. The code of one app doesn't work in the other.
     */
    String getPairingCode(String theme);

    /**
     * Pairs a sender that generated its own pairing code (DIAL launch) with this screen.
     * @param theme the sender app from the launch request
     */
    boolean registerPairingCode(String pairingCode, String theme);

    /**
     * @return true if the last connected sender is YouTube Music
     */
    boolean isMusicSender();

    // RxJava interfaces
    Observable<String> getPairingCodeObserve(String theme);
    Observable<Command> getCommandObserve();
    Observable<Void> postStartPlayingObserve(String videoId, long positionMs, long durationMs, int state);
    Observable<Void> postStateChangeObserve(long positionMs, long durationMs, int state);
    Observable<Void> postVolumeChangeObserve(int volume);
    Observable<Void> postSubtitleChangeObserve(String vssId, String languageCodee);
    Observable<Void> resetDataObserve();
}
