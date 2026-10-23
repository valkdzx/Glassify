package dev.valkdz.glassify.library;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A music service whose library the Library screen can browse (and, if supported, play from). */
public interface LibraryProvider {
    /** @param uri what the service needs to play the track (Spotify URI); null when it can't be played */
    record Track(String id, String uri, String title, String artists, long durationMs, String coverUrl) {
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

    /** Translation key of the service name. */
    String nameKey();

    boolean isLoggedIn();

    void logout();

    CompletableFuture<List<Track>> likedTracks();

    CompletableFuture<List<Playlist>> playlists();

    CompletableFuture<List<Track>> playlistTracks(Playlist playlist);

    CompletableFuture<List<Track>> search(String query);

    default CompletableFuture<List<Album>> searchAlbums(String query) {
        return CompletableFuture.completedFuture(List.of());
    }

    default CompletableFuture<List<Track>> albumTracks(Album album) {
        return CompletableFuture.completedFuture(List.of());
    }

    default boolean hasQueue() {
        return false;
    }

    /** The upcoming tracks; only called when {@link #hasQueue()}. */
    default CompletableFuture<List<Track>> queue() {
        return CompletableFuture.completedFuture(List.of());
    }

    /** Whether clicking a track can start it. */
    boolean canPlay();

    /**
     * Starts {@code track}; {@code context} is the playlist it was picked from (null for liked tracks / search),
     * so the player continues through the same list.
     */
    CompletableFuture<Void> play(Track track, Playlist context, boolean fromLiked);
}
