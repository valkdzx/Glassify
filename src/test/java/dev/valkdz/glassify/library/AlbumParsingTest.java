package dev.valkdz.glassify.library;

import com.google.gson.JsonParser;
import dev.valkdz.glassify.spotify.SpotifyTestAccess;
import dev.valkdz.glassify.yandex.YandexTestAccess;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Album objects from the Spotify and Yandex search endpoints. */
class AlbumParsingTest {
    @Test
    void spotifyAlbums() {
        List<LibraryProvider.Album> albums = SpotifyTestAccess.parseAlbums(JsonParser.parseString("""
                [{"id": "a1", "uri": "spotify:album:a1", "name": "Хорошая девочка",
                  "artists": [{"name": "Пошлая Молли"}, {"name": "Гость"}],
                  "images": [{"url": "big"}, {"url": "small"}]},
                 {"name": "no id, skipped"}]
                """).getAsJsonArray());
        assertEquals(1, albums.size());
        LibraryProvider.Album album = albums.getFirst();
        assertEquals("a1", album.ref());
        assertEquals("Пошлая Молли, Гость", album.artists());
        assertEquals("small", album.coverUrl());
        assertEquals("spotify:album:a1", album.asContext().uri());
    }

    @Test
    void yandexAlbums() {
        List<LibraryProvider.Album> albums = YandexTestAccess.parseAlbums(JsonParser.parseString("""
                [{"id": 777, "title": "Paranoid", "artists": [{"name": "Black Sabbath"}],
                  "coverUri": "avatars.yandex.net/get-music-content/x/%%"}]
                """).getAsJsonArray());
        assertEquals("777", albums.getFirst().ref());
        assertEquals("https://avatars.yandex.net/get-music-content/x/100x100", albums.getFirst().coverUrl());
        assertNull(albums.getFirst().uri());
    }
}
