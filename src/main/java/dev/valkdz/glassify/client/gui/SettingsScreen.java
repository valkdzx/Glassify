package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.render.Theme;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.MediaService;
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
        int half = w / 2 - 4;
        int y = top + 26;
        int sliderX = x + LABEL_SPACE;
        int sliderW = w - LABEL_SPACE - VALUE_SPACE;
        boolean glass = !Theme.current().opaque();

        addRenderableWidget(new GlassTextButton(x, y, half, 20, themeLabel(), button -> {
            config.theme = Theme.current().next().id();
            rebuildWidgets();
        }));
        addRenderableWidget(new GlassTextButton(x + w / 2 + 4, y, half, 20, fontLabel(), button -> {
            config.interFont = !config.interFont;
            rebuildWidgets();
        }));

        int sliders = y + 26;
        GlassSlider refraction = addRenderableWidget(new GlassSlider(sliderX, sliders, sliderW, 16, null,
                Component.translatable("glassify.settings.refraction"), config.glassRefraction, SettingsScreen::percent,
                v -> config.glassRefraction = (float) v).labelSpace(LABEL_SPACE));
        GlassSlider blur = addRenderableWidget(new GlassSlider(sliderX, sliders + ROW, sliderW, 16, null,
                Component.translatable("glassify.settings.blur"), config.glassBlur, SettingsScreen::percent,
                v -> config.glassBlur = (float) v).labelSpace(LABEL_SPACE));
        GlassSlider tint = addRenderableWidget(new GlassSlider(sliderX, sliders + 2 * ROW, sliderW, 16, null,
                Component.translatable("glassify.settings.tint"), config.glassTint, SettingsScreen::tintLabel,
                v -> config.glassTint = (float) v).labelSpace(LABEL_SPACE));
        // The glass sliders do nothing with an opaque theme.
        refraction.active = glass;
        blur.active = glass;
        tint.active = glass;
        addRenderableWidget(new GlassSlider(sliderX, sliders + 3 * ROW, sliderW, 16, null, Component.translatable("glassify.settings.offset"),
                config.islandOffset / 40.0, v -> Math.round(v * 40) + "px", v -> config.islandOffset = (int) Math.round(v * 40)).labelSpace(LABEL_SPACE));

        int buttons = sliders + 4 * ROW;
        addRenderableWidget(new GlassTextButton(x, buttons, half, 20, islandLabel(), button -> {
            config.hudEnabled = !config.hudEnabled;
            button.setMessage(islandLabel());
        }));
        addRenderableWidget(new GlassTextButton(x + w / 2 + 4, buttons, half, 20,
                Component.translatable("glassify.settings.reset"), button -> {
                    GlassifyConfig defaults = new GlassifyConfig();
                    config.glassRefraction = defaults.glassRefraction;
                    config.glassBlur = defaults.glassBlur;
                    config.glassTint = defaults.glassTint;
                    config.islandOffset = defaults.islandOffset;
                    rebuildWidgets();
                }));
        addRenderableWidget(new GlassTextButton(x, buttons + ROW, w, 20, sourceLabel(), button -> {
            List<String> sources = sources();
            int current = sources.indexOf(config.sourceApp == null ? "" : config.sourceApp);
            config.sourceApp = sources.get((current + 1) % sources.size());
            MediaService.get().changeSource(config.sourceApp);
            button.setMessage(sourceLabel());
        }));
        addRenderableWidget(new GlassTextButton(x, buttons + 2 * ROW, w, 20, libraryLabel(), button -> {
            config.libraryProvider = "yandex".equals(config.libraryProvider) ? "spotify" : "yandex";
            button.setMessage(libraryLabel());
        }));
        addRenderableWidget(new GlassTextButton(x, buttons + 3 * ROW, half, 20, lyricsLabel(), button -> {
            config.showLyrics = !config.showLyrics;
            button.setMessage(lyricsLabel());
        }));
        addRenderableWidget(new GlassTextButton(x + w / 2 + 4, buttons + 3 * ROW, half, 20, coverLabel(), button -> {
            config.coverBackground = !config.coverBackground;
            button.setMessage(coverLabel());
        }));
        addRenderableWidget(new GlassTextButton(left + (PANEL_WIDTH - 90) / 2, top + PANEL_HEIGHT - 28, 90, 20,
                Component.translatable("gui.done"), button -> onClose()));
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
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, 14, alpha);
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
