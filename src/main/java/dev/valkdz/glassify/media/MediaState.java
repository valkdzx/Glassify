package dev.valkdz.glassify.media;

/**
 * Snapshot of a Windows media session. Windows only refreshes the position every few seconds,
 * so {@link #currentProgress()} extrapolates from {@code updatedAt}.
 */
public record MediaState(
        String key,
        String title,
        String artist,
        String album,
        boolean playing,
        Boolean shuffle,
        RepeatMode repeat,
        long durationMs,
        long positionMs,
        long updatedAt,
        boolean canToggle,
        boolean canNext,
        boolean canPrevious,
        boolean canShuffle,
        boolean canRepeat,
        boolean canSeek,
        int volume
) {
    /** Values match Windows.Media.MediaPlaybackAutoRepeatMode. */
    public enum RepeatMode {
        UNKNOWN(-1), OFF(0), TRACK(1), LIST(2);

        public final int id;

        RepeatMode(int id) {
            this.id = id;
        }

        public static RepeatMode of(int id) {
            for (RepeatMode mode : values()) {
                if (mode.id == id) {
                    return mode;
                }
            }
            return UNKNOWN;
        }

        /** Same order as the Spotify repeat button: off, whole list, one track. */
        public RepeatMode next() {
            return next(true);
        }

        /** As {@link #next()}, but skips TRACK when the player can only repeat the whole queue. */
        public RepeatMode next(boolean trackSupported) {
            if (!trackSupported) {
                return this == OFF || this == UNKNOWN ? LIST : OFF;
            }
            return switch (this) {
                case OFF, UNKNOWN -> LIST;
                case LIST -> TRACK;
                case TRACK -> OFF;
            };
        }
    }

    /** Whether the app reports a usable timeline; voice messages and some players give no duration. */
    public boolean hasTimeline() {
        return durationMs > 0;
    }

    public long currentProgress() {
        if (!playing || durationMs <= 0) {
            return positionMs;
        }
        long progress = positionMs + Math.max(0, System.currentTimeMillis() - updatedAt);
        return durationMs > 0 ? Math.min(progress, durationMs) : progress;
    }

    public boolean hasVolume() {
        return volume >= 0;
    }

    public MediaState withPlaying(boolean playing) {
        return new MediaState(key, title, artist, album, playing, shuffle, repeat, durationMs, currentProgress(),
                System.currentTimeMillis(), canToggle, canNext, canPrevious, canShuffle, canRepeat, canSeek, volume);
    }

    public MediaState withPosition(long positionMs) {
        return new MediaState(key, title, artist, album, playing, shuffle, repeat, durationMs, positionMs,
                System.currentTimeMillis(), canToggle, canNext, canPrevious, canShuffle, canRepeat, canSeek, volume);
    }

    public MediaState withShuffle(boolean shuffle) {
        return new MediaState(key, title, artist, album, playing, shuffle, repeat, durationMs, positionMs,
                updatedAt, canToggle, canNext, canPrevious, canShuffle, canRepeat, canSeek, volume);
    }

    public MediaState withRepeat(RepeatMode repeat) {
        return new MediaState(key, title, artist, album, playing, shuffle, repeat, durationMs, positionMs,
                updatedAt, canToggle, canNext, canPrevious, canShuffle, canRepeat, canSeek, volume);
    }

    public MediaState withVolume(int volume) {
        return new MediaState(key, title, artist, album, playing, shuffle, repeat, durationMs, positionMs,
                updatedAt, canToggle, canNext, canPrevious, canShuffle, canRepeat, canSeek, volume);
    }
}
