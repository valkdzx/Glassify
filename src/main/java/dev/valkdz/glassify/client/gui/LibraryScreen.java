package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.yandex.YandexAuth;
import dev.valkdz.glassify.yandex.YandexMusic;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Yandex Music library on a glass panel: liked tracks, playlists (with their tracks) and search.
 * Read only for now; playback stays in the Yandex Music app and is shown through Windows media.
 */
public class LibraryScreen extends Screen {
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 236;
    private static final int PADDING = 10;
    private static final int ROW_HEIGHT = 26;
    private static final int COVER = 20;
    private static final long FADE_MS = 220;

    private enum Tab { LIKED, PLAYLISTS, SEARCH }

    private final Screen parent;
    private final YandexMusic yandex = YandexMusic.get();
    private Tab tab = Tab.LIKED;
    private YandexMusic.Playlist openPlaylist;

    private volatile List<YandexMusic.Track> tracks = List.of();
    private volatile List<YandexMusic.Playlist> playlists = List.of();
    private volatile boolean loading;
    private volatile String error;
    private CompletableFuture<?> request;
    private String lastQuery = "";

    private int left;
    private int top;
    private int listTop;
    private int listBottom;
    private double scroll;
    private long openedAt;
    private EditBox searchBox;
    private String loginError;

    public LibraryScreen(Screen parent) {
        super(Component.translatable("glassify.library.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        listTop = top + 40;
        listBottom = top + PANEL_HEIGHT - PADDING;

        YandexAuth auth = yandex.auth();
        if (!auth.isLoggedIn()) {
            initLogin(auth);
            return;
        }

        int x = left + PADDING;
        int tabWidth = 86;
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            Tab t = tabs[i];
            GlassTextButton button = addRenderableWidget(new GlassTextButton(x + i * (tabWidth + 4), top + PADDING, tabWidth, 18,
                    Component.translatable("glassify.library.tab." + t.name().toLowerCase()), b -> selectTab(t)));
            button.setSelected(t == tab);
        }
        addRenderableWidget(new GlassTextButton(left + PANEL_WIDTH - PADDING - 50, top + PADDING, 50, 18,
                Component.translatable("glassify.library.logout"), b -> {
                    yandex.logout();
                    rebuildWidgets();
                }));

        if (tab == Tab.SEARCH) {
            listTop = top + 64;
            searchBox = addRenderableWidget(new EditBox(font, left + PADDING + 6, top + 44, PANEL_WIDTH - 2 * PADDING - 12, 12,
                    Component.translatable("glassify.library.search")));
            searchBox.setBordered(false);
            searchBox.setHint(Component.translatable("glassify.library.search_hint"));
            searchBox.setMaxLength(100);
            searchBox.setValue(lastQuery);
            searchBox.setResponder(this::onSearchChanged);
            setInitialFocus(searchBox);
        } else if (openPlaylist != null) {
            addRenderableWidget(new GlassTextButton(left + PADDING, listTop - 2, 60, 16,
                    Component.translatable("glassify.library.back"), b -> {
                        openPlaylist = null;
                        rebuildWidgets();
                    }));
            listTop += 18;
        }
        if (request == null) {
            reload();
        }
    }

    private void initLogin(YandexAuth auth) {
        int buttonWidth = 170;
        int x = left + (PANEL_WIDTH - buttonWidth) / 2;
        YandexAuth.DeviceLogin login = auth.pending();
        if (login == null) {
            addRenderableWidget(new GlassTextButton(x, top + 120, buttonWidth, 20,
                    Component.translatable("glassify.library.login"), b -> startLogin()));
            return;
        }
        addRenderableWidget(new GlassTextButton(x, top + 140, buttonWidth, 20,
                Component.translatable("glassify.library.open_device"), b -> Util.getPlatform().openUri(login.verificationUrl())));
        addRenderableWidget(new GlassTextButton(x, top + 164, buttonWidth, 20,
                Component.translatable("glassify.library.copy_code"), b -> {
                    minecraft.keyboardHandler.setClipboard(login.userCode());
                    b.setMessage(Component.translatable("glassify.library.copied"));
                }));
    }

    private void startLogin() {
        try {
            YandexAuth.DeviceLogin login = yandex.auth().startLogin();
            loginError = null;
            login.result().whenComplete((ignored, failure) -> minecraft.execute(() -> {
                if (failure != null && !login.result().isCancelled()) {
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
        request = null;
        rebuildWidgets();
    }

    private void onSearchChanged(String query) {
        lastQuery = query;
        reload();
    }

    /** Loads whatever the current tab shows; a newer request makes the old result irrelevant. */
    private void reload() {
        error = null;
        scroll = 0;
        if (tab == Tab.SEARCH) {
            String query = lastQuery.trim();
            if (query.length() < 2) {
                tracks = List.of();
                loading = false;
                request = CompletableFuture.completedFuture(null);
                return;
            }
            track(yandex.search(query));
        } else if (tab == Tab.PLAYLISTS && openPlaylist == null) {
            CompletableFuture<List<YandexMusic.Playlist>> future = yandex.playlists();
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
            track(openPlaylist != null ? yandex.playlistTracks(openPlaylist) : yandex.likedTracks());
        }
    }

    private void track(CompletableFuture<List<YandexMusic.Track>> future) {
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

    @Override
    public void added() {
        super.added();
        openedAt = System.currentTimeMillis();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private float alpha() {
        float t = Math.min(1, (System.currentTimeMillis() - openedAt) / (float) FADE_MS);
        return 1 - (1 - t) * (1 - t);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            super.extractBackground(graphics, mouseX, mouseY, partialTick);
        }
        float alpha = alpha();
        for (var child : children()) {
            if (child instanceof AbstractWidget widget) {
                widget.setAlpha(alpha);
            }
        }
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, 14, alpha);
        if (searchBox != null && tab == Tab.SEARCH && yandex.auth().isLoggedIn()) {
            IslandRendering.glassButton(graphics, left + PADDING, top + 40, PANEL_WIDTH - 2 * PADDING, 18, 0, true, alpha);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        int a = Math.round(255 * alpha()) << 24;
        if (!yandex.auth().isLoggedIn()) {
            extractLogin(graphics, a);
            return;
        }
        if (openPlaylist != null) {
            graphics.text(font, ellipsize(openPlaylist.title(), PANEL_WIDTH - 2 * PADDING - 70, true),
                    left + PADDING + 68, listTop - 16, a | 0xFFFFFF, false);
        }
        if (loading) {
            centered(graphics, Component.translatable("glassify.library.loading"), a | 0xB3B3B3);
            return;
        }
        if (error != null) {
            centered(graphics, Component.translatable("glassify.library.error", error), a | 0xE5534B);
            return;
        }
        graphics.enableScissor(left + 4, listTop, left + PANEL_WIDTH - 4, listBottom);
        if (tab == Tab.PLAYLISTS && openPlaylist == null) {
            extractPlaylists(graphics, mouseX, mouseY, a);
        } else {
            extractTracks(graphics, mouseX, mouseY, a);
        }
        graphics.disableScissor();
    }

    private void extractLogin(GuiGraphicsExtractor graphics, int a) {
        int centerX = left + PANEL_WIDTH / 2;
        graphics.centeredText(font, Component.translatable("glassify.library.login_title").withStyle(ChatFormatting.BOLD),
                centerX, top + 40, a | 0xFFFFFF);
        graphics.textWithWordWrap(font, Component.translatable("glassify.library.login_hint"),
                left + 30, top + 58, PANEL_WIDTH - 60, a | 0xB3B3B3, false);
        YandexAuth.DeviceLogin login = yandex.auth().pending();
        if (login != null) {
            graphics.centeredText(font, Component.translatable("glassify.library.enter_code", login.verificationUrl()),
                    centerX, top + 96, a | 0xB3B3B3);
            graphics.pose().pushMatrix();
            graphics.pose().translate(centerX, top + 110);
            graphics.pose().scale(2, 2);
            graphics.centeredText(font, Component.literal(login.userCode()).withStyle(ChatFormatting.BOLD), 0, 0, a | 0xFFFFFF);
            graphics.pose().popMatrix();
        }
        if (loginError != null) {
            graphics.centeredText(font, Component.translatable("glassify.library.error", loginError), centerX,
                    top + PANEL_HEIGHT - 20, a | 0xE5534B);
        }
    }

    private void extractTracks(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int a) {
        List<YandexMusic.Track> list = tracks;
        if (list.isEmpty()) {
            centered(graphics, Component.translatable(tab == Tab.SEARCH ? "glassify.library.search_empty" : "glassify.library.empty"),
                    a | 0x9A9A9E);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            int y = rowY(i);
            if (y + ROW_HEIGHT < listTop || y > listBottom) {
                continue;
            }
            YandexMusic.Track track = list.get(i);
            extractRow(graphics, y, mouseX, mouseY, a, track.coverUrl(), track.title(), track.artists(),
                    Timeline.formatTime(track.durationMs()));
        }
    }

    private void extractPlaylists(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int a) {
        List<YandexMusic.Playlist> list = playlists;
        if (list.isEmpty()) {
            centered(graphics, Component.translatable("glassify.library.empty"), a | 0x9A9A9E);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            int y = rowY(i);
            if (y + ROW_HEIGHT < listTop || y > listBottom) {
                continue;
            }
            YandexMusic.Playlist playlist = list.get(i);
            extractRow(graphics, y, mouseX, mouseY, a, playlist.coverUrl(), playlist.title(),
                    Component.translatable("glassify.library.track_count", playlist.trackCount()).getString(), "›");
        }
    }

    private void extractRow(GuiGraphicsExtractor graphics, int y, int mouseX, int mouseY, int a, String coverUrl,
                            String title, String subtitle, String right) {
        int x = left + PADDING;
        int rowWidth = PANEL_WIDTH - 2 * PADDING;
        boolean hovered = mouseX >= x && mouseX < x + rowWidth && mouseY >= y && mouseY < y + ROW_HEIGHT
                && mouseY >= listTop && mouseY < listBottom;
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
        int textX = x + COVER + 10;
        int rightWidth = font.width(right);
        int textWidth = x + rowWidth - 8 - rightWidth - 8 - textX;
        graphics.text(font, ellipsize(title == null ? "?" : title, textWidth, true), textX, y + 4, a | 0xFFFFFF, false);
        if (subtitle != null && !subtitle.isEmpty()) {
            graphics.text(font, ellipsize(subtitle, textWidth, false), textX, y + 15, a | 0x9A9A9E, false);
        }
        graphics.text(font, right, x + rowWidth - 8 - rightWidth, y + 9, a | 0x9A9A9E, false);
    }

    private void centered(GuiGraphicsExtractor graphics, Component text, int color) {
        graphics.centeredText(font, text, left + PANEL_WIDTH / 2, (listTop + listBottom) / 2 - 4, color);
    }

    private int rowY(int index) {
        return listTop + 2 + index * ROW_HEIGHT - (int) Math.round(scroll);
    }

    private int rowCount() {
        return tab == Tab.PLAYLISTS && openPlaylist == null ? playlists.size() : tracks.size();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        double max = Math.max(0, rowCount() * ROW_HEIGHT + 4 - (listBottom - listTop));
        scroll = Math.clamp(scroll - vertical * ROW_HEIGHT * 1.5, 0, max);
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() != 0 || loading || tab != Tab.PLAYLISTS || openPlaylist != null
                || event.y() < listTop || event.y() >= listBottom) {
            return false;
        }
        int index = (int) Math.floor((event.y() - listTop - 2 + scroll) / ROW_HEIGHT);
        List<YandexMusic.Playlist> list = playlists;
        if (index >= 0 && index < list.size()) {
            openPlaylist = list.get(index);
            scroll = 0;
            request = null;
            rebuildWidgets();
            return true;
        }
        return false;
    }

    private Component ellipsize(String text, int maxWidth, boolean bold) {
        Component full = bold ? Component.literal(text).withStyle(ChatFormatting.BOLD) : Component.literal(text);
        if (font.width(full) <= maxWidth) {
            return full;
        }
        String cut = text;
        while (!cut.isEmpty()) {
            Component candidate = Component.literal(cut.stripTrailing() + "...");
            if (bold) {
                candidate = candidate.copy().withStyle(ChatFormatting.BOLD);
            }
            if (font.width(candidate) <= maxWidth) {
                return candidate;
            }
            cut = cut.substring(0, cut.length() - 1);
        }
        return Component.literal("...");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
