package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.render.Theme;
import dev.valkdz.glassify.client.hud.IslandPosition;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import dev.valkdz.glassify.yandex.YandexMusic;
import dev.valkdz.glassify.media.windows.SmtcClient;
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
public class SettingsScreen extends Screen {
    /** Hides Screen.font: the mod font (Minecraft or Inter), refreshed in init. */
    private Font font = UiFont.get();
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 262;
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

    public SettingsScreen(Screen parent) {
        super(Component.translatable("glassify.settings.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        font = UiFont.get();
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        int x = left + PADDING;
        int w = PANEL_WIDTH - 2 * PADDING;

        // Tabs: glass look, the island, everything else.
        int tabWidth = (w - 2 * TAB_GAP) / 3;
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

        // The content widgets fade in when the tab changes (the tabs and Done stay).
        int before = children().size();
        int y = top + 56;
        switch (tab) {
            case GLASS -> initGlass(x, y, w);
            case ISLAND -> initIsland(x, y, w);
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
        addRenderableWidget(new GlassTextButton(x, y, half, 20, islandLabel(), button -> {
            config.hudEnabled = !config.hudEnabled;
            button.setMessage(islandLabel());
        }));
        addRenderableWidget(new GlassTextButton(x + w / 2 + 4, y, half, 20, islandCoverLabel(), button -> {
            config.islandCover = !config.islandCover;
            button.setMessage(islandCoverLabel());
        }));
        addRenderableWidget(new GlassTextButton(x, y + ROW + 2, w, 20, positionLabel(), button -> {
            config.islandPosition = IslandPosition.current().next().id();
            button.setMessage(positionLabel());
        }));
        slider(x, y + 2 * ROW + 8, w, "glassify.settings.offset", config.islandOffset / 40.0,
                v -> Math.round(v * 40) + "px", v -> config.islandOffset = (int) Math.round(v * 40), true);
    }

    private void initGeneral(int x, int y, int w) {
        int half = w / 2 - 4;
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
        addRenderableWidget(new GlassTextButton(x, y + 2 * (ROW + 2), half, 20, lyricsLabel(), button -> {
            config.showLyrics = !config.showLyrics;
            button.setMessage(lyricsLabel());
        }));
        addRenderableWidget(new GlassTextButton(x + w / 2 + 4, y + 2 * (ROW + 2), half, 20, coverLabel(), button -> {
            config.coverBackground = !config.coverBackground;
            button.setMessage(coverLabel());
        }));
        addRenderableWidget(new GlassTextButton(x, y + 3 * (ROW + 2), w, 20, fontLabel(), button -> {
            config.interFont = !config.interFont;
            rebuildWidgets();
        }));
        // Logging out of the library services lives here, not in the library.
        GlassTextButton spotify = addRenderableWidget(new GlassTextButton(x, y + 4 * (ROW + 2), half, 20,
                Component.translatable("glassify.settings.logout_spotify"), button -> {
                    SpotifyLibrary.get().logout();
                    rebuildWidgets();
                }));
        spotify.active = SpotifyLibrary.get().isLoggedIn();
        GlassTextButton yandex = addRenderableWidget(new GlassTextButton(x + w / 2 + 4, y + 4 * (ROW + 2), half, 20,
                Component.translatable("glassify.settings.logout_yandex"), button -> {
                    YandexMusic.get().logout();
                    rebuildWidgets();
                }));
        yandex.active = YandexMusic.get().isLoggedIn();
    }

    private void slider(int x, int y, int w, String key, double value, java.util.function.DoubleFunction<String> format,
                        java.util.function.DoubleConsumer onChange, boolean active) {
        GlassSlider slider = addRenderableWidget(new GlassSlider(x + LABEL_SPACE, y, w - LABEL_SPACE - VALUE_SPACE, 16, null,
                Component.translatable(key), value, format, onChange).labelSpace(LABEL_SPACE));
        slider.active = active;
    }

    private Component islandCoverLabel() {
        return Component.translatable(config.islandCover ? "glassify.settings.island_cover_on" : "glassify.settings.island_cover_off");
    }

    private Component positionLabel() {
        return Component.translatable("glassify.settings.position", Component.translatable(IslandPosition.current().translationKey()));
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
        animation.start();
    }

    @Override
    public void onClose() {
        config.save();
        animation.close(() -> minecraft.gui.setScreen(parent));
    }

    private Component coverLabel() {
        return Component.translatable(config.coverBackground ? "glassify.settings.cover_bg_on" : "glassify.settings.cover_bg_off");
    }

    private Component lyricsLabel() {
        return Component.translatable(config.showLyrics ? "glassify.settings.lyrics_on" : "glassify.settings.lyrics_off");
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
            default -> Component.literal(SmtcClient.displayName(source));
        };
        return Component.translatable("glassify.settings.source", name);
    }

    private Component islandLabel() {
        return Component.translatable(config.hudEnabled ? "glassify.settings.island_on" : "glassify.settings.island_off");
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
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            super.extractBackground(graphics, mouseX, mouseY, partialTick);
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
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        extractContent(graphics, mouseX, mouseY, partialTick);
        animation.end(graphics);
    }

    private void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        int a = Math.round(255 * alpha());
        graphics.text(font, UiFont.bold(title.copy()), left + PADDING, top + 9, a << 24 | 0xFFFFFF, false);
        graphics.horizontalLine(left + 8, left + PANEL_WIDTH - 9, top + 20, Math.round(0x30 * alpha()) << 24 | 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
