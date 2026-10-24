package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.showcase.Showcase;
import dev.valkdz.glassify.showcase.ShowcaseLibrary;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.hud.NowPlayingToast;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import dev.valkdz.glassify.yandex.YandexAuth;
import dev.valkdz.glassify.yandex.YandexMusic;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Music library laid out like the Spotify app: the search field on top, the library (liked songs, queue,
 * playlists) on the left, the open list in the middle (search shows albums first, then tracks) and a one-row
 * player along the bottom. Spotify plays a clicked track (official Web API, Premium); Yandex Music is read only.
 */
public class LibraryScreen extends Screen {
    /** Hides Screen.font: the mod font (Minecraft or Inter), refreshed in init. */
    private Font font = UiFont.get();

    private static final int PADDING = 10;
    private static final int TOP_BAR = 32;
    private static final int SIDEBAR_WIDTH = 150;
    private static final int SIDEBAR_ROW = 28;
    private static final int PLAYER_BAR = 46;
    private static final int HEADER = 46;
    private static final int ROW_HEIGHT = 30;
    private static final int COVER = 24;
    private static final int CARD_COVER = 52;
    private static final int CARD_WIDTH = 62;
    private static final int CARD_HEIGHT = CARD_COVER + 24;
    private static final int SECTION_LABEL = 14;
    private static final int SCROLLBAR_WIDTH = 4;
    private static final int CONTROL = 18;
    private static final int CONTROL_GAP = 4;
    private static final long PRESS_MS = 260;
    private static final long NOTICE_MS = 4000;
    private static final long SEARCH_DELAY_MS = 300;
    private static final long LIBRARY_REFRESH_MS = 30_000;
    private static final long QUEUE_REFRESH_MS = 10_000;
    /** Width of the now-playing bars that replace the duration of the current track. */
    private static final int NOW_PLAYING_WIDTH = 10;

    /** What the middle shows. */
    private enum Kind { LIKED, QUEUE, PLAYLIST, ALBUM, ARTIST, SEARCH, LYRICS }

    private record View(Kind kind, LibraryProvider.Playlist playlist, LibraryProvider.Album album, LibraryProvider.Artist artist) {
        static View of(Kind kind) {
            return new View(kind, null, null, null);
        }

        static View playlist(LibraryProvider.Playlist playlist) {
            return new View(Kind.PLAYLIST, playlist, null, null);
        }

        static View album(LibraryProvider.Album album) {
            return new View(Kind.ALBUM, null, album, null);
        }

        static View artist(LibraryProvider.Artist artist) {
            return new View(Kind.ARTIST, null, null, artist);
        }
    }

    /** A clickable area of the list, collected while drawing (later ones win, so links beat their row). */
    private record Link(int x0, int y0, int x1, int y1, Runnable action) {
        boolean contains(double x, double y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    /** One piece of the scrolling list: a section label, album cards or tracks. */
    private sealed interface Block permits LabelBlock, CardsBlock, TracksBlock {
    }

    private record LabelBlock(Component text) implements Block {
    }

    /** @param wrap a grid (discography) instead of a single row (search) */
    private record CardsBlock(List<LibraryProvider.Album> albums, boolean wrap) implements Block {
    }

    private record TracksBlock(List<LibraryProvider.Track> tracks) implements Block {
    }

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private final MediaService service = MediaService.get();
    private LibraryProvider provider;
    private View view = View.of(Kind.LIKED);
    /** Views to go back to (an album or artist opened from a list); the sidebar starts over. */
    private final java.util.ArrayDeque<View> history = new java.util.ArrayDeque<>();
    private final List<Link> links = new java.util.ArrayList<>();
    private volatile LibraryProvider.ArtistPage artistPage;
    private LibraryProvider.Track pressedTrack;

    private volatile List<LibraryProvider.Track> tracks = List.of();
    private volatile List<LibraryProvider.Album> albums = List.of();
    private volatile List<LibraryProvider.Playlist> playlists = List.of();
    private volatile List<LibraryProvider.Album> savedAlbums = List.of();
    /** When the library column and the open list were last refreshed in the background. */
    private long libraryRefreshedAt;
    private long viewRefreshedAt;
    private String lastTrackKey;
    private volatile boolean loading;
    private volatile String error;
    private volatile Component notice;
    private volatile long noticeAt;
    private CompletableFuture<?> request;
    private CompletableFuture<?> playlistsRequest;
    private String query = "";
    private long searchDueAt;

    private int panelWidth;
    private int panelHeight;
    private int left;
    private int top;
    private int contentLeft;
    private int contentRight;
    private int listTop;
    private int listBottom;
    private int barTop;

    /** Shown scroll offsets, easing towards their targets every frame. */
    private double scroll;
    private double scrollTarget;
    private double sideScroll;
    private double sideScrollTarget;
    private long lastFrame;
    private boolean draggingScrollbar;
    private double dragGrabOffset;
    private final HoverAnimation scrollbarHover = new HoverAnimation();
    private final ScreenAnimation animation = new ScreenAnimation();
    private final Timeline timeline = new Timeline();
    private EditBox searchBox;
    private String loginError;
    private long pressedAt;

    private IconButton shuffleButton;
    private IconButton previousButton;
    private IconButton playButton;
    private IconButton nextButton;
    private IconButton repeatButton;
    private GlassSlider volumeSlider;
    private IconButton lyricsButton;
    private IconButton likeButton;
    private IconButton devicesButton;
    private final LyricsPanel lyricsPanel = new LyricsPanel();

    /** A small flyout list: either the playback devices or "add to playlist" targets for one track. */
    private record PopupEntry(Component label, boolean active, Runnable action) {
    }

    private List<PopupEntry> popupEntries;
    private int popupX, popupY, popupWidth;
    private List<LibraryProvider.Device> devices = List.of();

    private boolean showPlaylistPrompt;
    private EditBox playlistNameBox;
    private LibraryProvider.Track pendingPlaylistTrack;

    // Animations: hover fades per item, the sliding library selection, lists appearing row by row, header fade.
    private final HoverMap<Object> hovers = new HoverMap<>();
    private final Transition listAppear = new Transition(280);
    private final Transition headerFade = new Transition(240);
    /** Set by the loaders (worker threads) when fresh content arrived; the next frame starts listAppear. */
    private volatile boolean appearPending;
    private float selectionY = Float.NaN;
    private float selectionAlpha;
    private long selectionFrame;

    public LibraryScreen(Screen parent) {
        super(Component.translatable("glassify.library.title"));
        this.parent = parent;
        this.provider = configuredProvider();
    }

    /** Where lists come from: the service itself, or with invented names in showcase mode. */
    private LibraryProvider data() {
        return Showcase.enabled() ? new ShowcaseLibrary(provider) : provider;
    }

    /** The service is picked in the settings. */
    private LibraryProvider configuredProvider() {
        return "yandex".equals(config.libraryProvider) ? YandexMusic.get() : SpotifyLibrary.get();
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void init() {
        font = UiFont.get();
        panelWidth = Math.min(width - 16, Math.max(460, Math.min(660, width - 40)));
        panelHeight = Math.min(height - 16, Math.max(260, Math.min(380, height - 40)));
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        contentLeft = left + SIDEBAR_WIDTH + PADDING;
        contentRight = left + panelWidth - PADDING;
        barTop = top + panelHeight - PLAYER_BAR;
        listTop = top + TOP_BAR + HEADER;
        listBottom = barTop - 4;
        searchBox = null;

        LibraryProvider configured = configuredProvider();
        if (configured != provider) {
            provider = configured;
            view = View.of(Kind.LIKED);
            history.clear();
            tracks = List.of();
            albums = List.of();
            playlists = List.of();
            savedAlbums = List.of();
            request = null;
            playlistsRequest = null;
            loginError = null;
        }

        initPlayerBar();
        // Closes the library (logging out of the service is in the settings).
        addRenderableWidget(new IconButton(left + panelWidth - PADDING - 18, top + 7, 18, Icon.CLOSE,
                Component.translatable("gui.done"), this::onClose));
        if (!provider.isLoggedIn()) {
            initLogin();
            return;
        }

        // Search on top, always there like in Spotify; typing switches the middle to the results.
        int searchWidth = Math.min(300, panelWidth - SIDEBAR_WIDTH - 120);
        int searchX = contentLeft + (contentRight - contentLeft - searchWidth) / 2;
        searchBox = addRenderableWidget(new EditBox(font, searchX + 8, top + 11, searchWidth - 16, 12,
                Component.translatable("glassify.library.search")));
        searchBox.setBordered(false);
        // The hint is drawn by the screen (vanilla's has a heavy shadow).
        searchBox.setMaxLength(100);
        searchBox.setValue(query);
        searchBox.setResponder(this::onSearchChanged);
        if (view.kind() == Kind.SEARCH) {
            setInitialFocus(searchBox);
        }

        if (!history.isEmpty()) {
            addRenderableWidget(new GlassTextButton(contentLeft, top + TOP_BAR + 2, 18, 18, Component.literal("‹"),
                    b -> show(history.pop())));
        }
        if (data().canEditPlaylists()) {
            addRenderableWidget(new GlassTextButton(left + SIDEBAR_WIDTH - 20, top + TOP_BAR - 14, 16, 16, Component.literal("+"),
                    b -> promptNewPlaylist(null)));
        }

        if (playlistsRequest == null) {
            loadPlaylists();
        }
        if (request == null) {
            reload();
        }

        if (showPlaylistPrompt) {
            int boxWidth = 220;
            int boxX = left + (panelWidth - boxWidth) / 2;
            int boxY = top + panelHeight / 2 - 10;
            playlistNameBox = addRenderableWidget(new EditBox(font, boxX + 8, boxY, boxWidth - 16, 14,
                    Component.translatable("glassify.library.playlist_name")));
            playlistNameBox.setMaxLength(100);
            setInitialFocus(playlistNameBox);
            addRenderableWidget(new GlassTextButton(boxX, boxY + 20, boxWidth / 2 - 2, 18,
                    Component.translatable("glassify.library.create"), b -> submitNewPlaylist()));
            addRenderableWidget(new GlassTextButton(boxX + boxWidth / 2 + 2, boxY + 20, boxWidth / 2 - 2, 18,
                    Component.translatable("gui.cancel"), b -> cancelPlaylistPrompt()));
        }
    }

    /** One-row player along the bottom: track on the left, controls and timeline centred, volume on the right. */
    private void initPlayerBar() {
        int center = left + panelWidth / 2;
        int rowWidth = 5 * CONTROL + 4 * CONTROL_GAP;
        int x = center - rowWidth / 2;
        int y = barTop + 5;
        int step = CONTROL + CONTROL_GAP;
        shuffleButton = addRenderableWidget(new IconButton(x, y, CONTROL, Icon.SHUFFLE,
                Component.translatable("glassify.button.shuffle"), service::toggleShuffle));
        previousButton = addRenderableWidget(new IconButton(x + step, y, CONTROL, Icon.PREVIOUS,
                Component.translatable("glassify.button.previous"), service::previous));
        playButton = addRenderableWidget(new IconButton(x + 2 * step, y, CONTROL, Icon.PLAY,
                Component.translatable("glassify.button.play"), service::togglePlay));
        nextButton = addRenderableWidget(new IconButton(x + 3 * step, y, CONTROL, Icon.NEXT,
                Component.translatable("glassify.button.next"), service::next));
        repeatButton = addRenderableWidget(new IconButton(x + 4 * step, y, CONTROL, Icon.REPEAT,
                Component.translatable("glassify.button.repeat"), service::cycleRepeat));

        MediaState state = service.state();
        int sliderWidth = 64;
        int sliderX = left + panelWidth - PADDING - GlassSlider.VALUE_SPACE - sliderWidth;
        volumeSlider = addRenderableWidget(new GlassSlider(sliderX, barTop + (PLAYER_BAR - 16) / 2, sliderWidth, 16,
                Icon.VOLUME, null, state != null && state.hasVolume() ? state.volume() / 100.0 : 1.0,
                v -> Math.round(v * 100) + "%", v -> service.setVolume((int) Math.round(v * 100))));
        // Lyrics and devices (left of the volume) and the heart (after the track info), like Spotify's player bar.
        int lyricsX = sliderX - GlassSlider.ICON_SPACE - 4 - CONTROL;
        lyricsButton = addRenderableWidget(new IconButton(lyricsX, barTop + (PLAYER_BAR - 6 - CONTROL) / 2, CONTROL, Icon.LYRICS,
                Component.translatable("glassify.library.lyrics"), this::toggleLyrics));
        devicesButton = addRenderableWidget(new IconButton(lyricsX - CONTROL_GAP - CONTROL, barTop + (PLAYER_BAR - 6 - CONTROL) / 2,
                CONTROL, Icon.DEVICES, Component.translatable("glassify.library.devices"), this::openDevicesPopup));
        devicesButton.visible = data().hasDevices();
        likeButton = addRenderableWidget(new IconButton(barTextRight() + 4, barTop + (PLAYER_BAR - 6 - 16) / 2, 16,
                Icon.HEART_OUTLINE, Component.translatable("glassify.button.like"), LikeController.INSTANCE::toggle).popOnPress());
        updatePlayerBar();
    }

    /** Lists reachable playback devices (Spotify Connect) so the user can pick where to play. */
    private void openDevicesPopup() {
        popupEntries = List.of();
        popupWidth = 140;
        data().devices().whenComplete((result, failure) -> minecraft.execute(() -> {
            if (failure != null) {
                showNotice(Component.translatable("glassify.library.error", rootMessage(failure)));
                popupEntries = null;
                return;
            }
            devices = result;
            List<PopupEntry> entries = new java.util.ArrayList<>();
            for (LibraryProvider.Device device : result) {
                entries.add(new PopupEntry(Component.literal(device.name() == null ? "?" : device.name()), device.active(),
                        () -> data().transferPlayback(device).whenComplete((ignored, err) -> minecraft.execute(() -> {
                            if (err != null) {
                                showNotice(Component.translatable("glassify.library.error", rootMessage(err)));
                            }
                        }))));
            }
            if (entries.isEmpty()) {
                entries.add(new PopupEntry(Component.translatable("glassify.library.no_devices"), false, () -> {}));
            }
            popupEntries = entries;
            popupX = Math.min(devicesButton.getX(), width - popupWidth - 4);
            popupY = devicesButton.getY() - (entries.size() * 18 + 8) - 4;
        }));
    }

    /** Lists the user's playlists (plus "new playlist") so a track can be added to one. */
    private void openAddToPlaylistPopup(LibraryProvider.Track track, int anchorX, int anchorY) {
        List<PopupEntry> entries = new java.util.ArrayList<>();
        entries.add(new PopupEntry(Component.translatable("glassify.library.new_playlist"), false,
                () -> promptNewPlaylist(track)));
        for (LibraryProvider.Playlist playlist : playlists) {
            entries.add(new PopupEntry(Component.literal(playlist.title() == null ? "?" : playlist.title()), false,
                    () -> data().addToPlaylist(playlist, track).whenComplete((ignored, failure) -> minecraft.execute(() -> {
                        showNotice(failure != null ? Component.translatable("glassify.library.error", rootMessage(failure))
                                : Component.translatable("glassify.library.added_to_playlist", playlist.title()));
                    }))));
        }
        popupEntries = entries;
        popupWidth = 150;
        popupX = Math.min(anchorX, width - popupWidth - 4);
        popupY = Math.min(anchorY, height - (entries.size() * 18 + 8) - 4);
    }

    /** Opens the "name your playlist" prompt; {@code forTrack} is added to it once created, if not null. */
    private void promptNewPlaylist(LibraryProvider.Track forTrack) {
        pendingPlaylistTrack = forTrack;
        showPlaylistPrompt = true;
        popupEntries = null;
        rebuildWidgets();
    }

    private void submitNewPlaylist() {
        String name = playlistNameBox != null ? playlistNameBox.getValue().trim() : "";
        if (name.isEmpty()) {
            return;
        }
        LibraryProvider.Track forTrack = pendingPlaylistTrack;
        showPlaylistPrompt = false;
        pendingPlaylistTrack = null;
        rebuildWidgets();
        data().createPlaylist(name).whenComplete((playlist, failure) -> minecraft.execute(() -> {
            if (failure != null) {
                showNotice(Component.translatable("glassify.library.error", rootMessage(failure)));
                return;
            }
            loadPlaylists();
            if (forTrack != null) {
                data().addToPlaylist(playlist, forTrack);
            }
            open(View.playlist(playlist));
        }));
    }

    private void cancelPlaylistPrompt() {
        showPlaylistPrompt = false;
        pendingPlaylistTrack = null;
        rebuildWidgets();
    }

    /** The lyrics of the playing track fill the middle; pressing again goes back. */
    private void toggleLyrics() {
        if (view.kind() == Kind.LYRICS) {
            show(history.isEmpty() ? View.of(Kind.LIKED) : history.pop());
        } else {
            open(View.of(Kind.LYRICS));
        }
    }

    // Player bar layout: track info on the left, the timeline centred, lyrics and volume on the right.
    private int barCoverSize() {
        return PLAYER_BAR - 16;
    }

    private int barTextX() {
        return left + 14 + barCoverSize() + 8;
    }

    private int timelineWidth() {
        int center = left + panelWidth / 2;
        int rightLimit = left + panelWidth - PADDING - GlassSlider.VALUE_SPACE - 64 - GlassSlider.ICON_SPACE - 8 - CONTROL - 10;
        return Math.clamp(2 * Math.min(center - (barTextX() + 110), rightLimit - center), 120, 320);
    }

    /** Where the title may end: before the timeline, leaving room for the heart. */
    private int barTextRight() {
        return left + panelWidth / 2 - timelineWidth() / 2 - 10 - 20;
    }

    private void updatePlayerBar() {
        MediaState state = service.state();
        boolean has = state != null;
        playButton.setIcon(has && state.playing() ? Icon.PAUSE : Icon.PLAY);
        playButton.active = has && state.canToggle();
        previousButton.active = has && state.canPrevious();
        nextButton.active = has && state.canNext();
        shuffleButton.active = has && state.canShuffle() && state.shuffle() != null;
        shuffleButton.setHighlighted(has && Boolean.TRUE.equals(state.shuffle()));
        MediaState.RepeatMode repeat = has ? state.repeat() : MediaState.RepeatMode.OFF;
        repeatButton.active = has && state.canRepeat() && repeat != MediaState.RepeatMode.UNKNOWN;
        repeatButton.setIcon(repeat == MediaState.RepeatMode.TRACK ? Icon.REPEAT_ONE : Icon.REPEAT);
        repeatButton.setHighlighted(repeat == MediaState.RepeatMode.TRACK || repeat == MediaState.RepeatMode.LIST);
        LikeController.INSTANCE.update(likeButton, state);
        lyricsButton.setHighlighted(view.kind() == Kind.LYRICS);
        devicesButton.visible = data().hasDevices();
        volumeSlider.active = has && state.hasVolume();
        if (has && state.hasVolume() && !volumeSlider.isDragging()) {
            volumeSlider.sync(state.volume() / 100.0);
        }
    }

    /** Yandex logs in with a device code, Spotify with a browser link caught on 127.0.0.1. */
    private void initLogin() {
        int buttonWidth = 170;
        int x = left + (panelWidth - buttonWidth) / 2;
        int y = top + 120;
        String url = null;
        String code = null;
        if (provider instanceof YandexMusic yandex && yandex.auth().pending() != null) {
            url = yandex.auth().pending().verificationUrl();
            code = yandex.auth().pending().userCode();
        } else if (provider instanceof SpotifyLibrary spotify && spotify.auth().pending() != null) {
            url = spotify.auth().pending().url();
        }
        if (url == null) {
            addRenderableWidget(new GlassTextButton(x, y, buttonWidth, 20,
                    Component.translatable(provider instanceof SpotifyLibrary ? "glassify.library.login_spotify" : "glassify.library.login"),
                    b -> startLogin()));
            return;
        }
        String openUrl = url;
        String copied = code != null ? code : url;
        addRenderableWidget(new GlassTextButton(x, y + 20, buttonWidth, 20,
                Component.translatable("glassify.library.open_device"), b -> Util.getPlatform().openUri(openUrl)));
        addRenderableWidget(new GlassTextButton(x, y + 44, buttonWidth, 20,
                Component.translatable(code != null ? "glassify.library.copy_code" : "glassify.library.copy_link"), b -> {
                    minecraft.keyboardHandler.setClipboard(copied);
                    b.setMessage(Component.translatable("glassify.library.copied"));
                }));
    }

    private void startLogin() {
        try {
            CompletableFuture<Void> result;
            if (provider instanceof YandexMusic yandex) {
                result = yandex.auth().startLogin().result();
            } else {
                result = ((SpotifyLibrary) provider).auth().startLogin().result();
            }
            loginError = null;
            result.whenComplete((ignored, failure) -> minecraft.execute(() -> {
                if (failure != null && !result.isCancelled()) {
                    loginError = failure.getMessage();
                }
                request = null;
                playlistsRequest = null;
                rebuildWidgets();
            }));
        } catch (IOException e) {
            loginError = e.getMessage();
        }
        rebuildWidgets();
    }

    // ---------------------------------------------------------------- loading

    /** Opens a view from a link, remembering the current one for the back button. */
    private void open(View next) {
        if (!next.equals(view)) {
            history.push(view);
            show(next);
        }
    }

    private void show(View next) {
        view = next;
        headerFade.start();
        scroll = 0;
        scrollTarget = 0;
        request = null;
        rebuildWidgets();
    }

    /** Searching waits until typing pauses, instead of one request per key. */
    private void onSearchChanged(String text) {
        if (text.equals(query)) {
            return;
        }
        query = text;
        searchDueAt = System.currentTimeMillis() + SEARCH_DELAY_MS;
        if (view.kind() != Kind.SEARCH) {
            history.clear();
            view = View.of(Kind.SEARCH);
            scroll = 0;
            scrollTarget = 0;
        }
    }

    @Override
    public void tick() {
        updatePlayerBar();
        refreshInBackground();
        if (searchDueAt > 0 && System.currentTimeMillis() >= searchDueAt) {
            searchDueAt = 0;
            reload();
        }
    }

    /** Playlists and saved albums for the library column. */
    private void loadPlaylists() {
        libraryRefreshedAt = System.currentTimeMillis();
        CompletableFuture<List<LibraryProvider.Album>> albumsFuture = data().savedAlbums();
        albumsFuture.whenComplete((result, failure) -> {
            if (failure != null) {
                Glassify.LOGGER.warn("Could not load the saved albums", failure);
            } else {
                savedAlbums = result;
            }
        });
        CompletableFuture<List<LibraryProvider.Playlist>> future = data().playlists();
        playlistsRequest = future;
        future.whenComplete((result, failure) -> {
            if (playlistsRequest != future) {
                return;
            }
            if (failure != null) {
                Glassify.LOGGER.warn("Could not load the playlists", failure);
                showNotice(Component.translatable("glassify.library.error", rootMessage(failure)));
            } else {
                playlists = result;
            }
        });
    }

    /**
     * Keeps the data current while the screen is open: the library column every 30 s, the open list every 30 s
     * (the queue every 10 s and whenever the track changes). Quietly: no loading state, the scroll stays.
     */
    private void refreshInBackground() {
        if (!provider.isLoggedIn() || !config.libraryAutoRefresh) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - libraryRefreshedAt > LIBRARY_REFRESH_MS) {
            loadPlaylists();
        }
        MediaState state = service.state();
        String trackKey = state != null ? state.key() : null;
        boolean trackChanged = !java.util.Objects.equals(trackKey, lastTrackKey);
        lastTrackKey = trackKey;
        long interval = view.kind() == Kind.QUEUE ? QUEUE_REFRESH_MS : LIBRARY_REFRESH_MS;
        boolean due = now - viewRefreshedAt > interval || view.kind() == Kind.QUEUE && trackChanged;
        if (!due || loading || request == null || !request.isDone()) {
            return;
        }
        viewRefreshedAt = now;
        View refreshed = view;
        CompletableFuture<List<LibraryProvider.Track>> future = switch (refreshed.kind()) {
            case LIKED -> data().likedTracks();
            case QUEUE -> data().queue();
            case PLAYLIST -> data().playlistTracks(refreshed.playlist());
            case ALBUM -> data().albumTracks(refreshed.album());
            default -> null;
        };
        if (future == null) {
            return;
        }
        future.whenComplete((result, failure) -> {
            // Dropped if the user opened something else meanwhile, or a visible reload started.
            if (failure == null && view == refreshed && !loading) {
                tracks = result;
            }
        });
    }

    /** Loads whatever the middle shows; a newer request makes the old result irrelevant. */
    private void reload() {
        error = null;
        scroll = 0;
        scrollTarget = 0;
        viewRefreshedAt = System.currentTimeMillis();
        switch (view.kind()) {
            case SEARCH -> {
                String text = query.trim();
                if (text.length() < 2) {
                    tracks = List.of();
                    albums = List.of();
                    loading = false;
                    request = CompletableFuture.completedFuture(null);
                    return;
                }
                CompletableFuture<List<LibraryProvider.Track>> found = data().search(text);
                CompletableFuture<List<LibraryProvider.Album>> foundAlbums = data().searchAlbums(text)
                        .exceptionally(failure -> List.of());
                CompletableFuture<Void> both = found.thenAcceptBoth(foundAlbums, (t, a) -> {
                });
                request = both;
                loading = true;
                both.whenComplete((ignored, failure) -> {
                    if (request != both) {
                        return;
                    }
                    loading = false;
                    if (failure != null) {
                        error = rootMessage(failure);
                    } else {
                        tracks = found.join();
                        albums = foundAlbums.join();
                        appearPending = true;
                    }
                });
            }
            case QUEUE -> track(data().queue());
            case PLAYLIST -> track(data().playlistTracks(view.playlist()));
            case ARTIST -> {
                CompletableFuture<LibraryProvider.ArtistPage> future = data().artistPage(view.artist());
                request = future;
                loading = true;
                artistPage = null;
                future.whenComplete((page, failure) -> {
                    if (request != future) {
                        return;
                    }
                    loading = false;
                    if (failure != null) {
                        error = rootMessage(failure);
                    } else {
                        artistPage = page;
                        tracks = page.topTracks();
                        albums = page.albums();
                        appearPending = true;
                    }
                });
            }
            case ALBUM -> track(data().albumTracks(view.album()));
            case LIKED -> track(data().likedTracks());
            case LYRICS -> {
                tracks = List.of();
                albums = List.of();
                loading = false;
                request = CompletableFuture.completedFuture(null);
            }
        }
    }

    private void track(CompletableFuture<List<LibraryProvider.Track>> future) {
        request = future;
        loading = true;
        albums = List.of();
        future.whenComplete((result, failure) -> {
            if (request != future) {
                return;
            }
            loading = false;
            if (failure != null) {
                error = rootMessage(failure);
            } else {
                tracks = result;
                appearPending = true;
            }
        });
    }

    private static String rootMessage(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }

    private void play(LibraryProvider.Track track) {
        if (!provider.canPlay() || track.uri() == null) {
            showNotice(Component.translatable("glassify.library.read_only"));
            return;
        }
        // Search and artist pages play the track inside its album, like a click in the album itself (a bare track
        // list was not started reliably); "next" then continues through that album.
        LibraryProvider.Playlist context = switch (view.kind()) {
            case PLAYLIST -> view.playlist();
            case ALBUM -> view.album().asContext();
            case SEARCH, ARTIST -> track.album() != null && track.album().uri() != null ? track.album().asContext() : null;
            default -> null;
        };
        provider.play(track, context, view.kind() == Kind.LIKED).whenComplete((ignored, failure) ->
                minecraft.execute(() -> {
                    if (failure != null) {
                        Glassify.LOGGER.warn("Could not play {}", track.uri(), failure);
                        showNotice(Component.translatable("glassify.library.error", rootMessage(failure)));
                    } else {
                        NowPlayingToast.show(track.title(), track.coverUrl());
                    }
                }));
    }

    private void showNotice(Component text) {
        notice = text;
        noticeAt = System.currentTimeMillis();
    }

    @Override
    public void added() {
        super.added();
        animation.start();
        service.startWatching();
    }

    @Override
    public void removed() {
        timeline.mouseReleased();
        service.stopWatching();
        super.removed();
    }

    @Override
    public void onClose() {
        animation.close(() -> minecraft.gui.setScreen(parent));
    }

    private float alpha() {
        return animation.alpha();
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            super.extractBackground(graphics, mouseX, mouseY, partialTick);
        }
        animation.update(children());
        float alpha = alpha();
        animation.begin(graphics, left + panelWidth / 2f, top + panelHeight / 2f);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, panelWidth, panelHeight, 14, alpha);
        if (searchBox != null) {
            IslandRendering.glassRect(graphics, searchBox.getX() - 8, top + 6, searchBox.getWidth() + 16, 20, 10, alpha * 1.4f);
            // The library column and the player bar sit on slightly lighter glass, like Spotify's panels.
            IslandRendering.glassRect(graphics, left + 6, top + TOP_BAR, SIDEBAR_WIDTH - 2, barTop - top - TOP_BAR - 4, 10, alpha);
        }
        IslandRendering.glassRect(graphics, left + 6, barTop, panelWidth - 12, PLAYER_BAR - 6, 10, alpha);
        if (showPlaylistPrompt) {
            graphics.fill(left, top, left + panelWidth, top + panelHeight, Anim.withAlpha(0xFF000000, alpha * 0.6f));
            int boxWidth = 220;
            int boxX = left + (panelWidth - boxWidth) / 2;
            int boxY = top + panelHeight / 2 - 10;
            IslandRendering.glassRect(graphics, boxX - 8, boxY - 18, boxWidth + 16, 66, 10, alpha);
        }
        animation.end(graphics);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        animation.begin(graphics, left + panelWidth / 2f, top + panelHeight / 2f);
        extractContent(graphics, mouseX, mouseY, partialTick);
        animation.end(graphics);
    }

    private void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        animateScroll();
        extractContentInner(graphics, mouseX, mouseY, partialTick);
        extractPopup(graphics, mouseX, mouseY);
    }

    private void extractContentInner(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        int a = Math.round(255 * alpha()) << 24;
        if (showPlaylistPrompt) {
            int boxWidth = 220;
            int boxX = left + (panelWidth - boxWidth) / 2;
            int boxY = top + panelHeight / 2 - 10;
            graphics.text(font, UiFont.bold(Component.translatable("glassify.library.new_playlist")), boxX, boxY - 14,
                    a | 0xFFFFFF, false);
            return;
        }
        extractPlayerBar(graphics, mouseX, mouseY, a);
        Component currentNotice = notice;
        if (currentNotice != null && System.currentTimeMillis() - noticeAt < NOTICE_MS) {
            UiFont.centered(graphics, font, currentNotice, left + panelWidth / 2, top + panelHeight + 6, a | 0xFFFFFF);
        }
        if (!provider.isLoggedIn()) {
            extractLogin(graphics, a);
            return;
        }
        graphics.text(font, UiFont.bold(Component.translatable(provider.nameKey())), left + PADDING + 2, top + 12, a | 0xFFFFFF, false);
        if (searchBox != null && searchBox.getValue().isEmpty()) {
            graphics.text(font, Component.translatable("glassify.library.search_hint"), searchBox.getX(), searchBox.getY() + 2,
                    Anim.withAlpha(0xFFDCDCE0, (a >>> 24) / 255f * 0.6f), false);
        }
        extractSidebar(graphics, mouseX, mouseY, a);
        extractHeader(graphics, a);

        if (loading) {
            // A soft pulse while waiting.
            float pulse = 0.55f + 0.45f * (float) Math.sin(System.currentTimeMillis() / 260.0);
            centered(graphics, Component.translatable("glassify.library.loading"), Anim.withAlpha(0xFFDCDCE0, (a >>> 24) / 255f * pulse));
            return;
        }
        if (error != null) {
            centered(graphics, Component.translatable("glassify.library.error", error), a | 0xE5534B);
            return;
        }
        if (view.kind() == Kind.LYRICS) {
            links.clear();
            lyricsPanel.draw(graphics, font, service.state(), contentLeft - 12, listTop, contentRight - contentLeft + 12,
                    listBottom - listTop, mouseX, mouseY, (a >>> 24) / 255f);
            return;
        }
        if (view.kind() == Kind.SEARCH && query.trim().length() < 2) {
            centered(graphics, Component.translatable("glassify.library.search_prompt"), a | 0xDCDCE0);
            return;
        }
        links.clear();
        if (tracks.isEmpty() && albums.isEmpty()) {
            centered(graphics, Component.translatable(view.kind() == Kind.SEARCH ? "glassify.library.search_empty"
                    : "glassify.library.empty"), a | 0xDCDCE0);
            return;
        }
        graphics.enableScissor(contentLeft - 4, listTop, contentRight + 4, listBottom);
        // Rows sit on whole GUI pixels; the fractional rest of the scroll is a pose offset, so scrolling
        // moves in real screen pixels instead of 2-3 pixel steps.
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, (float) -(scroll - Math.floor(scroll)));
        if (appearPending) {
            appearPending = false;
            listAppear.start();
        }
        int y = listTop - (int) Math.floor(scroll);
        for (Block block : blocks()) {
            switch (block) {
                case LabelBlock label -> graphics.text(font, UiFont.bold(label.text().copy()), contentLeft, y + 4,
                        scaleAlpha(a, listAppear.value()) | 0xFFFFFF, false);
                case CardsBlock cards -> extractCards(graphics, cards, y, mouseX, mouseY, a);
                case TracksBlock list -> extractTracks(graphics, list.tracks(), y, mouseX, mouseY, a);
            }
            y += height(block);
        }
        graphics.pose().popMatrix();
        graphics.disableScissor();
        extractScrollbar(graphics, mouseX, mouseY, a);
    }

    /** The flyout list opened by the devices button or a track's "add to playlist" icon. */
    private void extractPopup(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (popupEntries == null || popupEntries.isEmpty()) {
            return;
        }
        int rowH = 18;
        int h = popupEntries.size() * rowH + 8;
        int x = Math.clamp(popupX, 4, Math.max(4, width - popupWidth - 4));
        int y = Math.clamp(popupY, 4, Math.max(4, height - h - 4));
        popupX = x;
        popupY = y;
        IslandRendering.glassRect(graphics, x, y, popupWidth, h, 10, 1f);
        for (int i = 0; i < popupEntries.size(); i++) {
            PopupEntry entry = popupEntries.get(i);
            int ry = y + 4 + i * rowH;
            boolean hovered = mouseX >= x && mouseX < x + popupWidth && mouseY >= ry && mouseY < ry + rowH;
            if (hovered) {
                IslandRendering.glassButton(graphics, x + 2, ry, popupWidth - 4, rowH - 1, 1, true, 0.5f);
            }
            int color = entry.active() ? 0xFF000000 | (CoverArt.INSTANCE.accent() & 0xFFFFFF) : 0xFFFFFFFF;
            graphics.text(font, GuiText.fit(font, entry.label().getString(), popupWidth - 16, false), x + 8, ry + 5, color, false);
        }
    }

    /** What the list shows: search has albums then tracks, an artist popular tracks then the discography. */
    private List<Block> blocks() {
        List<Block> blocks = new java.util.ArrayList<>();
        List<LibraryProvider.Track> shownTracks = tracks;
        List<LibraryProvider.Album> shownAlbums = albums;
        if (view.kind() == Kind.ARTIST) {
            if (!shownTracks.isEmpty()) {
                blocks.add(new LabelBlock(Component.translatable("glassify.library.popular")));
                blocks.add(new TracksBlock(shownTracks));
            }
            if (!shownAlbums.isEmpty()) {
                blocks.add(new LabelBlock(Component.translatable("glassify.library.discography")));
                blocks.add(new CardsBlock(shownAlbums, true));
            }
            return blocks;
        }
        if (!shownAlbums.isEmpty()) {
            blocks.add(new LabelBlock(Component.translatable("glassify.library.albums")));
            blocks.add(new CardsBlock(shownAlbums, false));
            if (!shownTracks.isEmpty()) {
                blocks.add(new LabelBlock(Component.translatable("glassify.library.tracks")));
            }
        }
        blocks.add(new TracksBlock(shownTracks));
        return blocks;
    }

    private int height(Block block) {
        return switch (block) {
            case LabelBlock label -> SECTION_LABEL + 4;
            case CardsBlock cards -> cardRows(cards) * (CARD_HEIGHT + 6);
            case TracksBlock list -> list.tracks().size() * ROW_HEIGHT;
        };
    }

    private int cardsPerRow() {
        return Math.max(1, (contentRight - contentLeft - SCROLLBAR_WIDTH) / CARD_WIDTH);
    }

    private int cardRows(CardsBlock cards) {
        return cards.wrap() ? (cards.albums().size() + cardsPerRow() - 1) / cardsPerRow() : 1;
    }

    /** {@code a} (alpha in the top byte) times {@code factor}. */
    private static int scaleAlpha(int a, float factor) {
        return Math.round((a >>> 24) * Anim.clamp01(factor)) << 24;
    }

    /** Rows and cards fade and rise in one after another when a list arrives. */
    private float appear(int index) {
        return listAppear.value(Math.min(index, 14) * 22L);
    }

    /** Album cards: a row (search) or a grid (discography). Clicking one opens the album. */
    private void extractCards(GuiGraphicsExtractor graphics, CardsBlock cards, int y, int mouseX, int mouseY, int a) {
        int perRow = cardsPerRow();
        int count = cards.wrap() ? cards.albums().size() : Math.min(cards.albums().size(), perRow);
        for (int i = 0; i < count; i++) {
            LibraryProvider.Album album = cards.albums().get(i);
            int x = contentLeft + (i % perRow) * CARD_WIDTH;
            int cardTop = y + 3 + (i / perRow) * (CARD_HEIGHT + 6);
            if (cardTop + CARD_HEIGHT < listTop || cardTop > listBottom) {
                continue;
            }
            boolean hovered = mouseY >= Math.max(cardTop, listTop) && mouseY < Math.min(cardTop + CARD_HEIGHT, listBottom)
                    && mouseX >= x && mouseX < x + CARD_WIDTH - 4;
            float h = hovers.update(album, hovered);
            float shown = appear(i);
            int cardAlpha = scaleAlpha(a, shown);
            graphics.pose().pushMatrix();
            graphics.pose().translate(0, (1 - shown) * 8);
            IslandRendering.beginScale(graphics, x + CARD_COVER / 2f, cardTop + CARD_HEIGHT / 2f, 1 + 0.04f * h);
            if (h > 0.01f) {
                // Cover, title and artist line all inside the bubble.
                IslandRendering.glassButton(graphics, x - 4, cardTop - 4, CARD_COVER + 8, CARD_HEIGHT + 4, 0, true, 0.6f * h * shown);
            }
            extractTile(graphics, album.coverUrl(), null, x, cardTop, CARD_COVER, cardAlpha);
            graphics.text(font, GuiText.fit(font, album.title() == null ? "?" : album.title(), CARD_COVER, true), x,
                    cardTop + CARD_COVER + 3, cardAlpha | 0xFFFFFF, false);
            graphics.text(font, GuiText.fit(font, album.artists(), CARD_COVER, false), x, cardTop + CARD_COVER + 13,
                    cardAlpha | 0xDCDCE0, false);
            graphics.pose().popMatrix();
            graphics.pose().popMatrix();
            link(x - 3, cardTop - 3, x + CARD_COVER + 3, cardTop + CARD_HEIGHT - 3, () -> open(View.album(album)));
        }
    }

    /** Registers a clickable area, clipped to the visible list. */
    private void link(int x0, int y0, int x1, int y1, Runnable action) {
        int top = Math.max(y0, listTop);
        int bottom = Math.min(y1, listBottom);
        if (bottom > top) {
            links.add(new Link(x0, top, x1, bottom, action));
        }
    }

    /** Smooth scrolling: both lists glide to the wheel / scrollbar target instead of jumping. */
    private void animateScroll() {
        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : Math.min(0.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        double ease = 1 - Math.exp(-18 * dt);
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll());
        scroll += (scrollTarget - scroll) * ease;
        if (Math.abs(scrollTarget - scroll) < 0.05) {
            scroll = scrollTarget;
        }
        sideScrollTarget = Math.clamp(sideScrollTarget, 0, maxSideScroll());
        sideScroll += (sideScrollTarget - sideScroll) * ease;
    }

    private void extractSidebar(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int a) {
        int x = left + 10;
        int w = SIDEBAR_WIDTH - 10;
        graphics.text(font, UiFont.bold(Component.translatable("glassify.library.media")), x + 4, top + TOP_BAR + 6,
                a | 0xFFFFFF, false);
        int sideTop = sideTop();
        int sideBottom = barTop - 8;
        graphics.enableScissor(x - 2, sideTop, x + w + 2, sideBottom);
        int y = sideTop - (int) Math.round(sideScroll);
        List<SideEntry> entries = sideEntries();
        // The selection bubble glides to the open entry and fades out for views that aren't in the column.
        int selected = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).view().equals(view)) {
                selected = i;
            }
        }
        long now = System.nanoTime();
        float dt = selectionFrame == 0 ? 0 : Math.min(0.1f, (now - selectionFrame) / 1e9f);
        selectionFrame = now;
        if (selected >= 0) {
            float target = selected * SIDEBAR_ROW;
            selectionY = Float.isNaN(selectionY) || selectionAlpha < 0.02f ? target : Anim.approach(selectionY, target, dt, 14);
        }
        selectionAlpha = Anim.approach(selectionAlpha, selected >= 0 ? 1 : 0, dt, 12);
        if (selectionAlpha > 0.01f && !Float.isNaN(selectionY)) {
            IslandRendering.glassButton(graphics, x, Math.round(y + selectionY), w, SIDEBAR_ROW - 2, 1, true,
                    0.8f * selectionAlpha * ((a >>> 24) / 255f));
        }
        for (SideEntry entry : entries) {
            if (y + SIDEBAR_ROW >= sideTop && y <= sideBottom) {
                boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= Math.max(y, sideTop) && mouseY < Math.min(y + SIDEBAR_ROW, sideBottom);
                float h = hovers.update(entry.view(), hovered && !entry.view().equals(view));
                if (h > 0.01f) {
                    IslandRendering.glassButton(graphics, x, y, w, SIDEBAR_ROW - 2, 0, true, 0.5f * h * ((a >>> 24) / 255f));
                }
                int coverY = y + (SIDEBAR_ROW - 2 - 20) / 2;
                extractTile(graphics, entry.coverUrl(), entry.icon(), x + 4, coverY, 20, a);
                int textX = x + 30;
                int textWidth = x + w - 4 - textX;
                // Single-line entries (liked songs, queue) are centred on the cover.
                int titleY = entry.subtitle() != null ? y + 4 : y + (SIDEBAR_ROW - 2 - 8) / 2;
                graphics.text(font, GuiText.fit(font, entry.title(), textWidth, false), textX, titleY, a | 0xFFFFFF, false);
                if (entry.subtitle() != null) {
                    graphics.text(font, GuiText.fit(font, entry.subtitle(), textWidth, false), textX, y + 14,
                            Anim.withAlpha(0xFFDCDCE0, (a >>> 24) / 255f * 0.7f), false);
                }
            }
            y += SIDEBAR_ROW;
        }
        graphics.disableScissor();
    }

    /** A rounded cover, or an icon on a tinted square when there's no cover (liked songs, queue). */
    private void extractTile(GuiGraphicsExtractor graphics, String coverUrl, Icon icon, int x, int y, int size, int a) {
        Identifier cover = coverUrl != null ? RemoteImages.INSTANCE.get(coverUrl) : null;
        if (cover != null) {
            IslandRendering.roundedTexture(graphics, cover, x, y, size, a | 0xFFFFFF);
            return;
        }
        int tint = icon != null ? CoverArt.INSTANCE.accent() & 0xFFFFFF : 0x2A2A2E;
        IslandRendering.shape(graphics, IslandRendering.SOLID_ARTWORK, x, y, size, size, Anim.withAlpha(0xFF000000 | tint,
                (a >>> 24) / 255f * (icon != null ? 0.55f : 1)));
        if (icon != null) {
            int iconSize = Math.round(size * 0.55f);
            icon.draw(graphics, x + (size - iconSize) / 2, y + (size - iconSize) / 2, iconSize, a | 0xFFFFFF);
        }
    }

    private record SideEntry(View view, String title, String subtitle, String coverUrl, Icon icon) {
    }

    private List<SideEntry> sideEntries() {
        List<SideEntry> entries = new java.util.ArrayList<>();
        entries.add(new SideEntry(View.of(Kind.LIKED), Component.translatable("glassify.library.tab.liked").getString(),
                null, null, Icon.HEART));
        if (provider.hasQueue()) {
            entries.add(new SideEntry(View.of(Kind.QUEUE), Component.translatable("glassify.library.tab.queue").getString(),
                    null, null, Icon.LIBRARY));
        }
        for (LibraryProvider.Album album : savedAlbums) {
            entries.add(new SideEntry(View.album(album), album.title() == null ? "?" : album.title(),
                    Component.translatable("glassify.library.album_by", album.artists()).getString(), album.coverUrl(), null));
        }
        for (LibraryProvider.Playlist playlist : playlists) {
            entries.add(new SideEntry(View.playlist(playlist), playlist.title() == null ? "?" : playlist.title(),
                    Component.translatable("glassify.library.track_count", playlist.trackCount()).getString(),
                    playlist.coverUrl(), null));
        }
        return entries;
    }

    private int sideTop() {
        return top + TOP_BAR + 20;
    }

    private double maxSideScroll() {
        return Math.max(0, sideEntries().size() * SIDEBAR_ROW - (barTop - 8 - sideTop()));
    }

    /** Cover, title and a line about the open list. */
    private void extractHeader(GuiGraphicsExtractor graphics, int a) {
        int x = contentLeft + (history.isEmpty() ? 0 : 24);
        int y = top + TOP_BAR + 2;
        String title;
        String subtitle;
        String coverUrl = null;
        Icon icon = null;
        switch (view.kind()) {
            case LYRICS -> {
                MediaState playing = service.state();
                title = playing != null && playing.title() != null ? playing.title()
                        : Component.translatable("glassify.library.lyrics").getString();
                subtitle = playing != null ? playing.artist() : null;
                icon = Icon.LYRICS;
            }
            case LIKED -> {
                title = Component.translatable("glassify.library.tab.liked").getString();
                subtitle = Component.translatable("glassify.library.track_count", tracks.size()).getString();
                icon = Icon.HEART;
            }
            case QUEUE -> {
                title = Component.translatable("glassify.library.tab.queue").getString();
                subtitle = Component.translatable("glassify.library.track_count", tracks.size()).getString();
                icon = Icon.LIBRARY;
            }
            case PLAYLIST -> {
                title = view.playlist().title();
                subtitle = Component.translatable("glassify.library.track_count", view.playlist().trackCount()).getString();
                coverUrl = view.playlist().coverUrl();
            }
            case ALBUM -> {
                title = view.album().title();
                subtitle = view.album().artists();
                coverUrl = view.album().coverUrl();
            }
            case ARTIST -> {
                title = view.artist().name();
                subtitle = Component.translatable("glassify.library.artist").getString();
                LibraryProvider.ArtistPage page = artistPage;
                coverUrl = page != null ? page.imageUrl() : null;
                icon = Icon.LIBRARY;
            }
            default -> {
                title = Component.translatable("glassify.library.tab.search").getString();
                subtitle = query.trim();
                icon = Icon.LIBRARY;
            }
        }
        int coverSize = HEADER - 10;
        float fade = headerFade.value();
        a = scaleAlpha(a, fade);
        y += Math.round((1 - fade) * 4);
        extractTile(graphics, coverUrl, icon, x, y, coverSize, a);
        int textX = x + coverSize + 10;
        int textWidth = contentRight - textX;
        graphics.text(font, GuiText.fit(font, title == null ? "" : title, textWidth, true), textX, y + 8, a | 0xFFFFFF, false);
        if (subtitle != null && !subtitle.isEmpty()) {
            graphics.text(font, GuiText.fit(font, subtitle, textWidth, false), textX, y + 21, a | 0xDCDCE0, false);
        }
    }

    private void extractTracks(GuiGraphicsExtractor graphics, List<LibraryProvider.Track> list, int y0, int mouseX, int mouseY, int a) {
        for (int i = 0; i < list.size(); i++) {
            int y = y0 + i * ROW_HEIGHT;
            if (y + ROW_HEIGHT < listTop || y > listBottom) {
                continue;
            }
            LibraryProvider.Track track = list.get(i);
            float shown = appear(i);
            graphics.pose().pushMatrix();
            graphics.pose().translate(0, (1 - shown) * 8);
            extractRow(graphics, y, mouseX, mouseY, scaleAlpha(a, shown), track, provider.canPlay() && track.uri() != null,
                    isPlaying(track));
            graphics.pose().popMatrix();
        }
    }

    /** Whether the track is the one Windows reports as playing (matched by title and artist). */
    private static boolean isPlaying(LibraryProvider.Track track) {
        MediaState state = MediaService.get().state();
        if (state == null || state.title() == null || track.title() == null || !state.title().equalsIgnoreCase(track.title())) {
            return false;
        }
        return state.artist() == null || track.artists() == null
                || track.artists().toLowerCase(Locale.ROOT).contains(firstArtist(state.artist()).toLowerCase(Locale.ROOT));
    }

    private static String firstArtist(String artist) {
        int comma = artist.indexOf(',');
        return comma > 0 ? artist.substring(0, comma).trim() : artist;
    }

    /** How far a clicked row is pushed in: dips to 0.95 and springs back. */
    private float pressScale(LibraryProvider.Track track) {
        if (track != pressedTrack) {
            return 1;
        }
        float t = (System.currentTimeMillis() - pressedAt) / (float) PRESS_MS;
        if (t >= 1) {
            return 1;
        }
        return 1 - 0.05f * (float) Math.sin(Math.PI * Math.pow(t, 0.7));
    }

    private int rowWidth() {
        // Leave room for the scrollbar on the right.
        return contentRight - contentLeft - SCROLLBAR_WIDTH - 6;
    }

    private void extractRow(GuiGraphicsExtractor graphics, int y, int mouseX, int mouseY, int a,
                            LibraryProvider.Track track, boolean playable, boolean current) {
        int x = contentLeft;
        int rowWidth = rowWidth();
        boolean hovered = mouseX >= x && mouseX < x + rowWidth && mouseY >= y && mouseY < y + ROW_HEIGHT
                && mouseY >= listTop && mouseY < listBottom;
        // The whole row (artwork and empty space) plays the track; the title and artists below are links on top.
        link(x - 2, y, x + rowWidth + 2, y + ROW_HEIGHT, () -> press(track));
        IslandRendering.beginScale(graphics, x + rowWidth / 2f, y + ROW_HEIGHT / 2f, pressScale(track));
        float h = hovers.update(track, hovered);
        if (h > 0.01f) {
            IslandRendering.glassButton(graphics, x - 2, y, rowWidth + 4, ROW_HEIGHT, 0, true, 0.6f * h * ((a >>> 24) / 255f));
        }
        int coverY = y + (ROW_HEIGHT - COVER) / 2;
        extractTile(graphics, track.coverUrl(), null, x + 3, coverY, COVER, a);
        if (h > 0.01f && playable) {
            // Like Spotify: the cover dims and a play icon pops in on it.
            IslandRendering.shape(graphics, IslandRendering.SOLID_ARTWORK, x + 3, coverY, COVER, COVER, scaleAlpha(a, h * 0.5f));
            IslandRendering.beginScale(graphics, x + 3 + COVER / 2f, coverY + COVER / 2f, 0.6f + 0.4f * h);
            Icon.PLAY.draw(graphics, x + 3 + (COVER - 12) / 2, coverY + (COVER - 12) / 2, 12, scaleAlpha(a, h) | 0xFFFFFF);
            graphics.pose().popMatrix();
        }
        int textX = x + COVER + 12;
        String right = Timeline.formatTime(track.durationMs());
        int rightWidth = current ? NOW_PLAYING_WIDTH : font.width(right);
        boolean canEdit = data().canEditPlaylists();
        int addSpace = canEdit ? 14 : 0;
        int textWidth = x + rowWidth - 8 - rightWidth - 8 - addSpace - textX;
        // The playing track's title takes the cover color, like Spotify's green.
        int titleColor = current ? CoverArt.INSTANCE.accent() & 0xFFFFFF : 0xFFFFFF;
        Component title = GuiText.fit(font, track.title() == null ? "?" : track.title(), textWidth, true);
        // The title opens the track's album (unless that album is already open).
        boolean albumLink = track.album() != null && !(view.kind() == Kind.ALBUM && track.album().ref().equals(view.album().ref()));
        int titleWidth = font.width(title);
        boolean titleHovered = albumLink && mouseX >= textX && mouseX < textX + titleWidth && mouseY >= y + 3 && mouseY < y + 14
                && mouseY >= listTop && mouseY < listBottom;
        graphics.text(font, titleHovered ? underlined(title) : title, textX, y + 5, a | titleColor, false);
        if (albumLink) {
            link(textX, y + 3, textX + titleWidth, y + 14, () -> open(View.album(track.album())));
        }
        extractArtists(graphics, track, textX, y + 17, textWidth, mouseX, mouseY, a);
        if (current) {
            extractNowPlaying(graphics, x + rowWidth - 8 - rightWidth, y + ROW_HEIGHT / 2, a);
        } else {
            graphics.text(font, right, x + rowWidth - 8 - rightWidth, y + 11, a | 0xDCDCE0, false);
        }
        if (canEdit) {
            // A small "add to playlist" plus, left of the duration, like Spotify's row menu.
            int plusX = x + rowWidth - 8 - rightWidth - 8 - 10;
            int plusY = y + 5;
            if (h > 0.01f) {
                graphics.text(font, "+", plusX, plusY, scaleAlpha(a, h) | 0xFFDCDCE0, false);
            }
            link(plusX - 4, y, plusX + 10, y + ROW_HEIGHT, () -> openAddToPlaylistPopup(track, plusX - 4, y + ROW_HEIGHT));
        }
        graphics.pose().popMatrix();
    }

    /** The artists, each one a link to its page and underlined on hover, like Spotify. */
    private void extractArtists(GuiGraphicsExtractor graphics, LibraryProvider.Track track, int x, int y, int maxWidth,
                                int mouseX, int mouseY, int a) {
        List<LibraryProvider.Artist> artists = track.artistList();
        int color = a | 0xDCDCE0;
        if (artists.isEmpty()) {
            if (track.artists() != null && !track.artists().isEmpty()) {
                graphics.text(font, GuiText.fit(font, track.artists(), maxWidth, false), x, y, color, false);
            }
            return;
        }
        int end = x + maxWidth;
        int cursor = x;
        for (int i = 0; i < artists.size(); i++) {
            LibraryProvider.Artist artist = artists.get(i);
            String separator = i > 0 ? ", " : "";
            if (!separator.isEmpty()) {
                graphics.text(font, separator, cursor, y, color, false);
                cursor += font.width(separator);
            }
            Component name = GuiText.fit(font, artist.name(), Math.max(0, end - cursor), false);
            int width = font.width(name);
            boolean self = view.kind() == Kind.ARTIST && artist.ref().equals(view.artist().ref());
            boolean hovered = !self && mouseX >= cursor && mouseX < cursor + width && mouseY >= y - 2 && mouseY < y + 10
                    && mouseY >= listTop && mouseY < listBottom;
            graphics.text(font, hovered ? underlined(name) : name, cursor, y, hovered ? a | 0xFFFFFF : color, false);
            if (!self) {
                link(cursor, y - 2, cursor + width, y + 10, () -> open(View.artist(artist)));
            }
            cursor += width;
            if (cursor >= end) {
                break;
            }
        }
    }

    private static Component underlined(Component text) {
        return text.copy().withStyle(style -> style.withUnderlined(true));
    }

    private void press(LibraryProvider.Track track) {
        pressedTrack = track;
        pressedAt = System.currentTimeMillis();
        play(track);
    }

    /** Spotify-style "now playing" bars; they rest low while paused. */
    private void extractNowPlaying(GuiGraphicsExtractor graphics, int x, int centerY, int a) {
        MediaState state = MediaService.get().state();
        boolean playing = state != null && state.playing();
        double time = System.currentTimeMillis() / 1000.0;
        int color = a | (CoverArt.INSTANCE.accent() & 0xFFFFFF);
        for (int i = 0; i < 3; i++) {
            float level = playing ? 0.35f + 0.65f * (float) Math.abs(Math.sin(time * (5.1 + i * 1.7) + i * 1.3)) : 0.3f;
            int barHeight = Math.max(2, Math.round(10 * level));
            IslandRendering.shape(graphics, IslandRendering.SOLID, x + i * 4, centerY + 5 - barHeight, 2, barHeight, color);
        }
    }

    /** Cover and title on the left, the timeline under the controls. */
    private void extractPlayerBar(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int a) {
        MediaState state = service.state();
        int x = left + 14;
        int coverSize = PLAYER_BAR - 16;
        int coverY = barTop + (PLAYER_BAR - 6 - coverSize) / 2;
        if (state == null || !CoverArt.INSTANCE.drawRounded(graphics, service.thumbnail(), x, coverY, coverSize, a | 0xFFFFFF)) {
            IslandRendering.shape(graphics, IslandRendering.SOLID_ARTWORK, x, coverY, coverSize, coverSize, a | 0x2A2A2E);
        }
        // The timeline is centred under the controls; the title stops before the heart.
        int center = left + panelWidth / 2;
        int textX = barTextX();
        int timelineWidth = timelineWidth();
        int textWidth = Math.max(20, barTextRight() - textX);
        if (state != null) {
            String title = state.title() != null ? state.title() : Component.translatable("glassify.unknown_title").getString();
            graphics.text(font, GuiText.fit(font, title, textWidth, true), textX, coverY + 4, a | 0xFFFFFF, false);
            if (state.artist() != null) {
                graphics.text(font, GuiText.fit(font, state.artist(), textWidth, false), textX, coverY + 16,
                        Anim.withAlpha(CoverArt.INSTANCE.secondaryText(), (a >>> 24) / 255f), false);
            }
            timeline.draw(graphics, font, state, center - timelineWidth / 2, barTop + CONTROL + 9, timelineWidth,
                    mouseX, mouseY, (a >>> 24) / 255f);
        } else {
            graphics.text(font, Component.translatable("glassify.library.nothing_playing"), textX, coverY + 10, a | 0xDCDCE0, false);
        }
    }

    private void extractLogin(GuiGraphicsExtractor graphics, int a) {
        int centerX = left + panelWidth / 2;
        boolean spotify = provider instanceof SpotifyLibrary;
        UiFont.centered(graphics, font, UiFont.bold(Component.translatable(spotify ? "glassify.library.login_title_spotify"
                : "glassify.library.login_title")), centerX, top + 40, a | 0xFFFFFF);
        graphics.textWithWordWrap(font, Component.translatable(spotify ? "glassify.library.login_hint_spotify" : "glassify.library.login_hint"),
                left + 40, top + 58, panelWidth - 80, a | 0xDCDCE0, false);
        if (provider instanceof YandexMusic yandex && yandex.auth().pending() != null) {
            YandexAuth.DeviceLogin login = yandex.auth().pending();
            UiFont.centered(graphics, font, Component.translatable("glassify.library.enter_code", login.verificationUrl()),
                    centerX, top + 96, a | 0xDCDCE0);
            graphics.pose().pushMatrix();
            graphics.pose().translate(centerX, top + 110);
            graphics.pose().scale(2, 2);
            UiFont.centered(graphics, font, UiFont.bold(Component.literal(login.userCode())), 0, 0, a | 0xFFFFFF);
            graphics.pose().popMatrix();
        } else if (provider instanceof SpotifyLibrary library && library.auth().pending() != null) {
            UiFont.centered(graphics, font, Component.translatable("glassify.library.waiting_browser"), centerX, top + 112, a | 0xDCDCE0);
        }
        if (loginError != null) {
            UiFont.centered(graphics, font, Component.translatable("glassify.library.error", loginError), centerX,
                    barTop - 16, a | 0xE5534B);
        }
    }

    private void centered(GuiGraphicsExtractor graphics, Component text, int color) {
        UiFont.centered(graphics, font, text, (contentLeft + contentRight) / 2, (listTop + listBottom) / 2 - 4, color);
    }

    // ---------------------------------------------------------------- scrollbar

    private double contentHeight() {
        return blocks().stream().mapToInt(this::height).sum() + 4;
    }

    private double maxScroll() {
        return Math.max(0, contentHeight() - (listBottom - listTop));
    }

    private int scrollbarX() {
        return contentRight - SCROLLBAR_WIDTH;
    }

    private int thumbHeight() {
        int track = listBottom - listTop - 4;
        return (int) Math.max(18, track * Math.min(1, (listBottom - listTop) / Math.max(1, contentHeight())));
    }

    private int thumbY() {
        int track = listBottom - listTop - 4 - thumbHeight();
        double max = maxScroll();
        return listTop + 2 + (int) Math.round(max <= 0 ? 0 : track * scroll / max);
    }

    private boolean overScrollbar(double mouseX, double mouseY) {
        return maxScroll() > 0 && mouseX >= scrollbarX() - 3 && mouseX < scrollbarX() + SCROLLBAR_WIDTH + 3
                && mouseY >= listTop && mouseY < listBottom;
    }

    private void extractScrollbar(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int a) {
        if (maxScroll() <= 0) {
            return;
        }
        float h = scrollbarHover.update(draggingScrollbar || overScrollbar(mouseX, mouseY));
        int x = scrollbarX();
        int alpha = a >>> 24;
        IslandRendering.shape(graphics, IslandRendering.SOLID, x, listTop + 2, SCROLLBAR_WIDTH, listBottom - listTop - 4,
                Math.round(alpha * (0.10f + 0.08f * h)) << 24 | 0xFFFFFF);
        IslandRendering.shape(graphics, IslandRendering.SOLID, x, thumbY(), SCROLLBAR_WIDTH, thumbHeight(),
                Math.round(alpha * (0.45f + 0.4f * h)) << 24 | 0xFFFFFF);
    }

    /** Moves the list so the thumb's top sits at {@code thumbTop}. */
    private void scrollThumbTo(double thumbTop) {
        int track = listBottom - listTop - 4 - thumbHeight();
        double fraction = track <= 0 ? 0 : (thumbTop - listTop - 2) / track;
        scrollTarget = Math.clamp(fraction, 0, 1) * maxScroll();
        scroll = scrollTarget;
    }

    // ---------------------------------------------------------------- input

    private boolean inSidebar(double mouseX, double mouseY) {
        return mouseX >= left + 6 && mouseX < left + SIDEBAR_WIDTH + 4 && mouseY >= sideTop() && mouseY < barTop - 8;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (view.kind() == Kind.LYRICS && lyricsPanel.scrolled(mouseX, mouseY, vertical)) {
            return true;
        }
        if (inSidebar(mouseX, mouseY)) {
            sideScrollTarget = Math.clamp(sideScrollTarget - vertical * SIDEBAR_ROW * 1.5, 0, maxSideScroll());
        } else {
            scrollTarget = Math.clamp(scrollTarget - vertical * ROW_HEIGHT * 1.5, 0, maxScroll());
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingScrollbar) {
            scrollThumbTo(event.y() - dragGrabOffset);
            return true;
        }
        return timeline.mouseDragged(event.x()) || super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScrollbar) {
            draggingScrollbar = false;
            return true;
        }
        return timeline.mouseReleased() || super.mouseReleased(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        double mouseX = event.x();
        double mouseY = event.y();
        if (popupEntries != null) {
            int rowH = 18;
            int h = popupEntries.size() * rowH + 8;
            if (mouseX >= popupX && mouseX < popupX + popupWidth && mouseY >= popupY && mouseY < popupY + h) {
                int index = (int) ((mouseY - popupY - 4) / rowH);
                if (index >= 0 && index < popupEntries.size()) {
                    popupEntries.get(index).action().run();
                }
            }
            popupEntries = null;
            return true;
        }
        if (event.button() != 0) {
            return false;
        }
        if (timeline.mousePressed(mouseX, mouseY)) {
            return true;
        }
        if (view.kind() == Kind.LYRICS && lyricsPanel.click(mouseX, mouseY, service.state())) {
            return true;
        }
        if (!provider.isLoggedIn()) {
            return false;
        }
        if (inSidebar(mouseX, mouseY)) {
            int index = (int) Math.floor((mouseY - sideTop() + sideScroll) / SIDEBAR_ROW);
            List<SideEntry> entries = sideEntries();
            if (index >= 0 && index < entries.size()) {
                history.clear();
                show(entries.get(index).view());
                return true;
            }
            return false;
        }
        if (overScrollbar(mouseX, mouseY)) {
            // Grab the thumb where it was clicked; clicking the track jumps the thumb there.
            int thumbTop = thumbY();
            boolean onThumb = mouseY >= thumbTop && mouseY < thumbTop + thumbHeight();
            dragGrabOffset = onThumb ? mouseY - thumbTop : thumbHeight() / 2.0;
            draggingScrollbar = true;
            scrollThumbTo(mouseY - dragGrabOffset);
            return true;
        }
        if (loading || mouseY < listTop || mouseY >= listBottom || mouseX < contentLeft || mouseX >= scrollbarX() - 6) {
            return false;
        }
        // Links collected while drawing; the last one registered (title, artist) wins over its row.
        for (int i = links.size() - 1; i >= 0; i--) {
            if (links.get(i).contains(mouseX, mouseY)) {
                links.get(i).action().run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
