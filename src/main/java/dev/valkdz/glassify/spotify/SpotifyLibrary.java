package dev.valkdz.glassify.spotify;

import dev.valkdz.glassify.Glassify;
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
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Spotify library through the official Web API. Browsing works for any account; starting a track uses
 * PUT /me/player/play, which Spotify only allows with Premium.
 */
public final class SpotifyLibrary implements LibraryProvider {
    private static final String API = "https://api.spotify.com/v1";
    private static final int LIKED_LIMIT = 200;
    private static final int PAGE = 50;
    private static final int MAX_PLAYLISTS = 200;
    private static final int MAX_PLAYLIST_TRACKS = 1000;
    private static SpotifyLibrary instance;

    private final SpotifyAuth auth = new SpotifyAuth();
    private volatile String userId;

    public static synchronized SpotifyLibrary get() {
        if (instance == null) {
            instance = new SpotifyLibrary();
        }
        return instance;
    }

    public SpotifyAuth auth() {
        return auth;
    }

    @Override
    public String nameKey() {
        return "glassify.library.provider.spotify";
    }

    @Override
    public boolean isLoggedIn() {
        return auth.isLoggedIn();
    }

    @Override
    public void logout() {
        auth.logout();
        userId = null;
    }

    @Override
    public boolean canPlay() {
        return true;
    }

    @Override
    public CompletableFuture<List<Track>> likedTracks() {
        return async(() -> {
            List<Track> tracks = new ArrayList<>();
            for (int offset = 0; offset < LIKED_LIMIT; offset += PAGE) {
                JsonObject page = get("/me/tracks?limit=" + PAGE + "&offset=" + offset);
                JsonArray items = page.getAsJsonArray("items");
                for (JsonElement item : items) {
                    addTrack(tracks, item.getAsJsonObject().get("track"));
                }
                if (items.size() < PAGE) {
                    break;
                }
            }
            return tracks;
        });
    }

    @Override
    public CompletableFuture<List<Playlist>> playlists() {
        return async(() -> {
            List<Playlist> playlists = new ArrayList<>();
            List<JsonElement> all = new ArrayList<>();
            for (int offset = 0; offset < MAX_PLAYLISTS; offset += PAGE) {
                JsonArray items = get("/me/playlists?limit=" + PAGE + "&offset=" + offset).getAsJsonArray("items");
                items.forEach(all::add);
                if (items.size() < PAGE) {
                    break;
                }
            }
            for (JsonElement element : all) {
                if (!(element instanceof JsonObject playlist)) {
                    continue;
                }
                // Since February 2026 the track count lives under "items" (formerly "tracks").
                JsonObject counts = playlist.get("items") instanceof JsonObject items ? items
                        : playlist.get("tracks") instanceof JsonObject old ? old : null;
                int total = counts != null && counts.has("total") ? counts.get("total").getAsInt() : 0;
                playlists.add(new Playlist(string(playlist, "id"), string(playlist, "uri"), string(playlist, "name"),
                        total, image(playlist.get("images"))));
            }
            return playlists;
        });
    }

    @Override
    public CompletableFuture<List<Track>> playlistTracks(Playlist playlist) {
        return async(() -> {
            List<Track> tracks = new ArrayList<>();
            for (int offset = 0; offset < MAX_PLAYLIST_TRACKS; offset += 100) {
                JsonArray items = get("/playlists/" + playlist.ref() + "/items?limit=100&offset=" + offset).getAsJsonArray("items");
                for (JsonElement element : items) {
                    JsonObject entry = element.getAsJsonObject();
                    addTrack(tracks, entry.has("item") ? entry.get("item") : entry.get("track"));
                }
                if (items.size() < 100) {
                    break;
                }
            }
            return tracks;
        });
    }

    @Override
    public CompletableFuture<List<Track>> search(String query) {
        return async(() -> {
            List<Track> tracks = new ArrayList<>();
            JsonObject result = get("/search?type=track&limit=10&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
            if (result.get("tracks") instanceof JsonObject found) {
                for (JsonElement item : found.getAsJsonArray("items")) {
                    addTrack(tracks, item);
                }
            }
            return tracks;
        });
    }

    @Override
    public boolean hasQueue() {
        return true;
    }

    @Override
    public CompletableFuture<List<Album>> savedAlbums() {
        return async(() -> {
            List<Album> albums = new ArrayList<>();
            for (int offset = 0; offset < MAX_PLAYLISTS; offset += PAGE) {
                JsonArray items = get("/me/albums?limit=" + PAGE + "&offset=" + offset).getAsJsonArray("items");
                for (JsonElement item : items) {
                    Album album = item instanceof JsonObject saved ? parseAlbum(saved.get("album")) : null;
                    if (album != null) {
                        albums.add(album);
                    }
                }
                if (items.size() < PAGE) {
                    break;
                }
            }
            return albums;
        });
    }

    @Override
    public CompletableFuture<List<Album>> searchAlbums(String query) {
        return async(() -> {
            JsonObject result = get("/search?type=album&limit=10&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
            return result.get("albums") instanceof JsonObject found && found.get("items") instanceof JsonArray items
                    ? parseAlbums(items) : List.of();
        });
    }

    @Override
    public CompletableFuture<List<Track>> albumTracks(Album album) {
        return async(() -> {
            List<Track> tracks = new ArrayList<>();
            for (int offset = 0; offset < 500; offset += PAGE) {
                JsonObject page = get("/albums/" + album.ref() + "/tracks?limit=" + PAGE + "&offset=" + offset);
                JsonArray items = page.getAsJsonArray("items");
                for (JsonElement item : items) {
                    addTrack(tracks, item);
                }
                if (items.size() < PAGE) {
                    break;
                }
            }
            // Album track objects have no images: they all share the album's cover.
            return tracks.stream().map(track -> track.withAlbum(album)).toList();
        });
    }

    /** Album objects of /search; package-private for tests. */
    static List<Album> parseAlbums(JsonArray items) {
        List<Album> albums = new ArrayList<>();
        for (JsonElement element : items) {
            Album album = parseAlbum(element);
            if (album != null) {
                albums.add(album);
            }
        }
        return albums;
    }

    private static Album parseAlbum(JsonElement element) {
        if (!(element instanceof JsonObject album) || string(album, "id") == null) {
            return null;
        }
        return new Album(string(album, "id"), string(album, "uri"), string(album, "name"), artistNames(album),
                image(album.get("images")));
    }

    /**
     * Picture, popular tracks and albums. Each part is optional: Spotify keeps changing what development-mode apps
     * may call, so a refused part (top tracks, say) falls back or is left empty instead of failing the page.
     */
    @Override
    public CompletableFuture<ArtistPage> artistPage(Artist artist) {
        return async(() -> {
            String image = null;
            try {
                image = image(get("/artists/" + artist.ref()).get("images"));
            } catch (IOException e) {
                Glassify.LOGGER.debug("Artist {} details unavailable", artist.ref(), e);
            }
            List<Track> top = new ArrayList<>();
            try {
                for (JsonElement item : get("/artists/" + artist.ref() + "/top-tracks?market=from_token").getAsJsonArray("tracks")) {
                    addTrack(top, item);
                }
            } catch (IOException e) {
                // No top tracks endpoint: the artist's tracks from the search instead.
                JsonObject result = get("/search?type=track&limit=10&q=" + URLEncoder.encode("artist:\"" + artist.name() + "\"",
                        StandardCharsets.UTF_8));
                if (result.get("tracks") instanceof JsonObject found) {
                    for (JsonElement item : found.getAsJsonArray("items")) {
                        addTrack(top, item);
                    }
                }
            }
            List<Album> albums = new ArrayList<>();
            try {
                JsonObject page = get("/artists/" + artist.ref() + "/albums?include_groups=album,single&limit=10");
                if (page.get("items") instanceof JsonArray items) {
                    albums.addAll(parseAlbums(items));
                }
            } catch (IOException e) {
                Glassify.LOGGER.debug("Artist {} albums unavailable", artist.ref(), e);
            }
            return new ArtistPage(artist, image, top, albums);
        });
    }

    private static String artistNames(JsonObject item) {
        List<String> artists = new ArrayList<>();
        if (item.get("artists") instanceof JsonArray list) {
            for (JsonElement artist : list) {
                String name = string(artist.getAsJsonObject(), "name");
                if (name != null) {
                    artists.add(name);
                }
            }
        }
        return String.join(", ", artists);
    }

    @Override
    public CompletableFuture<List<Track>> queue() {
        return async(() -> {
            List<Track> tracks = new ArrayList<>();
            JsonObject json = get("/me/player/queue");
            if (json.get("queue") instanceof JsonArray queue) {
                for (JsonElement item : queue) {
                    addTrack(tracks, item);
                }
            }
            return tracks;
        });
    }

    /** The track Spotify is playing right now (any device), or null. */
    public CompletableFuture<Track> currentTrack() {
        return async(() -> {
            List<Track> tracks = new ArrayList<>();
            JsonObject json = get("/me/player/currently-playing");
            addTrack(tracks, json.get("item"));
            return tracks.isEmpty() ? null : tracks.getFirst();
        });
    }

    /**
     * Whether the track is in the user's liked songs. Uses the 2026 /me/library endpoints and falls back to the
     * older per-type /me/tracks routes if those are refused.
     */
    public CompletableFuture<Boolean> isLiked(Track track) {
        return async(() -> {
            String body;
            try {
                body = send("GET", "/me/library/contains?uris=" + encode(track.uri()), null);
            } catch (SpotifyException e) {
                body = send("GET", "/me/tracks/contains?ids=" + encode(track.id()), null);
            }
            JsonElement result = JsonParser.parseString(body);
            return result.isJsonArray() && !result.getAsJsonArray().isEmpty() && result.getAsJsonArray().get(0).getAsBoolean();
        });
    }

    public CompletableFuture<Void> setLiked(Track track, boolean liked) {
        return async(() -> {
            String method = liked ? "PUT" : "DELETE";
            try {
                send(method, "/me/library?uris=" + encode(track.uri()), "");
            } catch (SpotifyException e) {
                send(method, "/me/tracks?ids=" + encode(track.id()), "");
            }
            return null;
        });
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Plays inside the playlist or the liked songs when possible, so "next" continues through that list. */
    @Override
    public CompletableFuture<Void> play(Track track, Playlist context, boolean fromLiked) {
        return async(() -> {
            JsonObject body = new JsonObject();
            String contextUri = context != null ? context.uri() : fromLiked ? "spotify:user:" + userId() + ":collection" : null;
            if (contextUri != null) {
                body.addProperty("context_uri", contextUri);
                JsonObject offset = new JsonObject();
                offset.addProperty("uri", track.uri());
                body.add("offset", offset);
            } else {
                JsonArray uris = new JsonArray();
                uris.add(track.uri());
                body.add("uris", uris);
            }
            try {
                send("PUT", "/me/player/play", body.toString());
            } catch (SpotifyException e) {
                if (e.status != 404) {
                    throw e;
                }
                // No active device: wake up the first available one with this track.
                send("PUT", "/me/player/play?device_id=" + firstDevice(), body.toString());
            }
            return null;
        });
    }

    private String firstDevice() throws IOException {
        JsonArray devices = get("/me/player/devices").getAsJsonArray("devices");
        String fallback = null;
        for (JsonElement element : devices) {
            JsonObject device = element.getAsJsonObject();
            if ("computer".equals(string(device, "type") == null ? null : string(device, "type").toLowerCase(Locale.ROOT))) {
                return string(device, "id");
            }
            if (fallback == null) {
                fallback = string(device, "id");
            }
        }
        if (fallback == null) {
            throw new IOException("Open Spotify on any device first");
        }
        return fallback;
    }

    @Override
    public boolean hasDevices() {
        return true;
    }

    @Override
    public CompletableFuture<List<Device>> devices() {
        return async(() -> {
            List<Device> result = new ArrayList<>();
            JsonArray devices = get("/me/player/devices").getAsJsonArray("devices");
            for (JsonElement element : devices) {
                JsonObject device = element.getAsJsonObject();
                result.add(new Device(string(device, "id"), string(device, "name"), string(device, "type"),
                        device.has("is_active") && device.get("is_active").getAsBoolean()));
            }
            return result;
        });
    }

    @Override
    public CompletableFuture<Void> transferPlayback(Device device) {
        return async(() -> {
            JsonArray ids = new JsonArray();
            ids.add(device.id());
            JsonObject body = new JsonObject();
            body.add("device_ids", ids);
            body.addProperty("play", true);
            send("PUT", "/me/player", body.toString());
            return null;
        });
    }

    @Override
    public boolean canEditPlaylists() {
        return true;
    }

    @Override
    public CompletableFuture<Playlist> createPlaylist(String name) {
        return async(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("name", name);
            body.addProperty("public", false);
            JsonObject created = JsonParser.parseString(send("POST", "/users/" + userId() + "/playlists", body.toString()))
                    .getAsJsonObject();
            return new Playlist(string(created, "id"), string(created, "uri"), string(created, "name"), 0,
                    image(created.get("images")));
        });
    }

    @Override
    public CompletableFuture<Void> addToPlaylist(Playlist playlist, Track track) {
        return async(() -> {
            JsonArray uris = new JsonArray();
            uris.add(track.uri());
            JsonObject body = new JsonObject();
            body.add("uris", uris);
            send("POST", "/playlists/" + playlist.ref() + "/items", body.toString());
            return null;
        });
    }

    private String userId() throws IOException {
        if (userId == null) {
            userId = string(get("/me"), "id");
        }
        return userId;
    }

    private static final class SpotifyException extends IOException {
        final int status;

        SpotifyException(int status, String message) {
            super(message);
            this.status = status;
        }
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

    private JsonObject get(String path) throws IOException {
        return JsonParser.parseString(send("GET", path, null)).getAsJsonObject();
    }

    private String send(String method, String path, String jsonBody) throws IOException {
        for (int attempt = 0; ; attempt++) {
            Map<String, String> headers = jsonBody != null
                    ? Map.of("Authorization", "Bearer " + auth.accessToken(), "Content-Type", "application/json")
                    : Map.of("Authorization", "Bearer " + auth.accessToken());
            Http.Response response = Http.request(method, API + path, headers,
                    jsonBody != null ? jsonBody : method.equals("GET") ? null : "");
            if (response.status() == 401 && attempt == 0) {
                auth.invalidate();
                continue;
            }
            if (response.status() == 429 && attempt < 2) {
                // Rate limited: wait as asked (capped, we're on a background thread) and try again.
                sleep(Math.clamp(response.retryAfter(), 1, 5) * 1000L);
                continue;
            }
            if (response.status() == 429) {
                throw new SpotifyException(429, "Spotify is rate limiting requests, try again in a moment");
            }
            if (response.status() >= 400) {
                throw new SpotifyException(response.status(), errorMessage(response));
            }
            return response.body().isBlank() ? "{}" : response.body();
        }
    }

    private static void sleep(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted");
        }
    }

    private static String errorMessage(Http.Response response) {
        try {
            JsonObject error = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("error");
            String reason = error.has("reason") ? error.get("reason").getAsString() : null;
            if ("PREMIUM_REQUIRED".equals(reason)) {
                return "Spotify Premium is required to start tracks";
            }
            return error.has("message") ? error.get("message").getAsString() : "HTTP " + response.status();
        } catch (RuntimeException e) {
            return "HTTP " + response.status();
        }
    }

    /** Package-private for tests. */
    static void addTrack(List<Track> tracks, JsonElement element) {
        if (!(element instanceof JsonObject track) || string(track, "uri") == null) {
            return;
        }
        List<String> artists = new ArrayList<>();
        if (track.get("artists") instanceof JsonArray list) {
            for (JsonElement artist : list) {
                String name = string(artist.getAsJsonObject(), "name");
                if (name != null) {
                    artists.add(name);
                }
            }
        }
        String cover = track.get("album") instanceof JsonObject album ? image(album.get("images"))
                : image(track.get("images"));
        List<Artist> artistList = new ArrayList<>();
        if (track.get("artists") instanceof JsonArray list) {
            for (JsonElement artist : list) {
                String id = string(artist.getAsJsonObject(), "id");
                String name = string(artist.getAsJsonObject(), "name");
                if (id != null && name != null) {
                    artistList.add(new Artist(id, name));
                }
            }
        }
        tracks.add(new Track(string(track, "id"), string(track, "uri"), string(track, "name"), String.join(", ", artists),
                track.has("duration_ms") ? track.get("duration_ms").getAsLong() : 0, cover, artistList,
                parseAlbum(track.get("album"))));
    }

    /** The smallest image is plenty for a 20 px list cover. */
    private static String image(JsonElement images) {
        if (!(images instanceof JsonArray array) || array.isEmpty()) {
            return null;
        }
        return string(array.get(array.size() - 1).getAsJsonObject(), "url");
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }
}
