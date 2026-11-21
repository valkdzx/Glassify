package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.render.Theme;
import dev.valkdz.glassify.client.hud.IslandPosition;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.yandex.YandexCdp;
import dev.valkdz.glassify.yandex.YandexMusic;
import net.minecraft.client.gui.screens.ConfirmScreen;
import dev.valkdz.glassify.media.AppNames;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Glassify settings on a glass panel. Changes apply live (the island and this panel update while dragging)
 * and are saved when the screen closes.
 */
public class SettingsScreen extends ScaledScreen {
    /** Hides Screen.font: the mod font (Minecraft or Inter), refreshed in init. */
    private Font font = UiFont.get();
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 284;
    private static final int PADDING = 12;
    private static final int ROW = 22;
    private static final int LABEL_SPACE = 100;
    /** Room right of the sliders for the longest value ("Тонированное"). */
    private static final int VALUE_SPACE = 80;

    private static final int TAB_GAP = 6;

    /** The settings sections; the last one stays open next time. */
    private enum Tab {
        GLASS("glassify.settings.tab.glass", Icon.GLASS),
        ISLAND("glassify.settings.tab.island", Icon.ISLAND),
        PLAYER("glassify.settings.tab.player", Icon.PLAY),
        GENERAL("glassify.settings.tab.general", Icon.SETTINGS);

        final String key;
        final Icon icon;

        Tab(String key, Icon icon) {
            this.key = key;
            this.icon = icon;
        }
    }

    private static Tab tab = Tab.GLASS;

    private final Transition tabChange = new Transition(260);
    private final java.util.List<net.minecraft.client.gui.components.AbstractWidget> content = new java.util.ArrayList<>();
    private int tabLeft;
    private int tabWidth;
    private float pillX = Float.NaN;
    private long pillFrame;

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private int left;
    private int top;
    private final ScreenAnimation animation = new ScreenAnimation();
    /** Yandex Music's full control over its debug port: the state, and a restart with the port when it's off. */
    private GlassTextButton yandexButton;

    public SettingsScreen(Screen parent) {
        super(Component.translatable("glassify.settings.title"));
        this.parent = parent;
    }

    @Override
    protected void scaledInit() {
        font = UiFont.get();
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        int x = left + PADDING;
        int w = PANEL_WIDTH - 2 * PADDING;

        // Tabs: glass look, the island, everything else.
        int tabWidth = (w - 3 * TAB_GAP) / 4;
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            Tab tab = tabs[i];
            addRenderableWidget(new GlassTextButton(x + i * (tabWidth + TAB_GAP), top + 26, tabWidth, 20,
                    Component.translatable(tab.key), pressed -> {
                        if (SettingsScreen.tab != tab) {
                            SettingsScreen.tab = tab;
                            tabChange.start();
                            rebuildWidgets();
                        }
                    }).icon(tab.icon));
        }
        tabLeft = x;
        this.tabWidth = tabWidth;

        yandexButton = null;
        // The content widgets fade in when the tab changes (the tabs and Done stay).
        int before = children().size();
        int y = top + 56;
        switch (tab) {
            case GLASS -> initGlass(x, y, w);
            case ISLAND -> initIsland(x, y, w);
            case PLAYER -> initPlayer(x, y, w);
            case GENERAL -> initGeneral(x, y, w);
        }
        content.clear();
        for (int i = before; i < children().size(); i++) {
            if (children().get(i) instanceof net.minecraft.client.gui.components.AbstractWidget widget) {
                content.add(widget);
            }
        }
        addRenderableWidget(new GlassTextButton(left + (PANEL_WIDTH - 90) / 2, top + PANEL_HEIGHT - 28, 90, 20,
                Component.translatable("gui.done"), button -> onClose()));
    }

    private void initGlass(int x, int y, int w) {
        int half = w / 2 - 4;
        addRenderableWidget(new GlassTextButton(x, y, half, 20, themeLabel(), button -> {
            config.theme = Theme.current().next().id();
            rebuildWidgets();
        }));
        addRenderableWidget(new GlassTextButton(x + w / 2 + 4, y, half, 20,
                Component.translatable("glassify.settings.reset"), button -> {
                    GlassifyConfig defaults = new GlassifyConfig();
                    config.glassRefraction = defaults.glassRefraction;
                    config.glassBlur = defaults.glassBlur;
                    config.glassTint = defaults.glassTint;
                    config.glassDispersion = defaults.glassDispersion;
                    config.glassSaturation = defaults.glassSaturation;
                    config.glassRim = defaults.glassRim;
                    config.glassShadow = defaults.glassShadow;
                    rebuildWidgets();
                }));
        // Refraction, blur, tint, prism and saturation only exist on real glass; light and shadow apply to all themes.
        boolean glass = !Theme.current().opaque();
        int row = y + 26;
        slider(x, row, w, "glassify.settings.refraction", config.glassRefraction, SettingsScreen::percent,
                v -> config.glassRefraction = (float) v, glass);
        slider(x, row += ROW, w, "glassify.settings.blur", config.glassBlur, SettingsScreen::percent,
                v -> config.glassBlur = (float) v, glass);
        slider(x, row += ROW, w, "glassify.settings.tint", config.glassTint, SettingsScreen::tintLabel,
                v -> config.glassTint = (float) v, glass);
        slider(x, row += ROW, w, "glassify.settings.dispersion", config.glassDispersion, SettingsScreen::percent,
                v -> config.glassDispersion = (float) v, glass);
        slider(x, row += ROW, w, "glassify.settings.saturation", config.glassSaturation, SettingsScreen::percent,
                v -> config.glassSaturation = (float) v, glass);
        slider(x, row += ROW, w, "glassify.settings.rim", config.glassRim, SettingsScreen::percent,
                v -> config.glassRim = (float) v, true);
        slider(x, row += ROW, w, "glassify.settings.shadow", config.glassShadow, SettingsScreen::percent,
                v -> config.glassShadow = (float) v, true);
    }

    private void initIsland(int x, int y, int w) {
        int half = w / 2 - 4;
        int right = x + w / 2 + 4;
        toggle(x, y, half, "glassify.settings.island", () -> config.hudEnabled, v -> config.hudEnabled = v);
        toggle(right, y, half, "glassify.settings.island_cover", () -> config.islandCover, v -> config.islandCover = v);
        addRenderableWidget(new GlassTextButton(x, y + ROW + 2, half, 20, positionLabel(), button -> {
            config.islandPosition = IslandPosition.current().next().id();
            config.islandFreePlace = false;
            button.setMessage(positionLabel());
        }));
        addRenderableWidget(new GlassTextButton(right, y + ROW + 2, half, 20,
                Component.translatable("glassify.settings.free_to_place"),
                button -> minecraft.gui.setScreen(new IslandPlacementScreen(this))));
        slider(x, y + 2 * ROW + 6, w, "glassify.settings.offset", config.islandOffset / 40.0,
                v -> Math.round(v * 40) + "px", v -> config.islandOffset = (int) Math.round(v * 40), true);
        int row = y + 3 * ROW + 4;
        toggle(x, row, half, "glassify.settings.hover_expand", () -> config.islandHoverExpand, v -> config.islandHoverExpand = v);
        toggle(right, row, half, "glassify.settings.boss_bars", () -> config.bossBarShift, v -> config.bossBarShift = v);
        toggle(x, row + ROW + 2, half, "glassify.settings.island_lyrics", () -> config.islandLyrics, v -> config.islandLyrics = v);
        toggle(right, row + ROW + 2, half, "glassify.settings.island_progress", () -> config.islandProgress,
                v -> config.islandProgress = v);
        // How long it stays after pausing: 0..30 s, the far right keeps it always visible.
        slider(x, row + 2 * ROW + 6, w, "glassify.settings.linger", config.islandLingerSeconds / (double) GlassifyConfig.ISLAND_ALWAYS,
                v -> Math.round(v * GlassifyConfig.ISLAND_ALWAYS) >= GlassifyConfig.ISLAND_ALWAYS
                        ? Component.translatable("glassify.settings.linger_always").getString() : Math.round(v * GlassifyConfig.ISLAND_ALWAYS) + "s",
                v -> config.islandLingerSeconds = (int) Math.round(v * GlassifyConfig.ISLAND_ALWAYS), true);
        // Equalizer sensitivity 50..200%.
        slider(x, row + 3 * ROW + 6, w, "glassify.settings.equalizer", (config.equalizerGain - 0.5) / 1.5,
                v -> Math.round((0.5 + v * 1.5) * 100) + "%", v -> config.equalizerGain = (float) (0.5 + v * 1.5), true);
        // Island size 50..200%, in 5% steps.
        slider(x, row + 4 * ROW + 6, w, "glassify.settings.island_size", (config.islandScale - 0.5) / 1.5,
                v -> Math.round((0.5 + v * 1.5) * 20) * 5 + "%",
                v -> config.islandScale = Math.round((0.5f + (float) v * 1.5f) * 20) / 20f, true);
    }

    private void initPlayer(int x, int y, int w) {
        int half = w / 2 - 4;
        int right = x + w / 2 + 4;
        toggle(x, y, half, "glassify.settings.lyrics", () -> config.showLyrics, v -> config.showLyrics = v);
        toggle(right, y, half, "glassify.settings.lyrics_panel", () -> config.lyricsPanel, v -> config.lyricsPanel = v);
        toggle(x, y + ROW + 2, w, "glassify.settings.pause_player", () -> config.pauseMiniPlayer, v -> config.pauseMiniPlayer = v);
        toggle(x, y + 2 * (ROW + 2), half, "glassify.settings.toast", () -> config.nowPlayingToast, v -> config.nowPlayingToast = v);
        toggle(right, y + 2 * (ROW + 2), half, "glassify.settings.up_next", () -> config.upNext, v -> config.upNext = v);
        // Toast duration 1..10 s.
        slider(x, y + 3 * (ROW + 2) + 2, w, "glassify.settings.toast_time", (config.toastSeconds - 1) / 9.0,
                v -> Math.round(1 + v * 9) + "s", v -> config.toastSeconds = (int) Math.round(1 + v * 9), true);
        toggle(x, y + 4 * (ROW + 2) + 4, w, "glassify.settings.toast_track_change", () -> config.toastOnTrackChange,
                v -> config.toastOnTrackChange = v);
        // Step of the volume keys, 1..25%.
        slider(x, y + 5 * (ROW + 2) + 6, w, "glassify.settings.volume_step", (config.volumeStep - 1) / 24.0,
                v -> Math.round(1 + v * 24) + "%", v -> config.volumeStep = (int) Math.round(1 + v * 24), true);
    }

    private void initGeneral(int x, int y, int w) {
        int half = w / 2 - 4;
        int right = x + w / 2 + 4;
        addRenderableWidget(new GlassTextButton(x, y, w, 20, sourceLabel(), button -> {
            List<String> sources = sources();
            int current = sources.indexOf(config.sourceApp == null ? "" : config.sourceApp);
            config.sourceApp = sources.get((current + 1) % sources.size());
            MediaService.get().changeSource(config.sourceApp);
            button.setMessage(sourceLabel());
        }));
        addRenderableWidget(new GlassTextButton(x, y + ROW + 2, w, 20, libraryLabel(), button -> {
            config.libraryProvider = "yandex".equals(config.libraryProvider) ? "spotify" : "yandex";
            button.setMessage(libraryLabel());
        }));
        addRenderableWidget(new GlassTextButton(x, y + 2 * (ROW + 2), half, 20, fontLabel(), button -> {
            config.interFont = !config.interFont;
            rebuildWidgets();
        }));
        toggle(right, y + 2 * (ROW + 2), half, "glassify.settings.auto_refresh", () -> config.libraryAutoRefresh,
                v -> config.libraryAutoRefresh = v);
        // Animation speed 50..200%.
        slider(x, y + 3 * (ROW + 2) + 2, w, "glassify.settings.animation_speed", (config.animationSpeed - 0.5) / 1.5,
                v -> Math.round((0.5 + v * 1.5) * 100) + "%", v -> config.animationSpeed = (float) (0.5 + v * 1.5), true);
        // The Spotify app (own Client ID / Secret) and its logout; logging out of Yandex Music lives here too.
        addRenderableWidget(new GlassTextButton(x, y + 4 * (ROW + 2) + 4, half, 20,
                Component.translatable("glassify.settings.spotify_app"),
                button -> minecraft.gui.setScreen(new SpotifyAppScreen(this))));
        GlassTextButton yandex = addRenderableWidget(new GlassTextButton(right, y + 4 * (ROW + 2) + 4, half, 20,
                Component.translatable("glassify.settings.logout_yandex"), button -> {
                    YandexMusic.get().logout();
                    rebuildWidgets();
                }));
        yandex.active = YandexMusic.get().isLoggedIn();
        // Size of the Glassify screens 50..150%, in 5% steps; applied when the slider is let go.
        slider(x, y + 5 * (ROW + 2) + 6, w, "glassify.settings.gui_size", (config.guiSize - 0.5) / 1.0,
                v -> Math.round((0.5 + v) * 20) * 5 + "%", v -> config.guiSize = Math.round((0.5f + (float) v) * 20) / 20f,
                true);
        if (YandexCdp.supported()) {
            yandexButton = addRenderableWidget(new GlassTextButton(x, y + 6 * (ROW + 2) + 8, w, 20, yandexLabel(),
                    button -> minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
                        if (confirmed) {
                            YandexCdp.get().restartWithDebugPort();
                        }
                        minecraft.gui.setScreen(this);
                    }, Component.translatable("glassify.yandex.restart.title"),
                            Component.translatable("glassify.yandex.restart.message")))));
            updateYandexButton();
        }
    }

    private Component yandexLabel() {
        YandexCdp cdp = YandexCdp.get();
        return Component.translatable(cdp.connected() ? "glassify.yandex.status.on"
                : cdp.restarting() ? "glassify.yandex.status.restarting"
                : cdp.canOfferRestart() ? "glassify.yandex.status.off" : "glassify.yandex.status.closed");
    }

    private void updateYandexButton() {
        if (yandexButton != null) {
            yandexButton.setMessage(yandexLabel());
            yandexButton.active = YandexCdp.get().canOfferRestart();
        }
    }

    @Override
    public void tick() {
        updateYandexButton();
    }

    /** An on / off button labelled "<name>: on" / "<name>: off". */
    private void toggle(int x, int y, int w, String key, java.util.function.BooleanSupplier get,
                        java.util.function.Consumer<Boolean> set) {
        addRenderableWidget(new GlassTextButton(x, y, w, 20, toggleLabel(key, get.getAsBoolean()), button -> {
            set.accept(!get.getAsBoolean());
            button.setMessage(toggleLabel(key, get.getAsBoolean()));
        }));
    }

    private static Component toggleLabel(String key, boolean on) {
        return Component.translatable("glassify.settings.toggle", Component.translatable(key),
                Component.translatable(on ? "glassify.settings.on" : "glassify.settings.off"));
    }

    private void slider(int x, int y, int w, String key, double value, java.util.function.DoubleFunction<String> format,
                        java.util.function.DoubleConsumer onChange, boolean active) {
        GlassSlider slider = addRenderableWidget(new GlassSlider(x + LABEL_SPACE, y, w - LABEL_SPACE - VALUE_SPACE, 16, null,
                Component.translatable(key), value, format, onChange).labelSpace(LABEL_SPACE));
        slider.active = active;
    }

    private Component positionLabel() {
        return Component.translatable(IslandPosition.current().translationKey());
    }

    private Component themeLabel() {
        return Component.translatable("glassify.settings.theme", Component.translatable(Theme.current().translationKey()));
    }

    private Component fontLabel() {
        return Component.translatable(config.interFont ? "glassify.settings.font_inter" : "glassify.settings.font_minecraft");
    }

    @Override
    public void added() {
        super.added();
        // Keeps the players polled (the Yandex Music status row follows its debug port).
        MediaService.get().startWatching();
        animation.start();
    }

    @Override
    public void removed() {
        super.removed();
        MediaService.get().stopWatching();
    }


    @Override
    public void onClose() {
        config.save();
        animation.close(() -> minecraft.gui.setScreen(parent));
    }

    private Component libraryLabel() {
        return Component.translatable("glassify.settings.library", Component.translatable(
                "yandex".equals(config.libraryProvider) ? "glassify.settings.source.yandex" : "glassify.settings.source.spotify"));
    }

    /**
     * Spotify, Yandex Music, whatever Windows considers current, then every other app that has a media session
     * right now (browsers, Telegram, the Windows player...). A picked app stays in the list after it closes.
     */
    private List<String> sources() {
        List<String> sources = new ArrayList<>(List.of("spotify", "yandex", ""));
        for (String appId : MediaService.get().availableApps()) {
            String id = appId.toLowerCase(Locale.ROOT);
            if (sources.stream().noneMatch(source -> !source.isEmpty() && id.contains(source))) {
                sources.add(id);
            }
        }
        if (config.sourceApp != null && !sources.contains(config.sourceApp)) {
            sources.add(config.sourceApp);
        }
        return sources;
    }

    private Component sourceLabel() {
        String source = config.sourceApp == null ? "" : config.sourceApp;
        Component name = switch (source) {
            case "spotify" -> Component.translatable("glassify.settings.source.spotify");
            case "yandex" -> Component.translatable("glassify.settings.source.yandex");
            case "" -> Component.translatable("glassify.settings.source.any");
            default -> Component.literal(AppNames.displayName(source));
        };
        return Component.translatable("glassify.settings.source", name);
    }

    private static String percent(double value) {
        return Math.round(value * 100) + "%";
    }

    private static String tintLabel(double value) {
        return Component.translatable(value < 0.2 ? "glassify.settings.tint_clear"
                : value > 0.8 ? "glassify.settings.tint_tinted" : "glassify.settings.tint_mixed").getString();
    }

    private float alpha() {
        return animation.alpha();
    }

    @Override
    protected void scaledBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            super.scaledBackground(graphics, mouseX, mouseY, partialTick);
        }
        animation.update(children());
        float alpha = alpha();
        float fade = tabChange.value();
        for (var widget : content) {
            widget.setAlpha(alpha * fade);
        }
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, 14, alpha);
        // The selected tab's bubble slides over to the new tab, like a macOS segmented control.
        long now = System.nanoTime();
        float dt = pillFrame == 0 ? 0 : Math.min(0.1f, (now - pillFrame) / 1e9f);
        pillFrame = now;
        float target = tabLeft + tab.ordinal() * (tabWidth + TAB_GAP);
        pillX = Float.isNaN(pillX) ? target : dev.valkdz.glassify.client.util.Anim.approach(pillX, target, dt, 14);
        IslandRendering.glassButton(graphics, Math.round(pillX), top + 26, tabWidth, 20, 1, true, alpha);
        animation.end(graphics);
    }

    @Override
    protected void scaledRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        extractContent(graphics, mouseX, mouseY, partialTick);
        animation.end(graphics);
    }

    private void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.scaledRender(graphics, mouseX, mouseY, partialTick);
        int a = Math.round(255 * alpha());
        graphics.text(font, UiFont.bold(title.copy()), left + PADDING, top + 9, a << 24 | 0xFFFFFF, false);
        graphics.horizontalLine(left + 8, left + PANEL_WIDTH - 9, top + 20, Math.round(0x30 * alpha()) << 24 | 0xFFFFFF);
    }

    @Override
    protected boolean scaledMouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        boolean handled = super.scaledMouseReleased(event);
        // The interface size slider was let go: lay the screen out at the new size.
        if (sizeChanged()) {
            rebuildWidgets();
        }
        return handled;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
