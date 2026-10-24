package dev.valkdz.glassify.media;

import org.freedesktop.dbus.types.Variant;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading MPRIS player properties (as returned by Properties.GetAll) into a MediaState. */
class LinuxMprisTest {
    @Test
    void appNamesDropTheInstance() {
        assertEquals("spotify", LinuxMediaBridge.appName("org.mpris.MediaPlayer2.spotify"));
        assertEquals("firefox", LinuxMediaBridge.appName("org.mpris.MediaPlayer2.firefox.instance_1_23"));
        assertEquals("Firefox", AppNames.displayName("firefox"));
    }

    @Test
    void readsSpotifyLikeProperties() {
        Map<String, Variant<?>> metadata = Map.of(
                "xesam:title", new Variant<>("летник"),
                "xesam:artist", new Variant<>(List.of("тёмный принц", "madk1d"), "as"),
                "xesam:album", new Variant<>("летник"),
                "mpris:length", new Variant<>(118_000_000L));
        Map<String, Variant<?>> props = Map.of(
                "PlaybackStatus", new Variant<>("Playing"),
                "Metadata", new Variant<>(metadata, "a{sv}"),
                "Position", new Variant<>(30_000_000L),
                "Volume", new Variant<>(0.5),
                "Shuffle", new Variant<>(true),
                "LoopStatus", new Variant<>("Playlist"),
                "CanGoNext", new Variant<>(true),
                "CanGoPrevious", new Variant<>(true),
                "CanPause", new Variant<>(true),
                "CanSeek", new Variant<>(true));
        MediaState state = LinuxMediaBridge.state(props);
        assertEquals("летник", state.title());
        assertEquals("тёмный принц, madk1d", state.artist());
        assertTrue(state.playing());
        assertEquals(118_000, state.durationMs());
        assertEquals(30_000, state.positionMs());
        assertEquals(50, state.volume());
        assertEquals(MediaState.RepeatMode.LIST, state.repeat());
        assertTrue(state.canSeek() && state.canNext() && state.canToggle() && state.canShuffle());
    }

    @Test
    void missingOptionalPropertiesAreUnsupported() {
        Map<String, Variant<?>> props = Map.of(
                "PlaybackStatus", new Variant<>("Paused"),
                "Metadata", new Variant<>(Map.of("xesam:title", new Variant<>("Video")), "a{sv}"));
        MediaState state = LinuxMediaBridge.state(props);
        assertFalse(state.playing());
        assertNull(state.artist());
        assertNull(state.shuffle());
        assertEquals(-1, state.volume());
        assertFalse(state.canSeek());
        assertFalse(state.hasTimeline());
    }
}
