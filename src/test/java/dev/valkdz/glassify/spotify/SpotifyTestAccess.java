package dev.valkdz.glassify.spotify;

import com.google.gson.JsonArray;
import dev.valkdz.glassify.library.LibraryProvider;

import java.util.List;

/** Opens package-private parsing to tests in other packages. */
public final class SpotifyTestAccess {
    private SpotifyTestAccess() {
    }

    public static List<LibraryProvider.Album> parseAlbums(JsonArray items) {
        return SpotifyLibrary.parseAlbums(items);
    }
}
