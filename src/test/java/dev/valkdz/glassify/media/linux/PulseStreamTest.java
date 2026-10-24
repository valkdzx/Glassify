package dev.valkdz.glassify.media.linux;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Finding a player's playback stream in pactl's JSON. */
class PulseStreamTest {
    private static final String STREAMS = """
            [
              {"index": 41, "properties": {"application.name": "Firefox", "application.process.binary": "firefox"}},
              {"index": 57, "properties": {"application.name": "spotify", "media.name": "Spotify"}}
            ]
            """;

    @Test
    void matchesByAppName() {
        assertEquals(57, LinuxSpectrumCapture.matchStream(STREAMS, "spotify"));
        assertEquals(41, LinuxSpectrumCapture.matchStream(STREAMS, "firefox"));
    }

    @Test
    void noMatchOrBadOutput() {
        assertNull(LinuxSpectrumCapture.matchStream(STREAMS, "vlc"));
        assertNull(LinuxSpectrumCapture.matchStream("Unknown option -f", "spotify"));
    }
}
