package dev.valkdz.glassify.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.glassify.client.MainClient;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import dev.valkdz.glassify.yandex.YandexCdp;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/** The player opened with /glassify: glass panel with cover, track info, timeline, controls and volume. */
public class PlayerScreen extends ScaledScreen {
    /** Hides Screen.font: the mod font (Minecraft or Inter), refreshed in init. */
    private Font font = UiFont.get();
    private static final int PANEL_WIDTH = 320;
    private static final int PANEL_HEIGHT = 156;
    private static final int COVER_SIZE = 96;
    private static final int PADDING = 10;
    private static final int BUTTON_SIZE = 20;
    private static final int BUTTON_GAP = 4;
    private static final int PANEL_RADIUS = 14;
    private static final int GEAR_SIZE = 16;
    private static final int LYRICS_GAP = 8;

    private static final int COLOR_GREEN = 0xFF1DB954;
    private static final int COLOR_WHITE = 0xFFFFFFFF;
    private static final int COLOR_GRAY = 0xFFB3B3B3;
    private static final int COLOR_DARK_GRAY = 0xFF7F7F7F;
    private static final int COLOR_ERROR = 0xFFE5534B;
    private static final int COLOR_PLACEHOLDER = 0xFF282828;

    private final MediaService service = MediaService.get();

    private int left;
    private int top;
    private int infoX;
    private int infoWidth;
    private final Timeline timeline = new Timeline();
    private final LyricsPanel lyricsPanel = new LyricsPanel();
    private final Transition lyricsSlide = new Transition(320);
    private float slideOffset;
    private int ghostLyricsX = Integer.MIN_VALUE;
    /** The lyrics panel right of the player (when lyrics are on in the settings). */
    private boolean lyricsShown;
    private int lyricsX;

    private IconButton shuffleButton;
    private IconButton previousButton;
    private IconButton playButton;
    private IconButton nextButton;
    private IconButton repeatButton;
    private GlassSlider volumeSlider;
    private IconButton likeButton;
    private IconButton lyricsButton;
    private int lyricsIconX;
    private int likeIconX;
    /** Offered while Yandex Music runs without its debug port: restarts it so next, shuffle and repeat work. */
    private GlassTextButton yandexControlButton;
    /** Spotify track behind the current Windows media track, for the heart; looked up when the track changes. */

    private final ScreenAnimation animation = new ScreenAnimation();
    private final TrackLine titleLine = new TrackLine(true);
    private final TrackLine artistLine = new TrackLine(false);
    private final TrackLine albumLine = new TrackLine(false);
    /** "Up next": the following tracks in a small glass panel under the player. */
    private final UpNext upNext = new UpNext();
    private float upNextAlpha;
    private int upNextCount;
    private long upNextFrame;
    private static final int UP_NEXT_GAP = 8;
    private static final int UP_NEXT_HEADER = 22;
    private static final int UP_NEXT_ROW = 20;
    private static final int UP_NEXT_COVER = 16;
    /** Space kept free around the panels on small windows. */
    private static final int SCREEN_MARGIN = 8;
    /** Where "Up next" goes: below the player (as many rows as fit), or beside it on short windows. */
    private int upNextX;
    private int upNextWidth;
    private int upNextRows;
    private boolean upNextBeside;
    /** Width of everything shown side by side, for centring and the open animation. */
    private int totalWidth;

    /**
     * Compact player for small windows (where the player with Up next under it doesn't fit): the same controls in a
     * smaller panel (cover, track lines and transport side by side, the timeline and volume rows below), and a side
     * panel that switches between the lyrics and Up next.
     */
    private static final int COMPACT_WIDTH = 262;
    private static final int COMPACT_HEIGHT = 120;
    private static final int COMPACT_COVER = 64;
    private static final int SIDE_WIDTH = 164;
    private static final int SIDE_GAP = 6;
    private static final int TAB_HEIGHT = 16;
    private boolean compact;
    private int panelWidth = PANEL_WIDTH;
    private int panelHeight = PANEL_HEIGHT;
    private int coverSize = COVER_SIZE;
    private int sideX;
    private boolean sideLyrics;
    private boolean sideUpNext;
    /** Which side panel tab is open (remembered while the game runs). */
    private static boolean sideLyricsTab = true;
    /** The animation's alpha for this frame. */
    private float alpha = 1;

    public PlayerScreen() {
        super(Component.translatable("glassify.screen.title"));
    }

    @Override
    protected int fitWidth() {
        if (!wantsCompact()) {
            return PANEL_WIDTH;
        }
        GlassifyConfig config = GlassifyConfig.get();
        return COMPACT_WIDTH + (config.showLyrics || config.upNext ? SIDE_GAP + SIDE_WIDTH : 0);
    }

    @Override
    protected int fitHeight() {
        return wantsCompact() ? COMPACT_HEIGHT : PANEL_HEIGHT;
    }

    /** Whether the normal player (with Up next below it, when on) doesn't fit the window at the size setting. */
    private boolean wantsCompact() {
        float guiWidth = minecraft.getWindow().getGuiScaledWidth() / size();
        float guiHeight = minecraft.getWindow().getGuiScaledHeight() / size();
        int upNextSpace = GlassifyConfig.get().upNext ? UP_NEXT_GAP + UP_NEXT_HEADER + UpNext.SHOWN * UP_NEXT_ROW + 4 : 0;
        return guiHeight < PANEL_HEIGHT + upNextSpace + 2 * SCREEN_MARGIN || guiWidth < PANEL_WIDTH + 2 * SCREEN_MARGIN;
    }

    @Override
    protected void scaledInit() {
        font = UiFont.get();
        compact = wantsCompact();
        if (compact) {
            initCompact();
            return;
        }
        panelWidth = PANEL_WIDTH;
        panelHeight = PANEL_HEIGHT;
        coverSize = COVER_SIZE;
        sideLyrics = false;
        sideUpNext = false;
        lyricsShown = GlassifyConfig.get().showLyrics && GlassifyConfig.get().lyricsPanel
                && width >= PANEL_WIDTH + LYRICS_GAP + LyricsPanel.WIDTH + 16;
        layoutPanels();
        infoX = left + PADDING + COVER_SIZE + PADDING;
        infoWidth = left + PANEL_WIDTH - PADDING - infoX;

        addTransport();
        addVolume(top + PADDING + COVER_SIZE + 12);
        addHeaderIcons();
        updateWidgets();
    }

    /** The compact layout: player panel and the lyrics / Up next side panel, centred together. */
    private void initCompact() {
        GlassifyConfig config = GlassifyConfig.get();
        panelWidth = COMPACT_WIDTH;
        panelHeight = COMPACT_HEIGHT;
        coverSize = COMPACT_COVER;
        lyricsShown = false;
        upNextBeside = false;
        upNextRows = UpNext.SHOWN;
        sideLyrics = config.showLyrics;
        sideUpNext = config.upNext;
        boolean side = sideLyrics || sideUpNext;
        totalWidth = panelWidth + (side ? SIDE_GAP + SIDE_WIDTH : 0);
        left = (width - totalWidth) / 2;
        top = (height - panelHeight) / 2;
        sideX = left + panelWidth + SIDE_GAP;
        infoX = left + PADDING + coverSize + PADDING;
        infoWidth = left + panelWidth - PADDING - infoX;

        addTransport();
        addVolume(timelineY() + 14);
        addHeaderIcons();
        if (sideLyrics && sideUpNext) {
            // Two tabs on top of the side panel, like the settings tabs.
            int tabWidth = (SIDE_WIDTH - 2 * 6 - 4) / 2;
            GlassTextButton lyricsTab = addRenderableWidget(new GlassTextButton(sideX + 6, top + 6, tabWidth, TAB_HEIGHT,
                    Component.translatable("glassify.library.lyrics"), button -> {
                        sideLyricsTab = true;
                        rebuildWidgets();
                    }).icon(Icon.LYRICS).fixedSize());
            GlassTextButton upNextTab = addRenderableWidget(new GlassTextButton(sideX + 6 + tabWidth + 4, top + 6, tabWidth,
                    TAB_HEIGHT, Component.translatable("glassify.player.up_next"), button -> {
                        sideLyricsTab = false;
                        rebuildWidgets();
                    }).icon(Icon.LIBRARY).fixedSize());
            lyricsTab.setSelected(sideLyricsTab);
            upNextTab.setSelected(!sideLyricsTab);
        }
        updateWidgets();
    }

    /** Whether the side panel shows the lyrics (else Up next). */
    private boolean sideShowsLyrics() {
        return sideLyrics && (!sideUpNext || sideLyricsTab);
    }

    /** Shuffle, previous, play, next and repeat, at the bottom of the info column (level with the cover's bottom). */
    private void addTransport() {
        int rowWidth = 5 * BUTTON_SIZE + 4 * BUTTON_GAP;
        int x = infoX + (infoWidth - rowWidth) / 2;
        int y = top + PADDING + coverSize - BUTTON_SIZE;
        int step = BUTTON_SIZE + BUTTON_GAP;

        shuffleButton = addRenderableWidget(new IconButton(x, y, BUTTON_SIZE, Icon.SHUFFLE,
                Component.translatable("glassify.button.shuffle"), service::toggleShuffle));
        previousButton = addRenderableWidget(new IconButton(x + step, y, BUTTON_SIZE, Icon.PREVIOUS,
                Component.translatable("glassify.button.previous"), service::previous));
        playButton = addRenderableWidget(new IconButton(x + 2 * step, y, BUTTON_SIZE, Icon.PLAY,
                Component.translatable("glassify.button.play"), service::togglePlay));
        nextButton = addRenderableWidget(new IconButton(x + 3 * step, y, BUTTON_SIZE, Icon.NEXT,
                Component.translatable("glassify.button.next"), service::next));
        repeatButton = addRenderableWidget(new IconButton(x + 4 * step, y, BUTTON_SIZE, Icon.REPEAT,
                Component.translatable("glassify.button.repeat"), service::cycleRepeat));
    }

    /** The volume row across the panel. */
    private void addVolume(int y) {
        MediaState state = service.state();
        int sliderX = left + PADDING + GlassSlider.ICON_SPACE;
        int sliderWidth = panelWidth - 2 * PADDING - GlassSlider.ICON_SPACE - GlassSlider.VALUE_SPACE;
        volumeSlider = addRenderableWidget(new GlassSlider(sliderX, y, sliderWidth, 16,
                Icon.VOLUME, null, state != null && state.hasVolume() ? state.volume() / 100.0 : 1.0,
                v -> Math.round(v * 100) + "%", v -> service.setVolume((int) Math.round(v * 100))));
    }

    /** Lyrics, like, library and settings in the panel's top-right corner, and the Yandex Music offer under it. */
    private void addHeaderIcons() {
        // The heart saves the playing track to Spotify's liked songs (when logged in to the Spotify library).
        // Shows or hides the lyrics panel on the right.
        int settingsX = left + panelWidth - PADDING - GEAR_SIZE;
        int libraryX = settingsX - GEAR_SIZE - BUTTON_GAP;
        likeIconX = libraryX - GEAR_SIZE - BUTTON_GAP;
        lyricsIconX = likeIconX - GEAR_SIZE - 4;
        lyricsButton = null;
        if (GlassifyConfig.get().showLyrics) {
            lyricsButton = addRenderableWidget(new IconButton(lyricsIconX,
                    top + PADDING - 2, GEAR_SIZE, Icon.LYRICS, Component.translatable("glassify.library.lyrics"), () -> {
                        if (compact) {
                            // Compact: the side panel's lyrics tab (or back to Up next).
                            sideLyricsTab = !sideShowsLyrics();
                            rebuildWidgets();
                            return;
                        }
                        GlassifyConfig.get().lyricsPanel = !GlassifyConfig.get().lyricsPanel;
                        GlassifyConfig.get().save();
                        // Slide the player from where it was to its new place; a closed panel fades out in place.
                        int oldLeft = left;
                        int oldLyricsX = lyricsX;
                        boolean wasShown = lyricsShown;
                        rebuildWidgets();
                        slideOffset = oldLeft - left;
                        ghostLyricsX = wasShown && !lyricsShown ? oldLyricsX : Integer.MIN_VALUE;
                        lyricsSlide.start();
                    }));
            lyricsButton.setHighlighted(compact ? sideShowsLyrics() : lyricsShown);
        }
        yandexControlButton = addRenderableWidget(new GlassTextButton(left + (panelWidth - 230) / 2, top + panelHeight + 8,
                230, 20, Component.translatable("glassify.yandex.full_control"), button -> confirmYandexRestart()));
        yandexControlButton.setTooltip(Tooltip.create(Component.translatable("glassify.yandex.full_control.tooltip")));
        likeButton = addRenderableWidget(new IconButton(likeIconX, top + PADDING - 2, GEAR_SIZE,
                Icon.HEART_OUTLINE, Component.translatable("glassify.button.like"), LikeController.INSTANCE::toggle).popOnPress());
        // The list icon opens the library, the gear all settings.
        addRenderableWidget(new IconButton(libraryX, top + PADDING - 2, GEAR_SIZE,
                Icon.LIBRARY, Component.translatable("glassify.library.title"),
                () -> minecraft.gui.setScreen(new LibraryScreen(this))));
        addRenderableWidget(new IconButton(settingsX, top + PADDING - 2, GEAR_SIZE,
                Icon.SETTINGS, Component.translatable("glassify.settings.title"),
                () -> minecraft.gui.setScreen(new SettingsScreen(this))));
    }

    @Override
    public void added() {
        super.added();
        animation.start();
        service.startWatching();
    }

    @Override
    public void removed() {
        service.stopWatching();
        super.removed();
    }


    @Override
    public boolean keyPressed(KeyEvent event) {
        // The open-player key (X) toggles: pressed in the player it closes it again.
        if (MainClient.openPlayer != null && MainClient.openPlayer.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    /** Esc and the close key play a short fade-out first; the screen is removed when it ends. */
    @Override
    public void onClose() {
        animation.close(super::onClose);
    }

    /**
     * Places the player, the lyrics and "Up next". Normally Up next sits below the centred player; on a short window
     * the player moves up to make room, Up next shows as many rows as fit, and when not even all of them fit it
     * moves beside the player instead (where the lyrics would be, if they're off and the window is wide enough).
     */
    private void layoutPanels() {
        boolean wantsUpNext = GlassifyConfig.get().upNext;
        int fullUpNext = UP_NEXT_GAP + UP_NEXT_HEADER + UpNext.SHOWN * UP_NEXT_ROW + 4;
        int centred = (height - PANEL_HEIGHT) / 2;
        top = wantsUpNext ? Math.max(Math.min(centred, height - SCREEN_MARGIN - PANEL_HEIGHT - fullUpNext),
                Math.min(centred, SCREEN_MARGIN)) : centred;
        int below = height - SCREEN_MARGIN - (top + PANEL_HEIGHT + UP_NEXT_GAP + UP_NEXT_HEADER + 4);
        upNextRows = wantsUpNext ? Math.clamp(below / UP_NEXT_ROW, 0, UpNext.SHOWN) : 0;
        upNextBeside = wantsUpNext && upNextRows < UpNext.SHOWN && !lyricsShown
                && width >= PANEL_WIDTH + LYRICS_GAP + LyricsPanel.WIDTH + 2 * SCREEN_MARGIN;
        if (upNextBeside) {
            top = centred;
            upNextRows = UpNext.SHOWN;
        }
        boolean side = lyricsShown || upNextBeside;
        totalWidth = PANEL_WIDTH + (side ? LYRICS_GAP + LyricsPanel.WIDTH : 0);
        left = (width - totalWidth) / 2;
        lyricsX = left + PANEL_WIDTH + LYRICS_GAP;
        upNextX = upNextBeside ? lyricsX : left;
        upNextWidth = upNextBeside ? LyricsPanel.WIDTH : PANEL_WIDTH;
    }

    private void beginTransform(GuiGraphicsExtractor graphics) {
        animation.begin(graphics, left + totalWidth / 2f, top + panelHeight / 2f);
        graphics.pose().pushMatrix();
        graphics.pose().translate(currentSlide(), 0);
    }

    /** Offset of the player while it slides to its new place after the lyrics panel was toggled. */
    private float currentSlide() {
        return slideOffset * (1 - lyricsSlide.value());
    }

    /** The lyrics panel fades in after being turned on. */
    private float lyricsAlpha() {
        return lyricsShown ? alpha * lyricsSlide.value(ghostLyricsX == Integer.MIN_VALUE ? 80 : 0) : 0;
    }

    private void endTransform(GuiGraphicsExtractor graphics) {
        graphics.pose().popMatrix();
        animation.end(graphics);
    }

    private int fade(int color) {
        int a = Math.round((color >>> 24) * Math.max(0, Math.min(1, alpha)));
        return a << 24 | color & 0xFFFFFF;
    }

    @Override
    public void tick() {
        updateWidgets();
    }

    /** Whether the followed app is Yandex Music (picked, or the only player when following any app). */
    private boolean followsYandex() {
        String source = GlassifyConfig.get().sourceApp == null ? "" : GlassifyConfig.get().sourceApp;
        return source.contains("yandex")
                || source.isEmpty() && service.availableApps().stream().anyMatch(app -> app.toLowerCase(java.util.Locale.ROOT).contains("yandex"));
    }

    /** Restarting stops the music for a moment, so ask first. */
    private void confirmYandexRestart() {
        minecraft.gui.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(confirmed -> {
            if (confirmed) {
                YandexCdp.get().restartWithDebugPort();
            }
            minecraft.gui.setScreen(this);
        }, Component.translatable("glassify.yandex.restart.title"), Component.translatable("glassify.yandex.restart.message")));
    }

    private void updateWidgets() {
        MediaState state = service.state();
        boolean has = state != null;
        Tooltip unsupported = Tooltip.create(Component.translatable("glassify.unsupported_control"));

        playButton.setIcon(has && state.playing() ? Icon.PAUSE : Icon.PLAY);
        playButton.active = has && state.canToggle();
        previousButton.active = has && state.canPrevious();
        nextButton.active = has && state.canNext();

        shuffleButton.active = has && state.canShuffle() && state.shuffle() != null;
        shuffleButton.setHighlighted(has && Boolean.TRUE.equals(state.shuffle()));
        shuffleButton.setTooltip(has && !shuffleButton.active ? unsupported : null);

        MediaState.RepeatMode repeat = has ? state.repeat() : MediaState.RepeatMode.OFF;
        repeatButton.active = has && state.canRepeat() && repeat != MediaState.RepeatMode.UNKNOWN;
        repeatButton.setIcon(repeat == MediaState.RepeatMode.TRACK ? Icon.REPEAT_ONE : Icon.REPEAT);
        repeatButton.setHighlighted(repeat == MediaState.RepeatMode.LIST || repeat == MediaState.RepeatMode.TRACK);
        repeatButton.setTooltip(has && !repeatButton.active ? unsupported : null);

        LikeController.INSTANCE.update(likeButton, state);
        if (lyricsButton != null) {
            // With no heart button, slide the microphone into its vacant slot to keep the header compact.
            lyricsButton.setX(likeButton.visible ? lyricsIconX : likeIconX);
        }
        yandexControlButton.visible = followsYandex() && YandexCdp.get().canOfferRestart();
        volumeSlider.active = has && state.hasVolume();
        if (has && state.hasVolume() && !volumeSlider.isDragging()) {
            volumeSlider.sync(state.volume() / 100.0);
        }
    }

    @Override
    protected void scaledBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // No vanilla blur or dimming: the glass panel itself blurs what's behind it.
        if (minecraft.level == null) {
            super.scaledBackground(graphics, mouseX, mouseY, partialTick);
        }
        animation.update(children());
        alpha = animation.alpha();
        beginTransform(graphics);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, panelWidth, panelHeight, PANEL_RADIUS, alpha);
        if (compact) {
            if (sideLyrics || sideUpNext) {
                IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, sideX, top, SIDE_WIDTH, panelHeight,
                        PANEL_RADIUS, alpha);
            }
            if (sideLyrics && sideUpNext) {
                // The selected tab's bubble.
                int tabWidth = (SIDE_WIDTH - 2 * 6 - 4) / 2;
                IslandRendering.glassButton(graphics, sideX + 6 + (sideLyricsTab ? 0 : tabWidth + 4), top + 6, tabWidth,
                        TAB_HEIGHT, 1, true, alpha);
            }
            updateUpNext();
            endTransform(graphics);
            return;
        }
        if (lyricsShown) {
            float panelAlpha = lyricsAlpha();
            IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, lyricsX, top, LyricsPanel.WIDTH, PANEL_HEIGHT,
                    PANEL_RADIUS, panelAlpha);
        } else if (ghostLyricsX != Integer.MIN_VALUE && !lyricsSlide.done(0)) {
            // The closed panel stays where it was (undo the slide) and fades out.
            graphics.pose().pushMatrix();
            graphics.pose().translate(-currentSlide(), 0);
            IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, ghostLyricsX, top, LyricsPanel.WIDTH, PANEL_HEIGHT,
                    PANEL_RADIUS, alpha * (1 - lyricsSlide.value()));
            graphics.pose().popMatrix();
        }
        // Up next fades in under the player once the queue is known (and keeps its size while fading out).
        updateUpNext();
        if (upNextAlpha > 0.01f && upNextCount > 0) {
            IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, upNextX, upNextTop(), upNextWidth, upNextHeight(),
                    PANEL_RADIUS, alpha * upNextAlpha);
        }
        endTransform(graphics);
    }

    /** Follows the queue: how many rows to show and the fade in / out. */
    private void updateUpNext() {
        List<LibraryProvider.Track> next = upNext.tracks(service.state());
        long now = System.nanoTime();
        float dt = upNextFrame == 0 ? 0 : Math.min(0.1f, (now - upNextFrame) / 1e9f);
        upNextFrame = now;
        if (!next.isEmpty()) {
            upNextCount = Math.min(next.size(), upNextRows);
        }
        upNextAlpha = Anim.approach(upNextAlpha, next.isEmpty() ? 0 : 1, dt, 10);
    }

    /** Top of the side panel's content: below the tabs when there are two. */
    private int sideContentTop() {
        return top + (sideLyrics && sideUpNext ? 6 + TAB_HEIGHT + 4 : 8);
    }

    /** The compact side panel: the lyrics, or Up next (with its own heading when it has no tab). */
    private void extractSide(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int contentTop = sideContentTop();
        int contentHeight = top + panelHeight - 6 - contentTop;
        if (sideShowsLyrics()) {
            lyricsPanel.draw(graphics, font, service.state(), sideX, contentTop, SIDE_WIDTH, contentHeight, mouseX, mouseY,
                    alpha);
            return;
        }
        if (!sideUpNext) {
            return;
        }
        int rowsTop = contentTop + 2;
        if (!sideLyrics) {
            graphics.text(font, UiFont.bold(Component.translatable("glassify.player.up_next")), sideX + PADDING, contentTop,
                    fade(COLOR_WHITE), false);
            rowsTop = contentTop + 16;
        }
        List<LibraryProvider.Track> next = upNext.tracks(service.state());
        if (next.isEmpty()) {
            UiFont.centered(graphics, font, Component.translatable("glassify.player.up_next_empty"), sideX + SIDE_WIDTH / 2,
                    contentTop + contentHeight / 2 - 4, fade(0xB0FFFFFF));
            return;
        }
        int rows = Math.min(upNextCount, Math.max(0, (top + panelHeight - 6 - rowsTop) / UP_NEXT_ROW));
        drawUpNextRows(graphics, next, sideX + PADDING, rowsTop, SIDE_WIDTH - 2 * PADDING, rows, alpha * upNextAlpha);
    }

    private int upNextTop() {
        return upNextBeside ? top : top + PANEL_HEIGHT + UP_NEXT_GAP;
    }

    private int upNextHeight() {
        return UP_NEXT_HEADER + upNextCount * UP_NEXT_ROW + 4;
    }

    /** "Up next" and the following tracks: cover, title in bold, artists after it. */
    private void extractUpNext(GuiGraphicsExtractor graphics) {
        float a = alpha * upNextAlpha;
        List<LibraryProvider.Track> next = upNext.tracks(service.state());
        if (a < 0.02f || next.isEmpty() || upNextCount == 0) {
            return;
        }
        int panelTop = upNextTop();
        int x = upNextX + PADDING;
        graphics.text(font, UiFont.bold(Component.translatable("glassify.player.up_next")), x, panelTop + 8,
                Anim.withAlpha(0xFFFFFFFF, a), false);
        drawUpNextRows(graphics, next, x, panelTop + UP_NEXT_HEADER, upNextWidth - 2 * PADDING, upNextCount, a);
    }

    /** The rows of Up next: cover, title in bold, artists after it. */
    private void drawUpNextRows(GuiGraphicsExtractor graphics, List<LibraryProvider.Track> next, int x, int rowsTop,
                                int width, int rows, float a) {
        int textX = x + UP_NEXT_COVER + 8;
        int textWidth = x + width - textX;
        for (int i = 0; i < Math.min(next.size(), rows); i++) {
            LibraryProvider.Track track = next.get(i);
            int rowTop = rowsTop + i * UP_NEXT_ROW;
            Identifier cover = track.coverUrl() != null ? RemoteImages.INSTANCE.get(track.coverUrl()) : null;
            if (cover != null) {
                IslandRendering.roundedTexture(graphics, cover, x, rowTop, UP_NEXT_COVER, Anim.withAlpha(0xFFFFFFFF, a));
            } else {
                IslandRendering.shape(graphics, IslandRendering.SOLID, x, rowTop, UP_NEXT_COVER, UP_NEXT_COVER,
                        Anim.withAlpha(0xFF2A2A2E, a));
            }
            Component title = GuiText.bold(font, track.title() != null ? track.title() : "?", textWidth);
            int titleWidth = font.width(title);
            graphics.text(font, title, textX, rowTop + 4, Anim.withAlpha(0xFFFFFFFF, a), false);
            if (track.artists() != null && !track.artists().isEmpty() && titleWidth + 12 < textWidth) {
                graphics.text(font, GuiText.plain(font, "  " + track.artists(), textWidth - titleWidth), textX + titleWidth,
                        rowTop + 4, Anim.withAlpha(CoverArt.INSTANCE.secondaryText(), a), false);
            }
        }
    }

    @Override
    protected void scaledRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        beginTransform(graphics);
        super.scaledRender(graphics, mouseX, mouseY, partialTick);
        extractPlayer(graphics, mouseX, mouseY);
        if (compact) {
            extractSide(graphics, mouseX, mouseY);
        } else if (lyricsShown) {
            lyricsPanel.draw(graphics, font, service.state(), lyricsX, top, LyricsPanel.WIDTH, PANEL_HEIGHT, mouseX, mouseY,
                    lyricsAlpha());
        }
        extractStatusLine(graphics);
        if (!compact) {
            extractUpNext(graphics);
        }
        endTransform(graphics);
    }

    private void extractPlayer(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        MediaState state = service.state();
        int coverX = left + PADDING;
        int coverY = top + PADDING;

        boolean hasCover = state != null
                && CoverArt.INSTANCE.drawRounded(graphics, service.thumbnail(), coverX, coverY, coverSize, fade(0xFFFFFFFF));
        if (!hasCover) {
            graphics.fill(coverX, coverY, coverX + coverSize, coverY + coverSize, fade(COLOR_PLACEHOLDER));
            graphics.centeredText(font, "♪", coverX + coverSize / 2, coverY + coverSize / 2 - 4, fade(COLOR_DARK_GRAY));
        }

        int textY = top + PADDING + 2;
        if (state == null) {
            Component[] message = emptyMessage();
            graphics.text(font, message[0], infoX, textY, fade(COLOR_WHITE), false);
            graphics.textWithWordWrap(font, message[1], infoX, textY + 14, infoWidth, fade(COLOR_GRAY), false);
            return;
        }

        String title = state.title() != null ? state.title() : Component.translatable("glassify.unknown_title").getString();
        // The first two lines stop short of the icons in the corner (lyrics, like, library, settings).
        int besideGear = infoWidth - 4 * GEAR_SIZE - 16;
        // Each line slides over to the new track and scrolls when it's too long to fit.
        titleLine.draw(graphics, font, title, infoX, textY, besideGear, fade(COLOR_WHITE));
        artistLine.draw(graphics, font, state.artist(), infoX, textY + 12, besideGear, fade(CoverArt.INSTANCE.secondaryText()));
        albumLine.draw(graphics, font, state.album(), infoX, textY + 24, infoWidth,
                fade(CoverArt.INSTANCE.secondaryText() & 0xFFFFFF | 0xB0000000));

        extractTimeline(graphics, state, mouseX, mouseY);
    }

    /** Title and hint shown instead of a track: still connecting, failed, or the app isn't playing. */
    private Component[] emptyMessage() {
        return switch (service.connection()) {
            case UNSUPPORTED -> new Component[]{
                    Component.translatable("glassify.unsupported_os"),
                    Component.translatable("glassify.unsupported_os.hint")};
            case IDLE, STARTING -> new Component[]{
                    Component.translatable("glassify.connecting"),
                    Component.translatable("glassify.connecting.hint")};
            case FAILED -> new Component[]{
                    Component.translatable("glassify.bridge_failed"),
                    Component.literal(String.valueOf(service.failure()))};
            case READY -> new Component[]{
                    Component.translatable("glassify.no_session"),
                    Component.translatable("glassify.no_session.hint")};
        };
    }

    private void extractTimeline(GuiGraphicsExtractor graphics, MediaState state, int mouseX, int mouseY) {
        // Compact: a full-width row under the cover; normal: in the info column.
        timeline.draw(graphics, font, state, compact ? left + PADDING : infoX, timelineY(),
                compact ? panelWidth - 2 * PADDING : infoWidth, mouseX, mouseY, alpha);
    }

    /** Only errors are shown; there is no "connected" line any more. */
    private void extractStatusLine(GuiGraphicsExtractor graphics) {
        MediaService.Status status = service.status();
        if (status == null) {
            return;
        }
        String line = GuiText.plain(font, status.text().getString(), panelWidth - 2 * PADDING);
        graphics.text(font, line, left + PADDING, top + panelHeight - 12, fade(COLOR_ERROR), false);
    }

    @Override
    protected boolean scaledMouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && timeline.mousePressed(event.x(), event.y())) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && lyricsVisible() && lyricsPanel.click(event.x(), event.y(), service.state())) {
            return true;
        }
        return super.scaledMouseClicked(event, doubleClick);
    }

    @Override
    protected boolean scaledMouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        return lyricsVisible() && lyricsPanel.scrolled(mouseX, mouseY, vertical)
                || super.scaledMouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    protected boolean scaledMouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return timeline.mouseDragged(event.x()) || super.scaledMouseDragged(event, dragX, dragY);
    }

    @Override
    protected boolean scaledMouseReleased(MouseButtonEvent event) {
        return timeline.mouseReleased() || super.scaledMouseReleased(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Whether the lyrics are on screen (their own panel, or the compact side panel's tab). */
    private boolean lyricsVisible() {
        return compact ? sideShowsLyrics() : lyricsShown;
    }

    private int timelineY() {
        return compact ? top + PADDING + coverSize + 6 : top + PADDING + 48;
    }

}
