package dev.valkdz.glassify.library;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface LibraryProvider {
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

    record Artist(String ref, String name) {
    }

    record ArtistPage(Artist artist, String imageUrl, List<Track> topTracks, List<Album> albums) {
    }

    record Playlist(String ref, String uri, String title, int trackCount, String coverUrl) {
    }

    record Album(String ref, String uri, String title, String artists, String coverUrl) {
        public Playlist asContext() {
            return new Playlist(ref, uri, title, 0, coverUrl);
        }
    }

    record Device(String id, String name, String type, boolean active) {
    }

    String nameKey();

    boolean isLoggedIn();

    void logout();

    CompletableFuture<List<Track>> likedTracks();

    CompletableFuture<List<Playlist>> playlists();

    CompletableFuture<List<Track>> playlistTracks(Playlist playlist);

    CompletableFuture<List<Track>> search(String query);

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

    default CompletableFuture<List<Track>> queue() {
        return CompletableFuture.completedFuture(List.of());
    }

    default boolean hasDevices() {
        return false;
    }

    default CompletableFuture<List<Device>> devices() {
        return CompletableFuture.completedFuture(List.of());
    }

    default CompletableFuture<Void> transferPlayback(Device device) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Devices"));
    }

    boolean canPlay();

    CompletableFuture<Void> play(Track track, Playlist context, boolean fromLiked);
}
