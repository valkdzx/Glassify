package dev.valkdz.glassify.media;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaStateTest {
    private static MediaState state(boolean playing, long position, long updatedAt, long duration) {
        return new MediaState("k", "t", "a", "al", playing, false, MediaState.RepeatMode.OFF, duration, position, updatedAt,
                true, true, true, true, true, true, 50);
    }

    @Test
    void pausedProgressStaysPut() {
        MediaState paused = state(false, 30_000, System.currentTimeMillis() - 10_000, 200_000);
        assertEquals(30_000, paused.currentProgress());
    }

    @Test
    void playingProgressExtrapolatesFromLastUpdate() {
        MediaState playing = state(true, 30_000, System.currentTimeMillis() - 5_000, 200_000);
        long progress = playing.currentProgress();
        assertTrue(progress >= 35_000 && progress < 35_500, "progress was " + progress);
    }

    @Test
    void noDurationMeansNoRunningClock() {
        // Telegram: no duration and an update time far in the past.
        MediaState playing = state(true, 0, -11_644_473_600_000L, 0);
        assertEquals(0, playing.currentProgress());
        assertTrue(!playing.hasTimeline());
    }

    @Test
    void progressNeverPassesTheEnd() {
        MediaState playing = state(true, 190_000, System.currentTimeMillis() - 60_000, 200_000);
        assertEquals(200_000, playing.currentProgress());
    }

    @Test
    void repeatCyclesLikeSpotify() {
        assertEquals(MediaState.RepeatMode.LIST, MediaState.RepeatMode.OFF.next());
        assertEquals(MediaState.RepeatMode.TRACK, MediaState.RepeatMode.LIST.next());
        assertEquals(MediaState.RepeatMode.OFF, MediaState.RepeatMode.TRACK.next());
        assertEquals(MediaState.RepeatMode.TRACK, MediaState.RepeatMode.of(1));
        assertEquals(MediaState.RepeatMode.UNKNOWN, MediaState.RepeatMode.of(42));
    }
}
