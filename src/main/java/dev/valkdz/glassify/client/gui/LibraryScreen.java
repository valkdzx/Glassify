package dev.valkdz.glassify.client.gui;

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
    /** Width of the now-playing bars that replace the duration of the current track. */
    private static final int NOW_PLAYING_WIDTH = 10;

    /** What the middle shows. */
    private enum Kind { LIKED, QUEUE, PLAYLIST, ALBUM, SEARCH }

    private record View(Kind kind, LibraryProvider.Playlist playlist, LibraryProvider.Album album) {
        static View of(Kind kind) {
            return new View(kind, null, null);
        }
    }

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private final MediaService service = MediaService.get();
    private LibraryProvider provider;
    private View view = View.of(Kind.LIKED);
    /** Where an album opened from the search returns to. */
    private View back;

    private volatile List<LibraryProvider.Track> tracks = List.of();
    private volatile List<LibraryProvider.Album> albums = List.of();
    private volatile List<LibraryProvider.Playlist> playlists = List.of();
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
    private int pressedIndex = -1;
    private long pressedAt;

    private IconButton shuffleButton;
    private IconButton previousButton;
    private IconButton playButton;
    private IconButton nextButton;
    private IconButton repeatButton;
    private GlassSlider volumeSlider;

    public LibraryScreen(Screen parent) {
        super(Component.translatable("glassify.library.title"));
        this.parent = parent;
        this.provider = configuredProvider();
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
            back = null;
            tracks = List.of();
            albums = List.of();
            playlists = List.of();
            request = null;
            playlistsRequest = null;
            loginError = null;
        }

        initPlayerBar();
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
        searchBox.setHint(Component.translatable("glassify.library.search_hint"));
        searchBox.setMaxLength(100);
        searchBox.setValue(query);
        searchBox.setResponder(this::onSearchChanged);
        if (view.kind() == Kind.SEARCH) {
            setInitialFocus(searchBox);
        }

        Component logout = Component.translatable("glassify.library.logout");
        int logoutWidth = font.width(logout) + 18;
        addRenderableWidget(new GlassTextButton(left + panelWidth - PADDING - logoutWidth, top + 7, logoutWidth, 18,
                logout, b -> {
                    provider.logout();
                    request = null;
                    playlistsRequest = null;
                    rebuildWidgets();
                }));
        if (back != null && view.kind() == Kind.ALBUM) {
            addRenderableWidget(new GlassTextButton(contentLeft, top + TOP_BAR + 2, 18, 18, Component.literal("‹"), b -> {
                open(back);
                back = null;
            }));
        }

        if (playlistsRequest == null) {
            loadPlaylists();
        }
        if (request == null) {
            reload();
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
        updatePlayerBar();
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

    private void open(View next) {
        view = next;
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
            back = null;
            view = View.of(Kind.SEARCH);
            scroll = 0;
            scrollTarget = 0;
        }
    }

    @Override
    public void tick() {
        updatePlayerBar();
        if (searchDueAt > 0 && System.currentTimeMillis() >= searchDueAt) {
            searchDueAt = 0;
            reload();
        }
    }

    private void loadPlaylists() {
        CompletableFuture<List<LibraryProvider.Playlist>> future = provider.playlists();
        playlistsRequest = future;
        future.whenComplete((result, failure) -> {
            if (playlistsRequest == future && failure == null) {
                playlists = result;
            }
        });
    }

    /** Loads whatever the middle shows; a newer request makes the old result irrelevant. */
    private void reload() {
        error = null;
        scroll = 0;
        scrollTarget = 0;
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
                CompletableFuture<List<LibraryProvider.Track>> found = provider.search(text);
                CompletableFuture<List<LibraryProvider.Album>> foundAlbums = provider.searchAlbums(text)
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
                    }
                });
            }
            case QUEUE -> track(provider.queue());
            case PLAYLIST -> track(provider.playlistTracks(view.playlist()));
            case ALBUM -> track(provider.albumTracks(view.album()));
            case LIKED -> track(provider.likedTracks());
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
        LibraryProvider.Playlist context = switch (view.kind()) {
            case PLAYLIST -> view.playlist();
            case ALBUM -> view.album().asContext();
            default -> null;
        };
        provider.play(track, context, view.kind() == Kind.LIKED).whenComplete((ignored, failure) ->
                minecraft.execute(() -> {
                    if (failure != null) {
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
            IslandRendering.glassButton(graphics, searchBox.getX() - 8, top + 6, searchBox.getWidth() + 16, 20, 0, true, alpha);
            // The library column and the player bar sit on slightly lighter glass, like Spotify's panels.
            IslandRendering.glassButton(graphics, left + 6, top + TOP_BAR, SIDEBAR_WIDTH - 2, barTop - top - TOP_BAR - 4,
                    0, true, alpha * 0.55f);
        }
        IslandRendering.glassButton(graphics, left + 6, barTop, panelWidth - 12, PLAYER_BAR - 6, 0, true, alpha * 0.55f);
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
        int a = Math.round(255 * alpha()) << 24;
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
        extractSidebar(graphics, mouseX, mouseY, a);
        extractHeader(graphics, a);

        if (loading) {
            centered(graphics, Component.translatable("glassify.library.loading"), a | 0xDCDCE0);
            return;
        }
        if (error != null) {
            centered(graphics, Component.translatable("glassify.library.error", error), a | 0xE5534B);
            return;
        }
        if (view.kind() == Kind.SEARCH && query.trim().length() < 2) {
            centered(graphics, Component.translatable("glassify.library.search_prompt"), a | 0xDCDCE0);
            return;
        }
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
        int base = listTop - (int) Math.floor(scroll);
        if (!albums.isEmpty()) {
            extractAlbums(graphics, base, mouseX, mouseY, a);
        }
        extractTracks(graphics, base + tracksStart(), mouseX, mouseY, a);
        graphics.pose().popMatrix();
        graphics.disableScissor();
        extractScrollbar(graphics, mouseX, mouseY, a);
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
        for (SideEntry entry : entries) {
            if (y + SIDEBAR_ROW >= sideTop && y <= sideBottom) {
                boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= Math.max(y, sideTop) && mouseY < Math.min(y + SIDEBAR_ROW, sideBottom);
                boolean selected = entry.view().equals(view) || entry.view().kind() == view.kind() && entry.view().playlist() == null
                        && view.kind() != Kind.PLAYLIST;
                if (selected || hovered) {
                    IslandRendering.glassButton(graphics, x, y, w, SIDEBAR_ROW - 2, selected ? 1 : 0, true, selected ? 0.8f : 0.5f);
                }
                int coverY = y + (SIDEBAR_ROW - 2 - 20) / 2;
                extractTile(graphics, entry.coverUrl(), entry.icon(), x + 4, coverY, 20, a);
                int textX = x + 30;
                int textWidth = x + w - 4 - textX;
                graphics.text(font, GuiText.fit(font, entry.title(), textWidth, false), textX, y + 4, a | 0xFFFFFF, false);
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
        for (LibraryProvider.Playlist playlist : playlists) {
            entries.add(new SideEntry(new View(Kind.PLAYLIST, playlist, null), playlist.title() == null ? "?" : playlist.title(),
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
        int x = contentLeft + (back != null && view.kind() == Kind.ALBUM ? 24 : 0);
        int y = top + TOP_BAR + 2;
        String title;
        String subtitle;
        String coverUrl = null;
        Icon icon = null;
        switch (view.kind()) {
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
            default -> {
                title = Component.translatable("glassify.library.tab.search").getString();
                subtitle = query.trim();
                icon = Icon.LIBRARY;
            }
        }
        int coverSize = HEADER - 10;
        extractTile(graphics, coverUrl, icon, x, y, coverSize, a);
        int textX = x + coverSize + 10;
        int textWidth = contentRight - textX;
        graphics.text(font, GuiText.fit(font, title == null ? "" : title, textWidth, true), textX, y + 8, a | 0xFFFFFF, false);
        if (subtitle != null && !subtitle.isEmpty()) {
            graphics.text(font, GuiText.fit(font, subtitle, textWidth, false), textX, y + 21, a | 0xDCDCE0, false);
        }
    }

    /** Search: a row of album cards above the tracks. */
    private void extractAlbums(GuiGraphicsExtractor graphics, int y, int mouseX, int mouseY, int a) {
        graphics.text(font, UiFont.bold(Component.translatable("glassify.library.albums")), contentLeft, y + 2, a | 0xFFFFFF, false);
        List<LibraryProvider.Album> list = albums;
        int cardsTop = y + SECTION_LABEL;
        for (int i = 0; i < visibleCards(); i++) {
            LibraryProvider.Album album = list.get(i);
            int x = contentLeft + i * CARD_WIDTH;
            boolean hovered = mouseY >= Math.max(cardsTop, listTop) && mouseY < Math.min(cardsTop + CARD_HEIGHT, listBottom)
                    && mouseX >= x && mouseX < x + CARD_WIDTH - 4;
            if (hovered) {
                IslandRendering.glassButton(graphics, x - 3, cardsTop - 3, CARD_COVER + 6, CARD_HEIGHT, 0, true, 0.6f);
            }
            extractTile(graphics, album.coverUrl(), null, x, cardsTop, CARD_COVER, a);
            graphics.text(font, GuiText.fit(font, album.title() == null ? "?" : album.title(), CARD_COVER, true), x,
                    cardsTop + CARD_COVER + 3, a | 0xFFFFFF, false);
            graphics.text(font, GuiText.fit(font, album.artists(), CARD_COVER, false), x, cardsTop + CARD_COVER + 13,
                    a | 0xDCDCE0, false);
        }
        if (!tracks.isEmpty()) {
            graphics.text(font, UiFont.bold(Component.translatable("glassify.library.tracks")), contentLeft,
                    cardsTop + CARD_HEIGHT + 4, a | 0xFFFFFF, false);
        }
    }

    private int visibleCards() {
        return Math.min(albums.size(), Math.max(1, (contentRight - contentLeft - SCROLLBAR_WIDTH) / CARD_WIDTH));
    }

    /** Where the tracks start in the scrolling list: below the album cards when there are any. */
    private int tracksStart() {
        return albums.isEmpty() ? 2 : SECTION_LABEL + CARD_HEIGHT + 4 + SECTION_LABEL + 2;
    }

    private void extractTracks(GuiGraphicsExtractor graphics, int y0, int mouseX, int mouseY, int a) {
        List<LibraryProvider.Track> list = tracks;
        for (int i = 0; i < list.size(); i++) {
            int y = y0 + i * ROW_HEIGHT;
            if (y + ROW_HEIGHT < listTop || y > listBottom) {
                continue;
            }
            LibraryProvider.Track track = list.get(i);
            extractRow(graphics, i, y, mouseX, mouseY, a, track, provider.canPlay() && track.uri() != null, isPlaying(track));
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
    private float pressScale(int index) {
        if (index != pressedIndex) {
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

    private void extractRow(GuiGraphicsExtractor graphics, int index, int y, int mouseX, int mouseY, int a,
                            LibraryProvider.Track track, boolean playable, boolean current) {
        int x = contentLeft;
        int rowWidth = rowWidth();
        boolean hovered = mouseX >= x && mouseX < x + rowWidth && mouseY >= y && mouseY < y + ROW_HEIGHT
                && mouseY >= listTop && mouseY < listBottom;
        IslandRendering.beginScale(graphics, x + rowWidth / 2f, y + ROW_HEIGHT / 2f, pressScale(index));
        if (hovered) {
            IslandRendering.glassButton(graphics, x - 2, y, rowWidth + 4, ROW_HEIGHT, 0, true, 0.6f);
        }
        int coverY = y + (ROW_HEIGHT - COVER) / 2;
        extractTile(graphics, track.coverUrl(), null, x + 3, coverY, COVER, a);
        if (hovered && playable) {
            // Like Spotify: the cover dims and a play icon appears on it.
            IslandRendering.shape(graphics, IslandRendering.SOLID_ARTWORK, x + 3, coverY, COVER, COVER, (a >>> 25) << 24);
            Icon.PLAY.draw(graphics, x + 3 + (COVER - 12) / 2, coverY + (COVER - 12) / 2, 12, a | 0xFFFFFF);
        }
        int textX = x + COVER + 12;
        String right = Timeline.formatTime(track.durationMs());
        int rightWidth = current ? NOW_PLAYING_WIDTH : font.width(right);
        int textWidth = x + rowWidth - 8 - rightWidth - 8 - textX;
        // The playing track's title takes the cover color, like Spotify's green.
        int titleColor = current ? CoverArt.INSTANCE.accent() & 0xFFFFFF : 0xFFFFFF;
        graphics.text(font, GuiText.fit(font, track.title() == null ? "?" : track.title(), textWidth, true), textX, y + 5,
                a | titleColor, false);
        if (track.artists() != null && !track.artists().isEmpty()) {
            graphics.text(font, GuiText.fit(font, track.artists(), textWidth, false), textX, y + 17, a | 0xDCDCE0, false);
        }
        if (current) {
            extractNowPlaying(graphics, x + rowWidth - 8 - rightWidth, y + ROW_HEIGHT / 2, a);
        } else {
            graphics.text(font, right, x + rowWidth - 8 - rightWidth, y + 11, a | 0xDCDCE0, false);
        }
        graphics.pose().popMatrix();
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
        // The timeline is centred under the controls and as wide as the track info and volume leave room for.
        int center = left + panelWidth / 2;
        int textX = x + coverSize + 8;
        int volumeLeft = volumeSlider.getX() - GlassSlider.ICON_SPACE - 10;
        int timelineWidth = Math.clamp(2 * Math.min(center - (textX + 90), volumeLeft - center), 120, 320);
        int textWidth = Math.max(20, center - timelineWidth / 2 - 10 - textX);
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
        return tracksStart() + tracks.size() * ROW_HEIGHT + 4;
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
        if (event.button() != 0) {
            return false;
        }
        if (timeline.mousePressed(mouseX, mouseY)) {
            return true;
        }
        if (!provider.isLoggedIn()) {
            return false;
        }
        if (inSidebar(mouseX, mouseY)) {
            int index = (int) Math.floor((mouseY - sideTop() + sideScroll) / SIDEBAR_ROW);
            List<SideEntry> entries = sideEntries();
            if (index >= 0 && index < entries.size()) {
                back = null;
                open(entries.get(index).view());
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
        double listY = mouseY - listTop + scroll;
        if (!albums.isEmpty() && listY >= SECTION_LABEL && listY < SECTION_LABEL + CARD_HEIGHT) {
            int card = (int) Math.floor((mouseX - contentLeft) / CARD_WIDTH);
            if (card >= 0 && card < visibleCards()) {
                back = view;
                open(new View(Kind.ALBUM, null, albums.get(card)));
                return true;
            }
            return false;
        }
        int index = (int) Math.floor((listY - tracksStart()) / ROW_HEIGHT);
        List<LibraryProvider.Track> list = tracks;
        if (listY >= tracksStart() && index >= 0 && index < list.size()) {
            pressedIndex = index;
            pressedAt = System.currentTimeMillis();
            play(list.get(index));
            return true;
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
