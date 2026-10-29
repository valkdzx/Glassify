package dev.valkdz.glassify.yandex;

import com.google.gson.JsonParser;
import dev.valkdz.glassify.library.LibraryProvider;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Parsing of api.music.yandex.net track objects. */
class YandexParsingTest {
    private static final String TRACKS = """
            [
              {
                "id": "12345",
                "title": "Супермаркет",
                "durationMs": 171000,
                "artists": [{"name": "Пошлая Молли"}],
                "coverUri": "avatars.yandex.net/get-music-content/abc/%%"
              },
              {
                "id": "777",
                "title": "Без обложки трека",
                "artists": [],
                "albums": [{"coverUri": "avatars.yandex.net/album/%%"}]
              }
            ]""";

    @Test
    void parsesTracksAndCovers() {
        List<LibraryProvider.Track> tracks = YandexMusic.parseTracks(JsonParser.parseString(TRACKS).getAsJsonArray());
        assertEquals(2, tracks.size());

        LibraryProvider.Track first = tracks.get(0);
        assertEquals("12345", first.id());
        assertEquals("Супермаркет", first.title());
        assertEquals("Пошлая Молли", first.artists());
        assertEquals(171000, first.durationMs());
        assertEquals("https://avatars.yandex.net/get-music-content/abc/200x200", first.coverUrl());
        assertNull(first.uri(), "Yandex tracks can't be started from the mod");

        LibraryProvider.Track second = tracks.get(1);
        assertEquals("", second.artists());
        assertEquals("https://avatars.yandex.net/album/200x200", second.coverUrl(), "falls back to the album cover");
    }
}
