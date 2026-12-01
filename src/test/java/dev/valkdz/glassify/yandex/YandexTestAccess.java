package dev.valkdz.glassify.yandex;

import com.google.gson.JsonArray;
import dev.valkdz.glassify.library.LibraryProvider;

import java.util.List;

public final class YandexTestAccess {
    private YandexTestAccess() {
    }

    public static List<LibraryProvider.Album> parseAlbums(JsonArray items) {
        return YandexMusic.parseAlbums(items);
    }
}
