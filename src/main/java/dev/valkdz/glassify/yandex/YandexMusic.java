package dev.valkdz.glassify.yandex;

import dev.valkdz.glassify.Workers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.library.Http;
import dev.valkdz.glassify.library.LibraryProvider;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Read-only access to a Yandex Music library through the unofficial api.music.yandex.net (the API the
 * official apps use). Everything is async on one background thread.
 */
public final class YandexMusic implements LibraryProvider {
    private static final String API = "https://api.music.yandex.net";
    private static final int LIKES_LIMIT = 200;
    /** Some endpoints (lyrics) only answer the official apps; this is the Android app's client id. */
    private static final String CLIENT = "YandexMusicAndroid/24023621";
    /** HMAC key of the Android app for signed requests (lyrics). */
    private static final byte[] SIGN_KEY = "p93jhgh689SBReK6ghtw62".getBytes(StandardCharsets.UTF_8);
    private static YandexMusic instance;


    private final YandexAuth auth = new YandexAuth();
    private volatile String uid;
    private volatile String displayName;
    private volatile String login;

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

    /** The Yandex login of the account, known after the first library call. */
    public String login() {
        return login;
    }

    @Override
    public String nameKey() {
        return "glassify.library.provider.yandex";
    }

    @Override
    public boolean isLoggedIn() {
        return auth.isLoggedIn();
    }

    /** Yandex Music can't be started from outside its app, so the library is read only. */
    @Override
    public boolean canPlay() {
        return false;
    }

    @Override
    public CompletableFuture<Void> play(Track track, Playlist context, boolean fromLiked) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Yandex Music playback"));
    }

    /** The app's queue is readable over its debug port (see YandexCdp). */
    @Override
    public boolean hasQueue() {
        return YandexCdp.get().connected();
    }

    @Override
    public CompletableFuture<List<Track>> queue() {
        return YandexCdp.get().queue(50);
    }

    @Override
    public void logout() {
        auth.logout();
        uid = null;
        displayName = null;
        login = null;
    }

    @Override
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

    @Override
    public CompletableFuture<List<Playlist>> playlists() {
        return async(() -> {
            List<Playlist> result = new ArrayList<>();
            for (JsonElement element : call("GET", "/users/" + uid() + "/playlists/list", null).getAsJsonArray()) {
                JsonObject playlist = element.getAsJsonObject();
                JsonObject owner = playlist.getAsJsonObject("owner");
                String ownerUid = owner != null && owner.has("uid") ? owner.get("uid").getAsString() : uid();
                result.add(new Playlist(
                        ownerUid + "/" + string(playlist, "kind"),
                        null,
                        string(playlist, "title"),
                        playlist.has("trackCount") ? playlist.get("trackCount").getAsInt() : 0,
                        playlistCover(playlist)));
            }
            return result;
        });
    }

    @Override
    public CompletableFuture<List<Track>> playlistTracks(Playlist playlist) {
        return async(() -> {
            String[] ref = playlist.ref().split("/", 2);
            JsonObject json = call("GET", "/users/" + ref[0] + "/playlists/" + ref[1], null).getAsJsonObject();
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

    @Override
    public CompletableFuture<List<Album>> savedAlbums() {
        return async(() -> {
            JsonArray liked = call("GET", "/users/" + uid() + "/likes/albums?rich=true", null).getAsJsonArray();
            JsonArray albums = new JsonArray();
            // rich=true wraps each album as {"album": {...}}.
            for (JsonElement element : liked) {
                JsonObject object = element.getAsJsonObject();
                albums.add(object.get("album") instanceof JsonObject album ? album : object);
            }
            return parseAlbums(albums);
        });
    }

    @Override
    public CompletableFuture<List<Album>> searchAlbums(String query) {
        return async(() -> {
            JsonObject result = call("GET", "/search?type=album&page=0&text=" + encode(query), null).getAsJsonObject();
            return result.get("albums") instanceof JsonObject albums && albums.get("results") instanceof JsonArray found
                    ? parseAlbums(found) : List.of();
        });
    }

    @Override
    public CompletableFuture<List<Track>> albumTracks(Album album) {
        return async(() -> {
            JsonObject result = call("GET", "/albums/" + album.ref() + "/with-tracks", null).getAsJsonObject();
            List<Track> tracks = new ArrayList<>();
            // Tracks come in volumes (discs).
            if (result.get("volumes") instanceof JsonArray volumes) {
                for (JsonElement volume : volumes) {
                    tracks.addAll(parseTracks(volume.getAsJsonArray()));
                }
            }
            return tracks;
        });
    }

    /** The artist's picture, popular tracks and albums, all from one brief-info call. */
    @Override
    public CompletableFuture<ArtistPage> artistPage(Artist artist) {
        return async(() -> {
            JsonObject info = call("GET", "/artists/" + artist.ref() + "/brief-info", null).getAsJsonObject();
            String image = null;
            if (info.get("artist") instanceof JsonObject details && details.get("cover") instanceof JsonObject cover) {
                image = coverUrl(string(cover, "uri"));
            }
            List<Track> top = info.get("popularTracks") instanceof JsonArray popular ? parseTracks(popular) : List.of();
            List<Album> albums = info.get("albums") instanceof JsonArray found ? parseAlbums(found) : List.of();
            return new ArtistPage(artist, image, top, albums);
        });
    }

    /** Album objects of /search; package-private for tests. */
    static List<Album> parseAlbums(JsonArray array) {
        List<Album> albums = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject album = element.getAsJsonObject();
            List<String> artists = new ArrayList<>();
            if (album.get("artists") instanceof JsonArray list) {
                for (JsonElement artist : list) {
                    String name = string(artist.getAsJsonObject(), "name");
                    if (name != null) {
                        artists.add(name);
                    }
                }
            }
            albums.add(new Album(string(album, "id"), null, string(album, "title"), String.join(", ", artists),
                    coverUrl(string(album, "coverUri"))));
        }
        return albums;
    }

    @Override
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
        }, Workers.IO);
    }

    /** The account uid is needed for library URLs; fetched once per login. */
    private String uid() throws IOException {
        if (uid == null) {
            JsonObject account = call("GET", "/account/status", null).getAsJsonObject().getAsJsonObject("account");
            uid = account.get("uid").getAsString();
            String name = string(account, "displayName");
            login = string(account, "login");
            displayName = name != null ? name : login;
        }
        return uid;
    }

    private JsonElement call(String method, String path, String form) throws IOException {
        if (!auth.isLoggedIn()) {
            throw new IOException("Not logged in to Yandex");
        }
        Http.Response response = Http.request(method, API + path,
                Map.of("Authorization", "OAuth " + auth.token(), "Accept", "application/json", "X-Yandex-Music-Client", CLIENT),
                form);
        if (response.status() == 401 || response.status() == 403) {
            logout();
            throw new IOException("Yandex rejected the login, please log in again");
        }
        if (response.status() >= 400) {
            throw new IOException("Yandex Music: HTTP " + response.status());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject().get("result");
    }

    /**
     * Time-synced lyrics (LRC) of the track found for this title and artist, or null when Yandex has none for it
     * (synced lyrics need a Plus subscription and aren't available in every region). Blocking.
     */
    public String syncedLyrics(String title, String artist, long durationMs) throws IOException {
        JsonObject track = findTrackJson(title, artist, durationMs);
        if (track == null || !(track.get("lyricsInfo") instanceof JsonObject info) || !info.has("hasAvailableSyncLyrics")
                || !info.get("hasAvailableSyncLyrics").getAsBoolean()) {
            return null;
        }
        String id = string(track, "id");
        long timestamp = System.currentTimeMillis() / 1000;
        String sign = encode(sign(id + timestamp));
        JsonObject lyrics = call("GET", "/tracks/" + id + "/lyrics?format=LRC&timeStamp=" + timestamp + "&sign=" + sign,
                null).getAsJsonObject();
        String url = string(lyrics, "downloadUrl");
        return url == null ? null : new String(Http.download(url), StandardCharsets.UTF_8);
    }

    /** The Yandex track playing in the app (found by title, artist and length), with all artists and the album. */
    public Track findTrack(String title, String artist, long durationMs) throws IOException {
        JsonObject track = findTrackJson(title, artist, durationMs);
        if (track == null) {
            return null;
        }
        JsonArray one = new JsonArray();
        one.add(track);
        return parseTracks(one).getFirst();
    }

    /** The first search result with the same title (and length, when known). Blocking. */
    private JsonObject findTrackJson(String title, String artist, long durationMs) throws IOException {
        JsonObject result = call("GET", "/search?type=track&page=0&text=" + encode(artist != null ? artist + " " + title : title),
                null).getAsJsonObject();
        if (!(result.get("tracks") instanceof JsonObject tracks) || !(tracks.get("results") instanceof JsonArray found)) {
            return null;
        }
        for (JsonElement element : found) {
            JsonObject track = element.getAsJsonObject();
            long duration = track.has("durationMs") ? track.get("durationMs").getAsLong() : 0;
            boolean sameTitle = title.equalsIgnoreCase(string(track, "title"));
            boolean sameLength = durationMs <= 0 || Math.abs(duration - durationMs) < 3000;
            if (sameTitle && sameLength) {
                return track;
            }
        }
        return null;
    }

    private static String sign(String message) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(SIGN_KEY, "HmacSHA256"));
            return java.util.Base64.getEncoder().encodeToString(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Package-private for tests. */
    static List<Track> parseTracks(JsonArray array) {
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
            List<Artist> artistList = new ArrayList<>();
            if (track.get("artists") instanceof JsonArray list) {
                for (JsonElement artist : list) {
                    JsonObject object = artist.getAsJsonObject();
                    if (string(object, "id") != null && string(object, "name") != null) {
                        artistList.add(new Artist(string(object, "id"), string(object, "name")));
                    }
                }
            }
            Album album = null;
            String cover = string(track, "coverUri");
            if (track.get("albums") instanceof JsonArray albums && !albums.isEmpty()) {
                JsonObject first = albums.get(0).getAsJsonObject();
                if (cover == null) {
                    cover = string(first, "coverUri");
                }
                album = parseAlbums(albums).getFirst();
            }
            tracks.add(new Track(string(track, "id"), null, string(track, "title"), String.join(", ", artists),
                    track.has("durationMs") ? track.get("durationMs").getAsLong() : 0, coverUrl(cover), artistList, album));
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
        // Library rows and grids are small; the player asks for a bigger size (see YandexMetadata).
        return "https://" + uri.replace("%%", "200x200");
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
