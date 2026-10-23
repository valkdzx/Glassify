package dev.valkdz.glassify.spotify;

import com.google.gson.JsonParser;
import dev.valkdz.glassify.library.LibraryProvider;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Parsing of Web API track objects, so API shape changes show up as test failures. */
class SpotifyParsingTest {
    private static final String TRACK = """
            {
              "id": "6MtUSSf9h4s2lKkkkXdu5J",
              "uri": "spotify:track:6MtUSSf9h4s2lKkkkXdu5J",
              "name": "ДИНАСТИЯ",
              "duration_ms": 150000,
              "artists": [{"name": "VILLIAN"}, {"name": "madk1d"}],
              "album": {"images": [
                {"url": "https://i.scdn.co/big", "width": 640},
                {"url": "https://i.scdn.co/small", "width": 64}
              ]}
            }""";

    @Test
    void parsesTrack() {
        List<LibraryProvider.Track> tracks = new ArrayList<>();
        SpotifyLibrary.addTrack(tracks, JsonParser.parseString(TRACK));
        assertEquals(1, tracks.size());
        LibraryProvider.Track track = tracks.getFirst();
        assertEquals("spotify:track:6MtUSSf9h4s2lKkkkXdu5J", track.uri());
        assertEquals("ДИНАСТИЯ", track.title());
        assertEquals("VILLIAN, madk1d", track.artists());
        assertEquals(150000, track.durationMs());
        assertEquals("https://i.scdn.co/small", track.coverUrl(), "the smallest image is used for list rows");
    }

    @Test
    void skipsEntriesWithoutTrack() {
        List<LibraryProvider.Track> tracks = new ArrayList<>();
        SpotifyLibrary.addTrack(tracks, JsonParser.parseString("null"));
        SpotifyLibrary.addTrack(tracks, JsonParser.parseString("{\"name\": \"local file without uri\"}"));
        assertTrue(tracks.isEmpty());
    }
}
