package dev.valkdz.glassify.showcase;

import dev.valkdz.glassify.library.LibraryProvider;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * A library provider whose lists come back with invented names and white covers (showcase mode). Ids, URIs and
 * refs stay real, so opening, playing and liking still act on the real items.
 */
public final class ShowcaseLibrary implements LibraryProvider {
    private final LibraryProvider real;

    public ShowcaseLibrary(LibraryProvider real) {
        this.real = real;
    }

    private static CompletableFuture<List<Track>> tracks(CompletableFuture<List<Track>> future) {
        return future.thenApply(list -> list.stream().map(Showcase::track).toList());
    }

    private static CompletableFuture<List<Album>> albums(CompletableFuture<List<Album>> future) {
        return future.thenApply(list -> list.stream().map(Showcase::album).toList());
    }

    @Override
    public String nameKey() {
        return real.nameKey();
    }

    @Override
    public boolean isLoggedIn() {
        return real.isLoggedIn();
    }

    @Override
    public void logout() {
        real.logout();
    }

    @Override
    public CompletableFuture<List<Track>> likedTracks() {
        return tracks(real.likedTracks());
    }

    @Override
    public CompletableFuture<List<Playlist>> playlists() {
        return real.playlists().thenApply(list -> list.stream().map(Showcase::playlist).toList());
    }

    @Override
    public CompletableFuture<List<Track>> playlistTracks(Playlist playlist) {
        return tracks(real.playlistTracks(playlist));
    }

    @Override
    public CompletableFuture<List<Track>> search(String query) {
        return tracks(real.search(query));
    }

    @Override
    public CompletableFuture<List<Album>> savedAlbums() {
        return albums(real.savedAlbums());
    }

    @Override
    public CompletableFuture<List<Album>> searchAlbums(String query) {
        return albums(real.searchAlbums(query));
    }

    @Override
    public CompletableFuture<List<Track>> albumTracks(Album album) {
        return tracks(real.albumTracks(album));
    }

    @Override
    public CompletableFuture<ArtistPage> artistPage(Artist artist) {
        return real.artistPage(artist).thenApply(Showcase::artistPage);
    }

    @Override
    public boolean hasQueue() {
        return real.hasQueue();
    }

    @Override
    public CompletableFuture<List<Track>> queue() {
        return tracks(real.queue());
    }

    @Override
    public boolean canPlay() {
        return real.canPlay();
    }

    @Override
    public CompletableFuture<Void> play(Track track, Playlist context, boolean fromLiked) {
        return real.play(track, context, fromLiked);
    }
}
