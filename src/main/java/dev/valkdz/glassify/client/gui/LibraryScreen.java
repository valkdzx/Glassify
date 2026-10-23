package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.client.hud.NowPlayingToast;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import dev.valkdz.glassify.yandex.YandexAuth;
import dev.valkdz.glassify.yandex.YandexMusic;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Music library on a glass panel, for Spotify (official Web API; click a track to play it, Premium) and
 * Yandex Music (unofficial API; read only): liked tracks, playlists (with their tracks) and search.
 */
public class LibraryScreen extends Screen {
    /** Hides Screen.font: the mod font (Minecraft or Inter), refreshed in init. */
    private Font font = UiFont.get();
    private static final long PRESS_MS = 260;
    /** Width of the now-playing bars that replace the duration of the current track. */
    private static final int NOW_PLAYING_WIDTH = 10;
    private int pressedIndex = -1;
    private long pressedAt;
    private static final int PANEL_WIDTH = 420;
    private static final int PANEL_HEIGHT = 280;
    private static final int PADDING = 12;
    private static final int ROW_HEIGHT = 30;
    private static final int COVER = 24;
    private static final int TAB_HEIGHT = 20;
    private static final int SCROLLBAR_WIDTH = 4;
    private static final long NOTICE_MS = 4000;
    private static final long SEARCH_DELAY_MS = 300;

    private enum Tab { LIKED, PLAYLISTS, SEARCH, QUEUE }

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private LibraryProvider provider;
    private Tab tab = Tab.LIKED;
    private LibraryProvider.Playlist openPlaylist;

    private volatile List<LibraryProvider.Track> tracks = List.of();
    private volatile List<LibraryProvider.Playlist> playlists = List.of();
    private volatile boolean loading;
    private volatile String error;
    private volatile Component notice;
    private volatile long noticeAt;
    private CompletableFuture<?> request;
    private String lastQuery = "";
    private long searchDueAt;

    private int left;
    private int top;
    private int listTop;
    private int listBottom;
    /** Shown scroll offset, easing towards scrollTarget every frame. */
    private double scroll;
    private double scrollTarget;
    private long lastFrame;
    private boolean draggingScrollbar;
    private double dragGrabOffset;
    private final HoverAnimation scrollbarHover = new HoverAnimation();
    private final ScreenAnimation animation = new ScreenAnimation();
    private EditBox searchBox;
    private String loginError;

    public LibraryScreen(Screen parent) {
        super(Component.translatable("glassify.library.title"));
        this.parent = parent;
        this.provider = configuredProvider();
    }

    /** The service is picked in the settings. */
    private LibraryProvider configuredProvider() {
        return "yandex".equals(config.libraryProvider) ? YandexMusic.get() : SpotifyLibrary.get();
    }

    @Override
    protected void init() {
        font = UiFont.get();
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        listTop = top + PADDING + TAB_HEIGHT + 10;
        listBottom = top + PANEL_HEIGHT - PADDING;
        searchBox = null;
        LibraryProvider configured = configuredProvider();
        if (configured != provider) {
            provider = configured;
            tab = Tab.LIKED;
            openPlaylist = null;
            tracks = List.of();
            playlists = List.of();
            request = null;
            loginError = null;
        }
        int x = left + PADDING;

        if (!provider.isLoggedIn()) {
            initLogin();
            return;
        }

        // Tabs are sized to their labels so nothing overflows or overlaps.
        int tabX = x;
        for (Tab t : Tab.values()) {
            if (t == Tab.QUEUE && !provider.hasQueue()) {
                continue;
            }
            Component label = Component.translatable("glassify.library.tab." + t.name().toLowerCase());
            int tabWidth = font.width(label) + 22;
            GlassTextButton button = addRenderableWidget(new GlassTextButton(tabX, top + PADDING, tabWidth, TAB_HEIGHT,
                    label, b -> selectTab(t)));
            button.setSelected(t == tab);
            tabX += tabWidth + 6;
        }
        Component logout = Component.translatable("glassify.library.logout");
        int logoutWidth = font.width(logout) + 22;
        addRenderableWidget(new GlassTextButton(left + PANEL_WIDTH - PADDING - logoutWidth, top + PADDING, logoutWidth, TAB_HEIGHT,
                logout, b -> {
                    provider.logout();
                    request = null;
                    rebuildWidgets();
                }));

        if (tab == Tab.SEARCH) {
            listTop = top + PADDING + TAB_HEIGHT + 34;
            searchBox = addRenderableWidget(new EditBox(font, left + PADDING + 8, searchBoxY() + 6, PANEL_WIDTH - 2 * PADDING - 16, 12,
                    Component.translatable("glassify.library.search")));
            searchBox.setBordered(false);
            searchBox.setHint(Component.translatable("glassify.library.search_hint"));
            searchBox.setMaxLength(100);
            searchBox.setValue(lastQuery);
            searchBox.setResponder(this::onSearchChanged);
            setInitialFocus(searchBox);
        } else if (openPlaylist != null) {
            addRenderableWidget(new GlassTextButton(left + PADDING, listTop - 2, 64, 18,
                    Component.translatable("glassify.library.back"), b -> {
                        openPlaylist = null;
                        rebuildWidgets();
                    }));
            listTop += 22;
        }
        if (request == null) {
            reload();
        }
    }

    /** Yandex logs in with a device code, Spotify with a browser link caught on 127.0.0.1. */
    private void initLogin() {
        int buttonWidth = 170;
        int x = left + (PANEL_WIDTH - buttonWidth) / 2;
        String url = null;
        String code = null;
        if (provider instanceof YandexMusic yandex && yandex.auth().pending() != null) {
            url = yandex.auth().pending().verificationUrl();
            code = yandex.auth().pending().userCode();
        } else if (provider instanceof SpotifyLibrary spotify && spotify.auth().pending() != null) {
            url = spotify.auth().pending().url();
        }
        if (url == null) {
            addRenderableWidget(new GlassTextButton(x, top + 120, buttonWidth, 20,
                    Component.translatable(provider instanceof SpotifyLibrary ? "glassify.library.login_spotify" : "glassify.library.login"),
                    b -> startLogin()));
            return;
        }
        String openUrl = url;
        String copied = code != null ? code : url;
        addRenderableWidget(new GlassTextButton(x, top + 140, buttonWidth, 20,
                Component.translatable("glassify.library.open_device"), b -> Util.getPlatform().openUri(openUrl)));
        addRenderableWidget(new GlassTextButton(x, top + 164, buttonWidth, 20,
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
                rebuildWidgets();
            }));
        } catch (IOException e) {
            loginError = e.getMessage();
        }
        rebuildWidgets();
    }

    private void selectTab(Tab newTab) {
        tab = newTab;
        openPlaylist = null;
        scroll = 0;
        scrollTarget = 0;
        request = null;
        rebuildWidgets();
    }

    /** Searching waits until typing pauses, instead of one request per key. */
    private void onSearchChanged(String query) {
        lastQuery = query;
        searchDueAt = System.currentTimeMillis() + SEARCH_DELAY_MS;
    }

    @Override
    public void tick() {
        if (searchDueAt > 0 && System.currentTimeMillis() >= searchDueAt) {
            searchDueAt = 0;
            reload();
        }
    }

    /** Loads whatever the current tab shows; a newer request makes the old result irrelevant. */
    private void reload() {
        error = null;
        scroll = 0;
        scrollTarget = 0;
        if (tab == Tab.SEARCH) {
            String query = lastQuery.trim();
            if (query.length() < 2) {
                tracks = List.of();
                loading = false;
                request = CompletableFuture.completedFuture(null);
                return;
            }
            track(provider.search(query));
        } else if (tab == Tab.PLAYLISTS && openPlaylist == null) {
            CompletableFuture<List<LibraryProvider.Playlist>> future = provider.playlists();
            request = future;
            loading = true;
            future.whenComplete((result, failure) -> {
                if (request != future) {
                    return;
                }
                loading = false;
                if (failure != null) {
                    error = rootMessage(failure);
                } else {
                    playlists = result;
                }
            });
        } else {
            track(tab == Tab.QUEUE ? provider.queue()
                    : openPlaylist != null ? provider.playlistTracks(openPlaylist) : provider.likedTracks());
        }
    }

    private void track(CompletableFuture<List<LibraryProvider.Track>> future) {
        request = future;
        loading = true;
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
        provider.play(track, openPlaylist, tab == Tab.LIKED && openPlaylist == null).whenComplete((ignored, failure) ->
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
    }

    @Override
    public void onClose() {
        animation.close(() -> minecraft.gui.setScreen(parent));
    }

    private float alpha() {
        return animation.alpha();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            super.extractBackground(graphics, mouseX, mouseY, partialTick);
        }
        animation.update(children());
        float alpha = alpha();
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, 14, alpha);
        if (searchBox != null) {
            IslandRendering.glassButton(graphics, left + PADDING, searchBoxY(), PANEL_WIDTH - 2 * PADDING, 22, 0, true, alpha);
        }
        animation.end(graphics);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        extractContent(graphics, mouseX, mouseY, partialTick);
        animation.end(graphics);
    }

    private void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        animateScroll();
        int a = Math.round(255 * alpha()) << 24;
        if (!provider.isLoggedIn()) {
            extractLogin(graphics, a);
            return;
        }
        if (openPlaylist != null) {
            graphics.text(font, GuiText.fit(font, openPlaylist.title() == null ? "" : openPlaylist.title(), PANEL_WIDTH - 2 * PADDING - 76, true),
                    left + PADDING + 74, listTop - 19, a | 0xFFFFFF, false);
        }
        Component currentNotice = notice;
        if (currentNotice != null && System.currentTimeMillis() - noticeAt < NOTICE_MS) {
            graphics.centeredText(font, currentNotice, left + PANEL_WIDTH / 2, top + PANEL_HEIGHT + 6, a | 0xFFFFFF);
        }
        if (loading) {
            centered(graphics, Component.translatable("glassify.library.loading"), a | 0xDCDCE0);
            return;
        }
        if (error != null) {
            centered(graphics, Component.translatable("glassify.library.error", error), a | 0xE5534B);
            return;
        }
        graphics.enableScissor(left + 4, listTop, left + PANEL_WIDTH - 4, listBottom);
        // Rows sit on whole GUI pixels; the fractional rest of the scroll is a pose offset, so scrolling
        // moves in real screen pixels instead of 2-3 pixel steps.
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, (float) -(scroll - Math.floor(scroll)));
        if (tab == Tab.PLAYLISTS && openPlaylist == null) {
            extractPlaylists(graphics, mouseX, mouseY, a);
        } else {
            extractTracks(graphics, mouseX, mouseY, a);
        }
        graphics.pose().popMatrix();
        graphics.disableScissor();
        extractScrollbar(graphics, mouseX, mouseY, a);
    }

    /** Smooth scrolling: the list glides to the wheel / scrollbar target instead of jumping. */
    private void animateScroll() {
        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : Math.min(0.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll());
        scroll += (scrollTarget - scroll) * (1 - Math.exp(-18 * dt));
        if (Math.abs(scrollTarget - scroll) < 0.05) {
            scroll = scrollTarget;
        }
    }

    private double maxScroll() {
        return Math.max(0, rowCount() * ROW_HEIGHT + 4 - (listBottom - listTop));
    }

    private int scrollbarX() {
        return left + PANEL_WIDTH - PADDING - SCROLLBAR_WIDTH;
    }

    private int thumbHeight() {
        int track = listBottom - listTop - 4;
        double content = rowCount() * ROW_HEIGHT + 4;
        return (int) Math.max(18, track * Math.min(1, (listBottom - listTop) / Math.max(1, content)));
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

    private void extractLogin(GuiGraphicsExtractor graphics, int a) {
        int centerX = left + PANEL_WIDTH / 2;
        boolean spotify = provider instanceof SpotifyLibrary;
        graphics.centeredText(font, Component.translatable(spotify ? "glassify.library.login_title_spotify" : "glassify.library.login_title")
                .withStyle(ChatFormatting.BOLD), centerX, top + 40, a | 0xFFFFFF);
        graphics.textWithWordWrap(font, Component.translatable(spotify ? "glassify.library.login_hint_spotify" : "glassify.library.login_hint"),
                left + 30, top + 58, PANEL_WIDTH - 60, a | 0xDCDCE0, false);
        if (provider instanceof YandexMusic yandex && yandex.auth().pending() != null) {
            YandexAuth.DeviceLogin login = yandex.auth().pending();
            graphics.centeredText(font, Component.translatable("glassify.library.enter_code", login.verificationUrl()),
                    centerX, top + 96, a | 0xDCDCE0);
            graphics.pose().pushMatrix();
            graphics.pose().translate(centerX, top + 110);
            graphics.pose().scale(2, 2);
            graphics.centeredText(font, Component.literal(login.userCode()).withStyle(ChatFormatting.BOLD), 0, 0, a | 0xFFFFFF);
            graphics.pose().popMatrix();
        } else if (provider instanceof SpotifyLibrary library && library.auth().pending() != null) {
            graphics.centeredText(font, Component.translatable("glassify.library.waiting_browser"), centerX, top + 112, a | 0xDCDCE0);
        }
        if (loginError != null) {
            graphics.centeredText(font, Component.translatable("glassify.library.error", loginError), centerX,
                    top + PANEL_HEIGHT - 20, a | 0xE5534B);
        }
    }

    private void extractTracks(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int a) {
        List<LibraryProvider.Track> list = tracks;
        if (list.isEmpty()) {
            centered(graphics, Component.translatable(tab == Tab.SEARCH ? "glassify.library.search_empty" : "glassify.library.empty"),
                    a | 0xDCDCE0);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            int y = rowY(i);
            if (y + ROW_HEIGHT < listTop || y > listBottom) {
                continue;
            }
            LibraryProvider.Track track = list.get(i);
            extractRow(graphics, i, y, mouseX, mouseY, a, track.coverUrl(), track.title(), track.artists(),
                    Timeline.formatTime(track.durationMs()), provider.canPlay() && track.uri() != null, isPlaying(track));
        }
    }

    private void extractPlaylists(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int a) {
        List<LibraryProvider.Playlist> list = playlists;
        if (list.isEmpty()) {
            centered(graphics, Component.translatable("glassify.library.empty"), a | 0xDCDCE0);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            int y = rowY(i);
            if (y + ROW_HEIGHT < listTop || y > listBottom) {
                continue;
            }
            LibraryProvider.Playlist playlist = list.get(i);
            extractRow(graphics, i, y, mouseX, mouseY, a, playlist.coverUrl(), playlist.title(),
                    Component.translatable("glassify.library.track_count", playlist.trackCount()).getString(), "›", false, false);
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

    private void extractRow(GuiGraphicsExtractor graphics, int index, int y, int mouseX, int mouseY, int a, String coverUrl,
                            String title, String subtitle, String right, boolean playable, boolean current) {
        int x = left + PADDING;
        // Leave room for the scrollbar on the right.
        int rowWidth = PANEL_WIDTH - 2 * PADDING - SCROLLBAR_WIDTH - 6;
        boolean hovered = mouseX >= x && mouseX < x + rowWidth && mouseY >= y && mouseY < y + ROW_HEIGHT
                && mouseY >= listTop && mouseY < listBottom;
        IslandRendering.beginScale(graphics, x + rowWidth / 2f, y + ROW_HEIGHT / 2f, pressScale(index));
        extractRowContent(graphics, x, y, rowWidth, hovered, a, coverUrl, title, subtitle, right, playable, current);
        graphics.pose().popMatrix();
    }

    private void extractRowContent(GuiGraphicsExtractor graphics, int x, int y, int rowWidth, boolean hovered, int a,
                                   String coverUrl, String title, String subtitle, String right, boolean playable,
                                   boolean current) {
        if (hovered) {
            IslandRendering.glassButton(graphics, x - 2, y, rowWidth + 4, ROW_HEIGHT, 0, true, 0.6f);
        }
        int coverY = y + (ROW_HEIGHT - COVER) / 2;
        Identifier cover = RemoteImages.INSTANCE.get(coverUrl);
        if (cover != null) {
            IslandRendering.roundedTexture(graphics, cover, x + 3, coverY, COVER, a | 0xFFFFFF);
        } else {
            IslandRendering.shape(graphics, IslandRendering.SOLID, x + 3, coverY, COVER, COVER, a | 0x2A2A2E);
        }
        if (hovered && playable) {
            // Like Spotify: the cover dims and a play icon appears on it.
            IslandRendering.shape(graphics, IslandRendering.SOLID_ARTWORK, x + 3, coverY, COVER, COVER, (a >>> 25) << 24);
            Icon.PLAY.draw(graphics, x + 3 + (COVER - 12) / 2, coverY + (COVER - 12) / 2, 12, a | 0xFFFFFF);
        }
        int textX = x + COVER + 12;
        int rightWidth = current ? NOW_PLAYING_WIDTH : font.width(right);
        int textWidth = x + rowWidth - 8 - rightWidth - 8 - textX;
        // The playing track's title takes the cover color, like Spotify's green.
        int titleColor = current ? CoverArt.INSTANCE.accent() & 0xFFFFFF : 0xFFFFFF;
        graphics.text(font, GuiText.fit(font, title == null ? "?" : title, textWidth, true), textX, y + 5, a | titleColor, false);
        if (subtitle != null && !subtitle.isEmpty()) {
            graphics.text(font, GuiText.fit(font, subtitle, textWidth, false), textX, y + 17, a | 0xDCDCE0, false);
        }
        if (current) {
            extractNowPlaying(graphics, x + rowWidth - 8 - rightWidth, y + ROW_HEIGHT / 2, a);
        } else {
            graphics.text(font, right, x + rowWidth - 8 - rightWidth, y + 11, a | 0xDCDCE0, false);
        }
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

    private int searchBoxY() {
        return top + PADDING + TAB_HEIGHT + 8;
    }

    private void centered(GuiGraphicsExtractor graphics, Component text, int color) {
        graphics.centeredText(font, text, left + PANEL_WIDTH / 2, (listTop + listBottom) / 2 - 4, color);
    }

    private int rowY(int index) {
        return listTop + 2 + index * ROW_HEIGHT - (int) Math.floor(scroll);
    }

    private int rowCount() {
        return tab == Tab.PLAYLISTS && openPlaylist == null ? playlists.size() : tracks.size();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scrollTarget = Math.clamp(scrollTarget - vertical * ROW_HEIGHT * 1.5, 0, maxScroll());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingScrollbar) {
            scrollThumbTo(event.y() - dragGrabOffset);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScrollbar) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() == 0 && overScrollbar(event.x(), event.y())) {
            // Grab the thumb where it was clicked; clicking the track jumps the thumb there.
            int thumbTop = thumbY();
            boolean onThumb = event.y() >= thumbTop && event.y() < thumbTop + thumbHeight();
            dragGrabOffset = onThumb ? event.y() - thumbTop : thumbHeight() / 2.0;
            draggingScrollbar = true;
            scrollThumbTo(event.y() - dragGrabOffset);
            return true;
        }
        if (event.button() != 0 || loading || !provider.isLoggedIn() || event.y() < listTop || event.y() >= listBottom
                || event.x() < left + PADDING || event.x() >= scrollbarX() - 6) {
            return false;
        }
        int index = (int) Math.floor((event.y() - listTop - 2 + scroll) / ROW_HEIGHT);
        if (tab == Tab.PLAYLISTS && openPlaylist == null) {
            List<LibraryProvider.Playlist> list = playlists;
            if (index >= 0 && index < list.size()) {
                press(index);
                openPlaylist = list.get(index);
                scroll = 0;
        scrollTarget = 0;
                request = null;
                rebuildWidgets();
                return true;
            }
            return false;
        }
        List<LibraryProvider.Track> list = tracks;
        if (index >= 0 && index < list.size()) {
            press(index);
            play(list.get(index));
            return true;
        }
        return false;
    }

    private void press(int index) {
        pressedIndex = index;
        pressedAt = System.currentTimeMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
