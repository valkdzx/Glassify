package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.hud.DynamicIsland;
import dev.valkdz.glassify.client.hud.IslandPosition;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.render.Theme;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.util.ColorMath;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.AppNames;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.yandex.YandexCdp;
import dev.valkdz.glassify.yandex.YandexMusic;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/**
 * Glassify settings on a glass panel: the sections in a sidebar on the left (the selected one's bubble glides to it),
 * the section's options on the right, appearing row by row. Changes apply live (the island and this panel update
 * while dragging) and are saved when the screen closes.
 */
public class SettingsScreen extends ScaledScreen {
    /** Hides Screen.font: the mod font (Minecraft or Inter), refreshed in init. */
    private Font font = UiFont.get();
    private static final int PANEL_WIDTH = 440;
    private static final int PANEL_HEIGHT = 284;
    private static final int PADDING = 12;
    private static final int SIDEBAR_WIDTH = 104;
    private static final int TAB_HEIGHT = 20;
    private static final int TAB_STEP = 24;
    /** Left edge of the options, from the panel's left. */
    private static final int CONTENT_LEFT = PADDING + SIDEBAR_WIDTH + 12;
    private static final int CONTENT_TOP = 30;
    private static final int ROW = 22;
    private static final int LABEL_SPACE = 96;
    /** Room right of the sliders for the longest value ("Тонированное"). */
    private static final int VALUE_SPACE = 74;
    private static final int PREVIEW_WIDTH = 150;
    private static final int PREVIEW_HEIGHT = 28;

    /** Presets for the equalizer colour. */
    private static final int[] PRESETS = {0x1ED760, 0x30D5C8, 0x64D2FF, 0x3D7BFF, 0x8E6BFF, 0xFF5FA2, 0xFF453A, 0xFF9F0A,
            0xFFD60A};

    /** The settings sections; the last one stays open next time. */
    private enum Tab {
        GLASS("glassify.settings.tab.glass", Icon.GLASS),
        ISLAND("glassify.settings.tab.island", Icon.ISLAND),
        COLORS("glassify.settings.tab.colors", Icon.PALETTE),
        PLAYER("glassify.settings.tab.player", Icon.PLAY),
        SERVICES("glassify.settings.tab.services", Icon.MUSIC),
        GENERAL("glassify.settings.tab.general", Icon.SETTINGS);

        final String key;
        final Icon icon;

        Tab(String key, Icon icon) {
            this.key = key;
            this.icon = icon;
        }
    }

    private static Tab tab = Tab.GLASS;

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private final ScreenAnimation animation = new ScreenAnimation();
    /** The options of the open section rise in row by row (on opening and on switching sections). */
    private final WidgetAppear appear = new WidgetAppear();
    /** The section name in the header fades over when switching. */
    private final Transition tabChange = new Transition(260);
    private int left;
    private int top;
    private float pillY = Float.NaN;
    private long pillFrame;
    /** Yandex Music's full control over its debug port: the state, and a restart with the port when it's off. */
    private GlassTextButton yandexButton;

    // The colour picker: kept as hue / saturation / brightness so the hue survives grey and black.
    private float hue;
    private float saturation;
    private float brightness;
    private GlassSlider hueSlider;
    private GlassSlider saturationSlider;
    private GlassSlider brightnessSlider;
    private GlassTextButton colorModeButton;

    public SettingsScreen(Screen parent) {
        super(Component.translatable("glassify.settings.title"));
        this.parent = parent;
        float[] hsb = ColorMath.toHsb(config.equalizerColor);
        hue = hsb[0];
        saturation = hsb[1];
        brightness = hsb[2];
    }

    @Override
    protected int fitWidth() {
        return PANEL_WIDTH;
    }

    @Override
    protected int fitHeight() {
        return PANEL_HEIGHT;
    }

    private int contentX() {
        return left + CONTENT_LEFT;
    }

    private int contentY() {
        return top + CONTENT_TOP;
    }

    private int contentWidth() {
        return PANEL_WIDTH - CONTENT_LEFT - PADDING;
    }

    @Override
    protected void scaledInit() {
        font = UiFont.get();
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;

        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            Tab tab = tabs[i];
            addRenderableWidget(new GlassTextButton(left + PADDING, top + CONTENT_TOP + i * TAB_STEP, SIDEBAR_WIDTH, TAB_HEIGHT,
                    Component.translatable(tab.key), pressed -> select(tab)).icon(tab.icon).fixedSize());
        }
        addRenderableWidget(new GlassTextButton(left + PADDING, top + PANEL_HEIGHT - 30, SIDEBAR_WIDTH, 20,
                Component.translatable("gui.done"), button -> onClose()));

        yandexButton = null;
        hueSlider = saturationSlider = brightnessSlider = null;
        colorModeButton = null;
        appear.clear();
        int before = children().size();
        int x = contentX();
        int y = contentY();
        int w = contentWidth();
        switch (tab) {
            case GLASS -> initGlass(x, y, w);
            case ISLAND -> initIsland(x, y, w);
            case COLORS -> initColors(x, y, w);
            case PLAYER -> initPlayer(x, y, w);
            case SERVICES -> initServices(x, y, w);
            case GENERAL -> initGeneral(x, y, w);
        }
        appear.track(children(), before);
    }

    private void select(Tab next) {
        if (tab != next) {
            tab = next;
            tabChange.start();
            appear.start(contentY(), 0);
            rebuildWidgets();
        }
    }

    // ---- Sections ----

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
        slider(x, row += ROW, w, "glassify.settings.saturation", config.glassSaturation, SettingsScreen::saturationLabel,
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
        addRenderableWidget(new GlassTextButton(x, y + 24, half, 20, positionLabel(), button -> {
            config.islandPosition = IslandPosition.current().next().id();
            config.islandFreePlace = false;
            button.setMessage(positionLabel());
        }));
        addRenderableWidget(new GlassTextButton(right, y + 24, half, 20,
                Component.translatable("glassify.settings.free_to_place"),
                button -> minecraft.gui.setScreen(new IslandPlacementScreen(this))));
        slider(x, y + 52, w, "glassify.settings.offset", config.islandOffset / 40.0,
                v -> Math.round(v * 40) + "px", v -> config.islandOffset = (int) Math.round(v * 40), true);
        // Island size 50..200%, in 5% steps.
        slider(x, y + 52 + ROW, w, "glassify.settings.island_size", (config.islandScale - 0.5) / 1.5,
                v -> Math.round((0.5 + v * 1.5) * 20) * 5 + "%",
                v -> config.islandScale = Math.round((0.5f + (float) v * 1.5f) * 20) / 20f, true);
        int row = y + 52 + 2 * ROW + 2;
        toggle(x, row, half, "glassify.settings.hover_expand", () -> config.islandHoverExpand, v -> config.islandHoverExpand = v);
        toggle(right, row, half, "glassify.settings.boss_bars", () -> config.bossBarShift, v -> config.bossBarShift = v);
        toggle(x, row + 24, half, "glassify.settings.island_lyrics", () -> config.islandLyrics, v -> config.islandLyrics = v);
        toggle(right, row + 24, half, "glassify.settings.island_progress", () -> config.islandProgress,
                v -> config.islandProgress = v);
        // How long it stays after pausing: 0..30 s, the far right keeps it always visible.
        slider(x, row + 52, w, "glassify.settings.linger", config.islandLingerSeconds / (double) GlassifyConfig.ISLAND_ALWAYS,
                v -> Math.round(v * GlassifyConfig.ISLAND_ALWAYS) >= GlassifyConfig.ISLAND_ALWAYS
                        ? Component.translatable("glassify.settings.linger_always").getString() : Math.round(v * GlassifyConfig.ISLAND_ALWAYS) + "s",
                v -> config.islandLingerSeconds = (int) Math.round(v * GlassifyConfig.ISLAND_ALWAYS), true);
        // Hanging from the nearest screen edge like a drop / MacBook notch.
        toggle(x, row + 76, w, "glassify.settings.island_drop", () -> config.islandDrop, v -> config.islandDrop = v);
    }

    /** The island's colours: where the equalizer takes its colour from, a picker for an own one, the progress bar. */
    private void initColors(int x, int y, int w) {
        int half = w / 2 - 4;
        int right = x + w / 2 + 4;
        colorModeButton = addRenderableWidget(new GlassTextButton(x, y, half, 20, colorModeLabel(), button -> {
            config.equalizerColorMode = switch (config.equalizerColorMode) {
                case "cover" -> "white";
                case "white" -> "custom";
                default -> "cover";
            };
            button.setMessage(colorModeLabel());
        }));
        toggle(right, y, half, "glassify.settings.progress_accent", () -> config.progressAccent, v -> config.progressAccent = v);
        addRenderableWidget(new ColorSwatches(x, y + 26, w, PRESETS, () -> "custom".equals(config.equalizerColorMode)
                ? config.equalizerColor : -1, this::pickColor));
        int row = y + 52;
        hueSlider = slider(x, row, w, "glassify.settings.hue", hue, v -> ColorMath.hex(config.equalizerColor),
                v -> {
                    hue = (float) v;
                    applyPicker();
                }, true).trackColors(v -> ColorMath.hsb(v, 1, 1));
        saturationSlider = slider(x, row += ROW, w, "glassify.settings.color_saturation", saturation, SettingsScreen::percent,
                v -> {
                    saturation = (float) v;
                    applyPicker();
                }, true).trackColors(v -> ColorMath.hsb(hue, v, Math.max(0.35, brightness)));
        brightnessSlider = slider(x, row += ROW, w, "glassify.settings.brightness", brightness, SettingsScreen::percent,
                v -> {
                    brightness = (float) v;
                    applyPicker();
                }, true).trackColors(v -> ColorMath.hsb(hue, saturation, v));
        // Equalizer sensitivity 50..200%.
        slider(x, row + ROW + 4, w, "glassify.settings.equalizer", (config.equalizerGain - 0.5) / 1.5,
                v -> Math.round((0.5 + v * 1.5) * 100) + "%", v -> config.equalizerGain = (float) (0.5 + v * 1.5), true);
    }

    /** A preset was clicked: it becomes the own colour, and the sliders move to it. */
    private void pickColor(int rgb) {
        config.equalizerColor = rgb;
        config.equalizerColorMode = "custom";
        float[] hsb = ColorMath.toHsb(rgb);
        hue = hsb[0];
        saturation = hsb[1];
        brightness = hsb[2];
        if (hueSlider != null) {
            hueSlider.sync(hue);
            saturationSlider.sync(saturation);
            brightnessSlider.sync(brightness);
        }
        if (colorModeButton != null) {
            colorModeButton.setMessage(colorModeLabel());
        }
    }

    /** A picker slider moved: the own colour follows it and is used right away. */
    private void applyPicker() {
        config.equalizerColor = ColorMath.hsb(hue, saturation, brightness);
        config.equalizerColorMode = "custom";
        if (colorModeButton != null) {
            colorModeButton.setMessage(colorModeLabel());
        }
    }

    private void initPlayer(int x, int y, int w) {
        int half = w / 2 - 4;
        int right = x + w / 2 + 4;
        toggle(x, y, half, "glassify.settings.lyrics", () -> config.showLyrics, v -> config.showLyrics = v);
        toggle(right, y, half, "glassify.settings.lyrics_panel", () -> config.lyricsPanel, v -> config.lyricsPanel = v);
        toggle(x, y + 24, half, "glassify.settings.up_next", () -> config.upNext, v -> config.upNext = v);
        toggle(right, y + 24, half, "glassify.settings.pause_player", () -> config.pauseMiniPlayer,
                v -> config.pauseMiniPlayer = v);
        toggle(x, y + 48, half, "glassify.settings.toast", () -> config.nowPlayingToast, v -> config.nowPlayingToast = v);
        toggle(right, y + 48, half, "glassify.settings.toast_track_change_short", () -> config.toastOnTrackChange,
                v -> config.toastOnTrackChange = v);
        // Toast duration 1..10 s.
        slider(x, y + 76, w, "glassify.settings.toast_time", (config.toastSeconds - 1) / 9.0,
                v -> Math.round(1 + v * 9) + "s", v -> config.toastSeconds = (int) Math.round(1 + v * 9), true);
        // Step of the volume keys, 1..25%.
        slider(x, y + 76 + ROW, w, "glassify.settings.volume_step", (config.volumeStep - 1) / 24.0,
                v -> Math.round(1 + v * 24) + "%", v -> config.volumeStep = (int) Math.round(1 + v * 24), true);
    }

    private void initServices(int x, int y, int w) {
        int half = w / 2 - 4;
        int right = x + w / 2 + 4;
        addRenderableWidget(new GlassTextButton(x, y, w, 20, sourceLabel(), button -> {
            List<String> sources = sources();
            int current = sources.indexOf(config.sourceApp == null ? "" : config.sourceApp);
            config.sourceApp = sources.get((current + 1) % sources.size());
            MediaService.get().changeSource(config.sourceApp);
            button.setMessage(sourceLabel());
        }));
        addRenderableWidget(new GlassTextButton(x, y + 24, w, 20, libraryLabel(), button -> {
            config.libraryProvider = "yandex".equals(config.libraryProvider) ? "spotify" : "yandex";
            button.setMessage(libraryLabel());
        }));
        // The Spotify app (own Client ID / Secret) and its logout; logging out of Yandex Music lives here too.
        addRenderableWidget(new GlassTextButton(x, y + 48, half, 20, Component.translatable("glassify.settings.spotify_app"),
                button -> minecraft.gui.setScreen(new SpotifyAppScreen(this))));
        GlassTextButton yandex = addRenderableWidget(new GlassTextButton(right, y + 48, half, 20,
                Component.translatable("glassify.settings.logout_yandex"), button -> {
                    YandexMusic.get().logout();
                    rebuildWidgets();
                }));
        yandex.active = YandexMusic.get().isLoggedIn();
        toggle(x, y + 72, w, "glassify.settings.auto_refresh", () -> config.libraryAutoRefresh,
                v -> config.libraryAutoRefresh = v);
        if (YandexCdp.supported()) {
            yandexButton = addRenderableWidget(new GlassTextButton(x, y + 96, w, 20, yandexLabel(),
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

    private void initGeneral(int x, int y, int w) {
        int half = w / 2 - 4;
        int right = x + w / 2 + 4;
        addRenderableWidget(new GlassTextButton(x, y, half, 20, fontLabel(), button -> {
            config.interFont = !config.interFont;
            rebuildWidgets();
        }));
        addRenderableWidget(new GlassTextButton(right, y, half, 20, Component.translatable("glassify.settings.reset_all"),
                button -> minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
                    if (confirmed) {
                        config.resetToDefaults();
                        float[] hsb = ColorMath.toHsb(config.equalizerColor);
                        hue = hsb[0];
                        saturation = hsb[1];
                        brightness = hsb[2];
                    }
                    minecraft.gui.setScreen(this);
                }, Component.translatable("glassify.settings.reset_all.title"),
                        Component.translatable("glassify.settings.reset_all.message")))));
        // Animation speed 50..200%.
        slider(x, y + 28, w, "glassify.settings.animation_speed", (config.animationSpeed - 0.5) / 1.5,
                v -> Math.round((0.5 + v * 1.5) * 100) + "%", v -> config.animationSpeed = (float) (0.5 + v * 1.5), true);
        // Size of the Glassify screens 50..150%, in 5% steps; applied when the slider is let go.
        slider(x, y + 28 + ROW, w, "glassify.settings.gui_size", (config.guiSize - 0.5) / 1.0,
                v -> Math.round((0.5 + v) * 20) * 5 + "%", v -> config.guiSize = Math.round((0.5f + (float) v) * 20) / 20f,
                true);
    }

    // ---- Widgets ----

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
    private void toggle(int x, int y, int w, String key, BooleanSupplier get, Consumer<Boolean> set) {
        addRenderableWidget(new GlassTextButton(x, y, w, 20, toggleLabel(key, get.getAsBoolean()), button -> {
            set.accept(!get.getAsBoolean());
            button.setMessage(toggleLabel(key, get.getAsBoolean()));
        }));
    }

    private static Component toggleLabel(String key, boolean on) {
        return Component.translatable("glassify.settings.toggle", Component.translatable(key),
                Component.translatable(on ? "glassify.settings.on" : "glassify.settings.off"));
    }

    private GlassSlider slider(int x, int y, int w, String key, double value, DoubleFunction<String> format,
                               DoubleConsumer onChange, boolean active) {
        GlassSlider slider = addRenderableWidget(new GlassSlider(x + LABEL_SPACE, y, w - LABEL_SPACE - VALUE_SPACE, 16, null,
                Component.translatable(key), value, format, onChange).labelSpace(LABEL_SPACE));
        slider.active = active;
        return slider;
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

    private Component colorModeLabel() {
        return Component.translatable("glassify.settings.eq_color",
                Component.translatable("glassify.settings.eq_color." + config.equalizerColorMode));
    }

    @Override
    public void added() {
        super.added();
        // Keeps the players polled (the Yandex Music status row follows its debug port).
        MediaService.get().startWatching();
        animation.start();
        appear.start(contentY(), 0);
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

    /** Glass saturation relative to the real colours: the middle is "0%", the ends -50% and +50%. */
    private static String saturationLabel(double value) {
        int change = Math.round((Math.round(value * 14) / 14f - 0.5f) * 100);
        return (change > 0 ? "+" : "") + change + "%";
    }

    private static String tintLabel(double value) {
        return Component.translatable(value < 0.2 ? "glassify.settings.tint_clear"
                : value > 0.8 ? "glassify.settings.tint_tinted" : "glassify.settings.tint_mixed").getString();
    }

    // ---- Drawing ----

    @Override
    protected void scaledBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            super.scaledBackground(graphics, mouseX, mouseY, partialTick);
        }
        animation.update(children());
        float alpha = animation.alpha();
        appear.apply(alpha);
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, 14, alpha);
        // The selected section's bubble glides to it, like a macOS sidebar selection.
        long now = System.nanoTime();
        float dt = pillFrame == 0 ? 0 : Math.min(0.1f, (now - pillFrame) / 1e9f);
        pillFrame = now;
        float target = top + CONTENT_TOP + tab.ordinal() * TAB_STEP;
        pillY = Float.isNaN(pillY) ? target : Anim.approach(pillY, target, dt, 14);
        IslandRendering.glassButton(graphics, left + PADDING, Math.round(pillY), SIDEBAR_WIDTH, TAB_HEIGHT, 1, true, alpha);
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
        float alpha = animation.alpha();
        graphics.text(font, UiFont.bold(title.copy()), left + PADDING, top + 9, Anim.withAlpha(0xFFFFFFFF, alpha), false);
        // The open section's name on the right of the header, fading in when it changes.
        Component section = Component.translatable(tab.key);
        float fade = tabChange.value();
        int sectionX = left + PANEL_WIDTH - PADDING - font.width(section);
        graphics.text(font, section, sectionX + Math.round((1 - fade) * 6), top + 9,
                Anim.withAlpha(0xFFA0A0A8, alpha * fade), false);
        graphics.horizontalLine(left + 8, left + PANEL_WIDTH - 9, top + 20, Anim.withAlpha(0x30FFFFFF, alpha));
        // The sidebar's edge.
        int divider = left + PADDING + SIDEBAR_WIDTH + 6;
        graphics.verticalLine(divider, top + CONTENT_TOP - 2, top + PANEL_HEIGHT - 10, Anim.withAlpha(0x22FFFFFF, alpha));
        if (tab == Tab.COLORS) {
            drawColorPreview(graphics, alpha);
        }
    }

    /** A little compact island under the colour options, with dancing bars and a progress bar in the chosen colours. */
    private void drawColorPreview(GuiGraphicsExtractor graphics, float alpha) {
        int previewY = contentY() + 52 + 3 * ROW + 4 + ROW + 8;
        float a = alpha * appear.alpha(previewY);
        if (a <= 0.02f) {
            return;
        }
        int x = contentX() + (contentWidth() - PREVIEW_WIDTH) / 2;
        int y = previewY + appear.offset(previewY);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.ISLAND, x, y, PREVIEW_WIDTH, PREVIEW_HEIGHT,
                PREVIEW_HEIGHT / 2f, a);
        int equalizer = DynamicIsland.equalizerColor();
        // The cover, the title and the bars like the compact island.
        IslandRendering.shape(graphics, IslandRendering.SOLID, x + 7, y + 5, 14, 14, Anim.withAlpha(0xFF3A3A40, a));
        graphics.text(font, Component.translatable("glassify.settings.preview"), x + 26, y + 8, Anim.withAlpha(0xFFFFFFFF, a),
                false);
        double time = System.currentTimeMillis() / 1000.0;
        for (int i = 0; i < 5; i++) {
            float level = 0.35f + 0.65f * (float) Math.abs(Math.sin(time * (2.1 + i * 0.37) + i * 1.3));
            int barHeight = Math.max(2, Math.round(12 * level));
            int barX = x + PREVIEW_WIDTH - 32 + i * 4;
            IslandRendering.shape(graphics, IslandRendering.SOLID, barX, y + 12 - barHeight / 2, 2, barHeight,
                    Anim.withAlpha(equalizer, a));
        }
        int barLeft = x + 12;
        int barWidth = PREVIEW_WIDTH - 24;
        float played = (float) ((time / 8) % 1);
        IslandRendering.shape(graphics, IslandRendering.SOLID, barLeft, y + PREVIEW_HEIGHT - 6, barWidth, 2,
                Anim.withAlpha(0x40FFFFFF, a));
        IslandRendering.shape(graphics, IslandRendering.SOLID, barLeft, y + PREVIEW_HEIGHT - 6,
                Math.max(2, Math.round(barWidth * played)), 2, Anim.withAlpha(DynamicIsland.progressColor(equalizer), a));
    }

    @Override
    protected boolean scaledMouseReleased(MouseButtonEvent event) {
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
