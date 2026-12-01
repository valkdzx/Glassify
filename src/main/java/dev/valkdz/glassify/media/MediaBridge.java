package dev.valkdz.glassify.media;

import java.util.List;

public interface MediaBridge {
    interface Listener {
        void onReady();

        void onState(MediaState state);

        void onNoSession();

        void onThumbnail(String key, byte[] data);

        void onPeak(float peak);

        void onSpectrum(float[] bands);

        void onError(String message);

        void onStopped(String message);
    }

    void setSourceApp(String sourceApp);

    List<String> apps();

    boolean isRunning();

    void start();

    void stop();

    void setWatching(boolean watching);

    void togglePlayPause();

    default void setPlaying(boolean playing) {
        togglePlayPause();
    }

    void next();

    void previous();

    void setShuffle(boolean shuffle);

    void setRepeat(MediaState.RepeatMode mode);

    default boolean supportsTrackRepeat() {
        return true;
    }

    void seek(long positionMs);

    void setVolume(int percent);
}
