package dev.valkdz.glassify.library;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A music service whose library the Library screen can browse (and, if supported, play from). */
public interface LibraryProvider {
    /**
     * @param uri        what the service needs to play the track (Spotify URI); null when it can't be played
     * @param artists    the artist names joined for display
     * @param artistList the artists with their ids, for opening an artist page (may be empty)
     * @param album      the album the track is on, or null when unknown
     */
    record Track(String id, String uri, String title, String artists, long durationMs, String coverUrl,
                 List<Artist> artistList, Album album) {
        public Track {
            artistList = artistList == null ? List.of() : List.copyOf(artistList);
        }

        public Track(String id, String uri, String title, String artists, long durationMs, String coverUrl) {
            this(id, uri, title, artists, durationMs, coverUrl, List.of(), null);
        }

        public Track withCover(String cover) {
            return new Track(id, uri, title, artists, durationMs, cover, artistList, album);
        }

        public Track withAlbum(Album onAlbum) {
            return new Track(id, uri, title, artists, durationMs, coverUrl != null ? coverUrl : onAlbum.coverUrl(), artistList, onAlbum);
        }
    }

    /** @param ref what the service needs to load the artist page */
    record Artist(String ref, String name) {
    }

    /** An artist's page: picture, popular tracks and discography (albums and singles). */
    record ArtistPage(Artist artist, String imageUrl, List<Track> topTracks, List<Album> albums) {
    }

    /** @param ref whatever the service needs to load the playlist (owner/kind for Yandex, id for Spotify) */
    record Playlist(String ref, String uri, String title, int trackCount, String coverUrl) {
    }

    /** @param ref what the service needs to load the album's tracks; uri plays it as a context (Spotify) */
    record Album(String ref, String uri, String title, String artists, String coverUrl) {
        /** The album as a play context, so the player continues through it. */
        public Playlist asContext() {
            return new Playlist(ref, uri, title, 0, coverUrl);
        }
    }

    /** A player the service can send playback to (Spotify Connect and the like). */
    record Device(String id, String name, String type, boolean active) {
    }

    /** Translation key of the service name. */
    String nameKey();

    boolean isLoggedIn();

    void logout();

    CompletableFuture<List<Track>> likedTracks();

    CompletableFuture<List<Playlist>> playlists();

    CompletableFuture<List<Track>> playlistTracks(Playlist playlist);

    CompletableFuture<List<Track>> search(String query);

    /** Albums saved to the user's library. */
    default CompletableFuture<List<Album>> savedAlbums() {
        return CompletableFuture.completedFuture(List.of());
    }

    default CompletableFuture<List<Album>> searchAlbums(String query) {
        return CompletableFuture.completedFuture(List.of());
    }

    default CompletableFuture<List<Track>> albumTracks(Album album) {
        return CompletableFuture.completedFuture(List.of());
    }

    default CompletableFuture<ArtistPage> artistPage(Artist artist) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Artist pages"));
    }

    default boolean hasQueue() {
        return false;
    }

    /** The upcoming tracks; only called when {@link #hasQueue()}. */
    default CompletableFuture<List<Track>> queue() {
        return CompletableFuture.completedFuture(List.of());
    }

    /** Whether the service can list and switch between playback devices. */
    default boolean hasDevices() {
        return false;
    }

    /** Devices currently reachable from the account; only called when {@link #hasDevices()}. */
    default CompletableFuture<List<Device>> devices() {
        return CompletableFuture.completedFuture(List.of());
    }

    /** Moves playback to {@code device}, keeping whatever is currently playing. */
    default CompletableFuture<Void> transferPlayback(Device device) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Devices"));
    }

    /** Whether the service lets Glassify create playlists and add tracks to them. */
    default boolean canEditPlaylists() {
        return false;
    }

    default CompletableFuture<Playlist> createPlaylist(String name) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Creating playlists"));
    }

    default CompletableFuture<Void> addToPlaylist(Playlist playlist, Track track) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Editing playlists"));
    }

    /** Whether clicking a track can start it. */
    boolean canPlay();

    /**
     * Starts {@code track}; {@code context} is the playlist it was picked from (null for liked tracks / search),
     * so the player continues through the same list.
     */
    CompletableFuture<Void> play(Track track, Playlist context, boolean fromLiked);
}
