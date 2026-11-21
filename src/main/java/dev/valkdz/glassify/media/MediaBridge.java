package dev.valkdz.glassify.media;

import java.util.List;

/**
 * The system's "now playing" for one platform: Windows media (SMTC) or Linux MPRIS. A bridge owns a thread that
 * polls the player and runs the queued commands; results come back through the {@link Listener}.
 */
public interface MediaBridge {
    interface Listener {
        void onReady();

        void onState(MediaState state);

        void onNoSession();

        void onThumbnail(String key, byte[] data);

        /** Output level of the followed app, 0..1, about 30 times a second while it plays. */
        void onPeak(float peak);

        /** Frequency band levels (0..1, low to high), or null when only the level meter is available. */
        void onSpectrum(float[] bands);

        void onError(String message);

        /** The thread stopped because the system's media service is unavailable; {@code message} says why. */
        void onStopped(String message);
    }

    /** Takes effect the next time the bridge starts. */
    void setSourceApp(String sourceApp);

    /** Apps that currently have a media session (for picking a source in the settings). */
    List<String> apps();

    boolean isRunning();

    void start();

    void stop();

    /** While not watching, the bridge idles instead of polling. */
    void setWatching(boolean watching);

    void togglePlayPause();

    /** Sets an explicit playback state; bridges with a native Play/Pause command should override this. */
    default void setPlaying(boolean playing) {
        togglePlayPause();
    }

    void next();

    void previous();

    void setShuffle(boolean shuffle);

    void setRepeat(MediaState.RepeatMode mode);

    /** Whether the active player can repeat a single track, as opposed to only the whole queue. */
    default boolean supportsTrackRepeat() {
        return true;
    }

    void seek(long positionMs);

    void setVolume(int percent);
}
