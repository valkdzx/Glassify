package dev.valkdz.glassify.media;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading the osascript output of the macOS bridge (see MacMediaBridge.Player#pollScript). */
class MacAppleScriptTest {
    @Test
    void spotify() {
        String output = String.join("\n", "playing", "летник", "тёмный принц", "летник", "118000", "30,5",
                "https://i.scdn.co/image/ab67", "true", "false", "64", "spotify:track:abc");
        MediaState state = MacMediaBridge.parse(output, MacMediaBridge.Player.SPOTIFY);
        assertTrue(state.playing());
        assertEquals("летник", state.title());
        assertEquals(118_000, state.durationMs());
        // Russian macOS prints "30,5".
        assertEquals(30_500, state.positionMs());
        assertEquals(Boolean.TRUE, state.shuffle());
        assertEquals(MediaState.RepeatMode.OFF, state.repeat());
        assertEquals(64, state.volume());
        assertTrue(state.canSeek());
    }

    @Test
    void appleMusic() {
        String output = String.join("\n", "paused", "Song", "Artist", "", "200,5", "12.25", "", "false", "one",
                "100", "ABCDEF");
        MediaState state = MacMediaBridge.parse(output, MacMediaBridge.Player.MUSIC);
        assertFalse(state.playing());
        assertNull(state.album());
        assertEquals(12_250, state.positionMs());
        assertEquals(200_500, state.durationMs());
        assertEquals(MediaState.RepeatMode.TRACK, state.repeat());
    }

    @Test
    void runningWithoutTrack() {
        assertNull(MacMediaBridge.parse("stopped", MacMediaBridge.Player.SPOTIFY));
    }

    @Test
    void scriptsUseEachPlayersVocabulary() {
        assertEquals("set repeating to true", MacMediaBridge.Player.SPOTIFY.repeatScript(MediaState.RepeatMode.TRACK));
        assertEquals("set song repeat to all", MacMediaBridge.Player.MUSIC.repeatScript(MediaState.RepeatMode.LIST));
        assertEquals("set shuffle enabled to false", MacMediaBridge.Player.MUSIC.shuffleScript(false));
        assertTrue(MacMediaBridge.Player.MUSIC.pollScript().contains("tell application \"Music\""));
    }
}
