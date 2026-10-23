package dev.valkdz.glassify.yandex;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Read-only access to a Yandex Music library through the unofficial api.music.yandex.net (the API the
 * official apps use). Everything is async on one background thread.
 */
public final class YandexMusic {
    private static final String API = "https://api.music.yandex.net";
    private static final int LIKES_LIMIT = 200;
    private static YandexMusic instance;

    public record Track(String id, String title, String artists, long durationMs, String coverUrl) {
    }

    public record Playlist(String owner, String kind, String title, int trackCount, String coverUrl) {
    }

    private final YandexAuth auth = new YandexAuth();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Glassify-Yandex");
        thread.setDaemon(true);
        return thread;
    });
    private volatile String uid;
    private volatile String displayName;

    public static synchronized YandexMusic get() {
        if (instance == null) {
            instance = new YandexMusic();
        }
        return instance;
    }

    public YandexAuth auth() {
        return auth;
    }

    public String displayName() {
        return displayName;
    }

    public void logout() {
        auth.logout();
        uid = null;
        displayName = null;
    }

    public CompletableFuture<List<Track>> likedTracks() {
        return async(() -> {
            JsonObject library = call("GET", "/users/" + uid() + "/likes/tracks", null).getAsJsonObject().getAsJsonObject("library");
            List<String> ids = new ArrayList<>();
            for (JsonElement entry : library.getAsJsonArray("tracks")) {
                JsonObject like = entry.getAsJsonObject();
                String id = string(like, "id");
                String album = string(like, "albumId");
                if (id != null) {
                    ids.add(album != null ? id + ":" + album : id);
                }
                if (ids.size() >= LIKES_LIMIT) {
                    break;
                }
            }
            if (ids.isEmpty()) {
                return List.of();
            }
            // The likes list only has ids; fetch the track details in one request.
            JsonArray tracks = call("POST", "/tracks", "track-ids=" + encode(String.join(",", ids))).getAsJsonArray();
            return parseTracks(tracks);
        });
    }

    public CompletableFuture<List<Playlist>> playlists() {
        return async(() -> {
            List<Playlist> result = new ArrayList<>();
            for (JsonElement element : call("GET", "/users/" + uid() + "/playlists/list", null).getAsJsonArray()) {
                JsonObject playlist = element.getAsJsonObject();
                JsonObject owner = playlist.getAsJsonObject("owner");
                result.add(new Playlist(
                        owner != null && owner.has("uid") ? owner.get("uid").getAsString() : uid(),
                        string(playlist, "kind"),
                        string(playlist, "title"),
                        playlist.has("trackCount") ? playlist.get("trackCount").getAsInt() : 0,
                        playlistCover(playlist)));
            }
            return result;
        });
    }

    public CompletableFuture<List<Track>> playlistTracks(Playlist playlist) {
        return async(() -> {
            JsonObject json = call("GET", "/users/" + playlist.owner() + "/playlists/" + playlist.kind(), null).getAsJsonObject();
            JsonArray tracks = new JsonArray();
            if (json.get("tracks") instanceof JsonArray entries) {
                for (JsonElement entry : entries) {
                    if (entry.getAsJsonObject().get("track") instanceof JsonObject track) {
                        tracks.add(track);
                    }
                }
            }
            return parseTracks(tracks);
        });
    }

    public CompletableFuture<List<Track>> search(String query) {
        return async(() -> {
            JsonObject result = call("GET", "/search?type=track&page=0&text=" + encode(query), null).getAsJsonObject();
            if (!(result.get("tracks") instanceof JsonObject tracks) || !(tracks.get("results") instanceof JsonArray found)) {
                return List.of();
            }
            return parseTracks(found);
        });
    }

    @FunctionalInterface
    private interface Task<T> {
        T run() throws IOException;
    }

    private <T> CompletableFuture<T> async(Task<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return task.run();
            } catch (IOException e) {
                throw new RuntimeException(e.getMessage(), e);
            }
        }, worker);
    }

    /** The account uid is needed for library URLs; fetched once per login. */
    private String uid() throws IOException {
        if (uid == null) {
            JsonObject account = call("GET", "/account/status", null).getAsJsonObject().getAsJsonObject("account");
            uid = account.get("uid").getAsString();
            String name = string(account, "displayName");
            displayName = name != null ? name : string(account, "login");
        }
        return uid;
    }

    private JsonElement call(String method, String path, String form) throws IOException {
        if (!auth.isLoggedIn()) {
            throw new IOException("Not logged in to Yandex");
        }
        Http.Response response = Http.request(method, API + path,
                Map.of("Authorization", "OAuth " + auth.token(), "Accept", "application/json"), form);
        if (response.status() == 401 || response.status() == 403) {
            logout();
            throw new IOException("Yandex rejected the login, please log in again");
        }
        if (response.status() >= 400) {
            throw new IOException("Yandex Music: HTTP " + response.status());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject().get("result");
    }

    private static List<Track> parseTracks(JsonArray array) {
        List<Track> tracks = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject track = element.getAsJsonObject();
            List<String> artists = new ArrayList<>();
            if (track.get("artists") instanceof JsonArray list) {
                for (JsonElement artist : list) {
                    String name = string(artist.getAsJsonObject(), "name");
                    if (name != null) {
                        artists.add(name);
                    }
                }
            }
            String cover = string(track, "coverUri");
            if (cover == null && track.get("albums") instanceof JsonArray albums && !albums.isEmpty()) {
                cover = string(albums.get(0).getAsJsonObject(), "coverUri");
            }
            tracks.add(new Track(string(track, "id"), string(track, "title"), String.join(", ", artists),
                    track.has("durationMs") ? track.get("durationMs").getAsLong() : 0, coverUrl(cover)));
        }
        return tracks;
    }

    private static String playlistCover(JsonObject playlist) {
        if (playlist.get("cover") instanceof JsonObject cover) {
            String uri = string(cover, "uri");
            if (uri == null && cover.get("itemsUri") instanceof JsonArray items && !items.isEmpty()) {
                uri = items.get(0).getAsString();
            }
            if (uri != null) {
                return coverUrl(uri);
            }
        }
        return coverUrl(string(playlist, "ogImage"));
    }

    /** Yandex cover URIs look like "avatars.yandex.net/get-music-content/.../%%" with a size placeholder. */
    private static String coverUrl(String uri) {
        if (uri == null || uri.isBlank()) {
            return null;
        }
        return "https://" + uri.replace("%%", "100x100");
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Downloads cover bytes; used by the library screen's image cache. */
    public static byte[] downloadImage(String url) throws IOException {
        return Http.download(url);
    }
}
