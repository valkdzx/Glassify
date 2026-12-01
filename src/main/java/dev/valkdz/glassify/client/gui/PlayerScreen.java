package dev.valkdz.glassify.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.glassify.client.MainClient;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import dev.valkdz.glassify.yandex.YandexCdp;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * The player opened with /glassify, as one glass card like Apple Music on the Mac: on the left the big cover with the
 * track, timeline, transport and volume under it, all centred; on the right the lyrics or "Up next", switched with a
 * segmented control, with like, library and settings beside it. Small windows get a compact layout with the same
 * controls (see {@link #initCompact}).
 */
public class PlayerScreen extends ScaledScreen {
    /** Hides Screen.font: the mod font (Minecraft or Inter), refreshed in init. */
    private Font font = UiFont.get();
    private static final int PADDING = 10;
    private static final int BUTTON_SIZE = 20;
    private static final int BUTTON_GAP = 4;
    private static final int PANEL_RADIUS = 14;
    private static final int GEAR_SIZE = 16;

    // The card: the player column on the left, the lyrics / Up next column on the right.
    private static final int CARD_PAD = 14;
    private static final int COLUMN_WIDTH = 184;
    private static final int CARD_COVER = 112;
    /** Space between the columns, with a thin divider in the middle. */
    private static final int COLUMN_GAP = 22;
    private static final int RIGHT_WIDTH = 214;
    private static final int CARD_HEIGHT = 242;
    private static final int TITLE_TOP = CARD_PAD + CARD_COVER + 9;
    private static final int TIMELINE_TOP = TITLE_TOP + 30;
    private static final int TRANSPORT_TOP = TIMELINE_TOP + 17;
    private static final int TRANSPORT_SIZE = 22;
    private static final int TRANSPORT_GAP = 8;
    private static final int VOLUME_TOP = TRANSPORT_TOP + TRANSPORT_SIZE + 9;
    private static final int TAB_WIDTH = 72;
    private static final int TAB_HEIGHT = 18;
    /** Top of the right column's content, below the tabs. */
    private static final int RIGHT_CONTENT_TOP = CARD_PAD + TAB_HEIGHT + 10;
    private static final int ROW_HEIGHT = 27;
    private static final int ROW_COVER = 22;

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

    private final ScreenAnimation animation = new ScreenAnimation();
    private final TrackLine titleLine = new TrackLine(true);
    private final TrackLine artistLine = new TrackLine(false);
    private final TrackLine albumLine = new TrackLine(false);
    /** The card's lines, centred under the cover. */
    private final TrackLine cardTitle = new TrackLine(true).centered();
    private final TrackLine cardArtist = new TrackLine(false).centered();
    private final UpNext upNext = new UpNext();
    private float upNextAlpha;
    private int upNextCount;
    private long upNextFrame;
    private int upNextRows;
    private static final int UP_NEXT_ROW = 20;
    private static final int UP_NEXT_COVER = 16;
    /** Space kept free around the panels on small windows. */
    private static final int SCREEN_MARGIN = 8;
    /** Width of everything shown side by side, for centring and the open animation. */
    private int totalWidth;

    // The card's right column.
    private int rightX;
    private boolean rightLyrics;
    private boolean rightUpNext;
    /** The content of the right column slides in when switching between lyrics and Up next. */
    private final Transition tabChange = new Transition(260);
    private float pillX = Float.NaN;
    private long pillFrame;

    /**
     * Compact player for small windows (where the card doesn't fit): the same controls in a smaller panel (cover,
     * track lines and transport side by side, the timeline and volume rows below), and a side panel that switches
     * between the lyrics and Up next.
     */
    private static final int COMPACT_WIDTH = 262;
    private static final int COMPACT_HEIGHT = 120;
    private static final int COMPACT_COVER = 64;
    private static final int SIDE_WIDTH = 164;
    private static final int SIDE_GAP = 6;
    private static final int SIDE_TAB_HEIGHT = 16;
    private boolean compact;
    private int panelWidth;
    private int panelHeight;
    private int coverSize;
    private int sideX;
    private boolean sideLyrics;
    private boolean sideUpNext;
    /** Which tab is open, lyrics or Up next (remembered while the game runs; shared by both layouts). */
    private static boolean sideLyricsTab = true;
    /** The animation's alpha for this frame. */
    private float alpha = 1;

    public PlayerScreen() {
        super(Component.translatable("glassify.screen.title"));
    }

    /** Whether the card has its right column (lyrics or Up next turned on). */
    private static boolean cardHasRight() {
        GlassifyConfig config = GlassifyConfig.get();
        return config.showLyrics && config.lyricsPanel || config.upNext;
    }

    private static int cardWidth() {
        return CARD_PAD + COLUMN_WIDTH + (cardHasRight() ? COLUMN_GAP + RIGHT_WIDTH : 0) + CARD_PAD;
    }

    @Override
    protected int fitWidth() {
        if (!wantsCompact()) {
            return cardWidth();
        }
        GlassifyConfig config = GlassifyConfig.get();
        return COMPACT_WIDTH + (config.showLyrics || config.upNext ? SIDE_GAP + SIDE_WIDTH : 0);
    }

    @Override
    protected int fitHeight() {
        return wantsCompact() ? COMPACT_HEIGHT : CARD_HEIGHT;
    }

    /** Whether the card doesn't fit the window at the size setting. */
    private boolean wantsCompact() {
        float guiWidth = minecraft.getWindow().getGuiScaledWidth() / size();
        float guiHeight = minecraft.getWindow().getGuiScaledHeight() / size();
        return guiHeight < CARD_HEIGHT + 2 * SCREEN_MARGIN || guiWidth < cardWidth() + 2 * SCREEN_MARGIN;
    }

    @Override
    protected void scaledInit() {
        font = UiFont.get();
        compact = wantsCompact();
        if (compact) {
            initCompact();
        } else {
            initCard();
        }
    }

    // ---- The card ----

    private void initCard() {
        GlassifyConfig config = GlassifyConfig.get();
        rightLyrics = config.showLyrics && config.lyricsPanel;
        rightUpNext = config.upNext;
        sideLyrics = false;
        sideUpNext = false;
        panelWidth = cardWidth();
        panelHeight = CARD_HEIGHT;
        coverSize = CARD_COVER;
        totalWidth = panelWidth;
        upNextRows = UpNext.SHOWN;
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        infoX = left + CARD_PAD;
        infoWidth = COLUMN_WIDTH;
        rightX = infoX + COLUMN_WIDTH + COLUMN_GAP;

        int rowWidth = 5 * TRANSPORT_SIZE + 4 * TRANSPORT_GAP;
        addTransport(infoX + (COLUMN_WIDTH - rowWidth) / 2, top + TRANSPORT_TOP, TRANSPORT_SIZE, TRANSPORT_GAP);
        volumeSlider = addRenderableWidget(new GlassSlider(infoX + GlassSlider.ICON_SPACE, top + VOLUME_TOP,
                COLUMN_WIDTH - GlassSlider.ICON_SPACE - GlassSlider.VALUE_SPACE, 16, Icon.VOLUME, null, currentVolume(),
                v -> Math.round(v * 100) + "%", v -> service.setVolume((int) Math.round(v * 100))));

        if (rightLyrics && rightUpNext) {
            // A segmented control: its bubble glides to the picked tab (drawn in the background).
            GlassTextButton lyricsTab = addRenderableWidget(new GlassTextButton(rightX, top + CARD_PAD, TAB_WIDTH, TAB_HEIGHT,
                    Component.translatable("glassify.library.lyrics"), button -> selectTab(true)).icon(Icon.LYRICS).fixedSize());
            GlassTextButton upNextTab = addRenderableWidget(new GlassTextButton(rightX + TAB_WIDTH + 4, top + CARD_PAD,
                    TAB_WIDTH, TAB_HEIGHT, Component.translatable("glassify.player.up_next"), button -> selectTab(false))
                    .icon(Icon.LIBRARY).fixedSize());
            lyricsTab.setSelected(sideLyricsTab);
            upNextTab.setSelected(!sideLyricsTab);
        }

        // Like, library and settings: top right of the right column, or down the right of the cover without one.
        lyricsButton = null;
        int[][] icons = new int[3][];
        for (int i = 0; i < 3; i++) {
            icons[i] = cardHasRight()
                    ? new int[]{rightX + RIGHT_WIDTH - GEAR_SIZE - (2 - i) * (GEAR_SIZE + 6), top + CARD_PAD + 1}
                    : new int[]{infoX + COLUMN_WIDTH - GEAR_SIZE, top + CARD_PAD + i * (GEAR_SIZE + 6)};
        }
        likeIconX = icons[0][0];
        lyricsIconX = likeIconX;
        likeButton = addRenderableWidget(new IconButton(icons[0][0], icons[0][1], GEAR_SIZE, Icon.HEART_OUTLINE,
                Component.translatable("glassify.button.like"), LikeController.INSTANCE::toggle).popOnPress());
        addRenderableWidget(new IconButton(icons[1][0], icons[1][1], GEAR_SIZE, Icon.LIBRARY,
                Component.translatable("glassify.library.title"), () -> minecraft.gui.setScreen(new LibraryScreen(this))));
        addRenderableWidget(new IconButton(icons[2][0], icons[2][1], GEAR_SIZE, Icon.SETTINGS,
                Component.translatable("glassify.settings.title"), () -> minecraft.gui.setScreen(new SettingsScreen(this))));
        addYandexButton();
        updateWidgets();
    }

    private void selectTab(boolean lyrics) {
        if (sideLyricsTab != lyrics) {
            sideLyricsTab = lyrics;
            tabChange.start();
            rebuildWidgets();
        }
    }

    /** Whether the card's right column shows the lyrics (else Up next). */
    private boolean rightShowsLyrics() {
        return rightLyrics && (!rightUpNext || sideLyricsTab);
    }

    private double currentVolume() {
        MediaState state = service.state();
        return state != null && state.hasVolume() ? state.volume() / 100.0 : 1.0;
    }

    // ---- The compact layout ----

    /** The compact layout: player panel and the lyrics / Up next side panel, centred together. */
    private void initCompact() {
        GlassifyConfig config = GlassifyConfig.get();
        panelWidth = COMPACT_WIDTH;
        panelHeight = COMPACT_HEIGHT;
        coverSize = COMPACT_COVER;
        rightLyrics = false;
        rightUpNext = false;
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

        int rowWidth = 5 * BUTTON_SIZE + 4 * BUTTON_GAP;
        addTransport(infoX + (infoWidth - rowWidth) / 2, top + PADDING + coverSize - BUTTON_SIZE, BUTTON_SIZE, BUTTON_GAP);
        volumeSlider = addRenderableWidget(new GlassSlider(left + PADDING + GlassSlider.ICON_SPACE, timelineY() + 14,
                panelWidth - 2 * PADDING - GlassSlider.ICON_SPACE - GlassSlider.VALUE_SPACE, 16, Icon.VOLUME, null,
                currentVolume(), v -> Math.round(v * 100) + "%", v -> service.setVolume((int) Math.round(v * 100))));
        addCompactHeaderIcons();
        if (sideLyrics && sideUpNext) {
            // Two tabs on top of the side panel, like the settings tabs.
            int tabWidth = (SIDE_WIDTH - 2 * 6 - 4) / 2;
            GlassTextButton lyricsTab = addRenderableWidget(new GlassTextButton(sideX + 6, top + 6, tabWidth, SIDE_TAB_HEIGHT,
                    Component.translatable("glassify.library.lyrics"), button -> {
                        sideLyricsTab = true;
                        rebuildWidgets();
                    }).icon(Icon.LYRICS).fixedSize());
            GlassTextButton upNextTab = addRenderableWidget(new GlassTextButton(sideX + 6 + tabWidth + 4, top + 6, tabWidth,
                    SIDE_TAB_HEIGHT, Component.translatable("glassify.player.up_next"), button -> {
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

    /** Shuffle, previous, play, next and repeat in a row starting at x. */
    private void addTransport(int x, int y, int size, int gap) {
        int step = size + gap;
        shuffleButton = addRenderableWidget(new IconButton(x, y, size, Icon.SHUFFLE,
                Component.translatable("glassify.button.shuffle"), service::toggleShuffle));
        previousButton = addRenderableWidget(new IconButton(x + step, y, size, Icon.PREVIOUS,
                Component.translatable("glassify.button.previous"), service::previous));
        playButton = addRenderableWidget(new IconButton(x + 2 * step, y, size, Icon.PLAY,
                Component.translatable("glassify.button.play"), service::togglePlay));
        nextButton = addRenderableWidget(new IconButton(x + 3 * step, y, size, Icon.NEXT,
                Component.translatable("glassify.button.next"), service::next));
        repeatButton = addRenderableWidget(new IconButton(x + 4 * step, y, size, Icon.REPEAT,
                Component.translatable("glassify.button.repeat"), service::cycleRepeat));
    }

    /** Lyrics, like, library and settings in the compact panel's top-right corner. */
    private void addCompactHeaderIcons() {
        int settingsX = left + panelWidth - PADDING - GEAR_SIZE;
        int libraryX = settingsX - GEAR_SIZE - BUTTON_GAP;
        likeIconX = libraryX - GEAR_SIZE - BUTTON_GAP;
        lyricsIconX = likeIconX - GEAR_SIZE - 4;
        lyricsButton = null;
        if (GlassifyConfig.get().showLyrics) {
            // The side panel's lyrics tab (or back to Up next).
            lyricsButton = addRenderableWidget(new IconButton(lyricsIconX, top + PADDING - 2, GEAR_SIZE, Icon.LYRICS,
                    Component.translatable("glassify.library.lyrics"), () -> {
                        sideLyricsTab = !sideShowsLyrics();
                        rebuildWidgets();
                    }));
            lyricsButton.setHighlighted(sideShowsLyrics());
        }
        likeButton = addRenderableWidget(new IconButton(likeIconX, top + PADDING - 2, GEAR_SIZE,
                Icon.HEART_OUTLINE, Component.translatable("glassify.button.like"), LikeController.INSTANCE::toggle).popOnPress());
        addRenderableWidget(new IconButton(libraryX, top + PADDING - 2, GEAR_SIZE,
                Icon.LIBRARY, Component.translatable("glassify.library.title"),
                () -> minecraft.gui.setScreen(new LibraryScreen(this))));
        addRenderableWidget(new IconButton(settingsX, top + PADDING - 2, GEAR_SIZE,
                Icon.SETTINGS, Component.translatable("glassify.settings.title"),
                () -> minecraft.gui.setScreen(new SettingsScreen(this))));
        addYandexButton();
    }

    /** The Yandex Music offer under the player. */
    private void addYandexButton() {
        yandexControlButton = addRenderableWidget(new GlassTextButton(left + (panelWidth - 230) / 2, top + panelHeight + 8,
                230, 20, Component.translatable("glassify.yandex.full_control"), button -> confirmYandexRestart()));
        yandexControlButton.setTooltip(Tooltip.create(Component.translatable("glassify.yandex.full_control.tooltip")));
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

    // ---- Drawing ----

    @Override
    protected void scaledBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // No vanilla blur or dimming: the glass panel itself blurs what's behind it.
        if (minecraft.level == null) {
            super.scaledBackground(graphics, mouseX, mouseY, partialTick);
        }
        animation.update(children());
        alpha = animation.alpha();
        animation.begin(graphics, left + totalWidth / 2f, top + panelHeight / 2f);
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
                        SIDE_TAB_HEIGHT, 1, true, alpha);
            }
        } else if (rightLyrics && rightUpNext) {
            // The segmented control's bubble glides to the picked tab.
            long now = System.nanoTime();
            float dt = pillFrame == 0 ? 0 : Math.min(0.1f, (now - pillFrame) / 1e9f);
            pillFrame = now;
            float target = rightX + (sideLyricsTab ? 0 : TAB_WIDTH + 4);
            pillX = Float.isNaN(pillX) ? target : Anim.approach(pillX, target, dt, 14);
            IslandRendering.glassButton(graphics, Math.round(pillX), top + CARD_PAD, TAB_WIDTH, TAB_HEIGHT, 1, true, alpha);
        }
        updateUpNext();
        animation.end(graphics);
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

    @Override
    protected void scaledRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        animation.begin(graphics, left + totalWidth / 2f, top + panelHeight / 2f);
        super.scaledRender(graphics, mouseX, mouseY, partialTick);
        if (compact) {
            extractCompactPlayer(graphics, mouseX, mouseY);
            extractSide(graphics, mouseX, mouseY);
        } else {
            extractCard(graphics, mouseX, mouseY);
            extractRight(graphics, mouseX, mouseY);
        }
        extractStatusLine(graphics);
        animation.end(graphics);
    }

    /** The card's left column: cover, the track centred under it, then the timeline (transport and volume are widgets). */
    private void extractCard(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        MediaState state = service.state();
        int coverX = infoX + (COLUMN_WIDTH - CARD_COVER) / 2;
        int coverY = top + CARD_PAD;
        drawCover(graphics, state, coverX, coverY, CARD_COVER);

        int textY = top + TITLE_TOP;
        if (state == null) {
            Component[] message = emptyMessage();
            UiFont.centered(graphics, font, message[0], infoX + COLUMN_WIDTH / 2, textY, fade(COLOR_WHITE));
            graphics.textWithWordWrap(font, message[1], infoX, textY + 14, COLUMN_WIDTH, fade(COLOR_GRAY), false);
            return;
        }
        String title = state.title() != null ? state.title() : Component.translatable("glassify.unknown_title").getString();
        cardTitle.draw(graphics, font, title, infoX, textY, COLUMN_WIDTH, fade(COLOR_WHITE));
        // Artists and the album share the second line.
        String artist = state.artist();
        String second = artist != null && state.album() != null && !state.album().isBlank()
                ? artist + " · " + state.album() : artist != null ? artist : state.album();
        cardArtist.draw(graphics, font, second, infoX, textY + 12, COLUMN_WIDTH, fade(CoverArt.INSTANCE.secondaryText()));
        timeline.draw(graphics, font, state, infoX, top + TIMELINE_TOP, COLUMN_WIDTH, mouseX, mouseY, alpha);
    }

    /** The card's right column: the divider, the heading (with one section) and the lyrics or Up next. */
    private void extractRight(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (!rightLyrics && !rightUpNext) {
            return;
        }
        int divider = rightX - COLUMN_GAP / 2;
        graphics.verticalLine(divider, top + CARD_PAD, top + panelHeight - CARD_PAD, fade(0x22FFFFFF));
        if (!(rightLyrics && rightUpNext)) {
            net.minecraft.network.chat.MutableComponent heading = Component.translatable(rightLyrics ? "glassify.library.lyrics" : "glassify.player.up_next");
            graphics.text(font, UiFont.bold(heading), rightX, top + CARD_PAD + 5, fade(COLOR_WHITE), false);
        }
        // The content slides up a little and fades in after switching tabs.
        float t = tabChange.value();
        float a = alpha * t;
        int contentTop = top + RIGHT_CONTENT_TOP;
        int contentHeight = top + panelHeight - CARD_PAD + 4 - contentTop;
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, Math.round((1 - t) * 8));
        if (rightShowsLyrics()) {
            // The lyrics keep their own 12 px inset: start it left of the column so the text lines up with it.
            lyricsPanel.draw(graphics, font, service.state(), rightX - 12, contentTop - 4, RIGHT_WIDTH + 12,
                    contentHeight + 4, mouseX, mouseY, a);
        } else {
            drawUpNextList(graphics, rightX, contentTop, RIGHT_WIDTH, contentHeight, a * Math.max(upNextAlpha, 0.001f));
        }
        graphics.pose().popMatrix();
    }

    /** Up next in the card: a cover with the title above the artists, like Apple Music's queue. */
    private void drawUpNextList(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float a) {
        List<LibraryProvider.Track> next = upNext.tracks(service.state());
        if (next.isEmpty()) {
            UiFont.centered(graphics, font, Component.translatable("glassify.player.up_next_empty"), x + width / 2,
                    y + height / 2 - 8, fade(0xB0FFFFFF));
            return;
        }
        int rows = Math.min(next.size(), height / ROW_HEIGHT);
        int textX = x + ROW_COVER + 8;
        int textWidth = x + width - textX;
        for (int i = 0; i < rows; i++) {
            LibraryProvider.Track track = next.get(i);
            int rowTop = y + i * ROW_HEIGHT;
            Identifier cover = track.coverUrl() != null ? RemoteImages.INSTANCE.get(track.coverUrl()) : null;
            if (cover != null) {
                IslandRendering.roundedTexture(graphics, cover, x, rowTop, ROW_COVER, Anim.withAlpha(0xFFFFFFFF, a));
            } else {
                IslandRendering.shape(graphics, IslandRendering.SOLID, x, rowTop, ROW_COVER, ROW_COVER,
                        Anim.withAlpha(0xFF2A2A2E, a));
            }
            graphics.text(font, GuiText.bold(font, track.title() != null ? track.title() : "?", textWidth), textX, rowTop + 2,
                    Anim.withAlpha(0xFFFFFFFF, a), false);
            if (track.artists() != null && !track.artists().isEmpty()) {
                graphics.text(font, GuiText.plain(font, track.artists(), textWidth), textX, rowTop + 13,
                        Anim.withAlpha(CoverArt.INSTANCE.secondaryText(), a), false);
            }
        }
    }

    private void drawCover(GuiGraphicsExtractor graphics, MediaState state, int x, int y, int size) {
        boolean hasCover = state != null
                && CoverArt.INSTANCE.drawRounded(graphics, service.thumbnail(), x, y, size, fade(0xFFFFFFFF));
        if (!hasCover) {
            IslandRendering.shape(graphics, IslandRendering.SOLID_ARTWORK, x, y, size, size, fade(COLOR_PLACEHOLDER));
            graphics.centeredText(font, "♪", x + size / 2, y + size / 2 - 4, fade(COLOR_DARK_GRAY));
        }
    }

    /** Top of the side panel's content: below the tabs when there are two. */
    private int sideContentTop() {
        return top + (sideLyrics && sideUpNext ? 6 + SIDE_TAB_HEIGHT + 4 : 8);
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

    /** The compact rows of Up next: cover, title in bold, artists after it. */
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

    /** The compact panel: cover on the left, the track lines beside it, then the timeline row. */
    private void extractCompactPlayer(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        MediaState state = service.state();
        drawCover(graphics, state, left + PADDING, top + PADDING, coverSize);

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
        timeline.draw(graphics, font, state, left + PADDING, timelineY(), panelWidth - 2 * PADDING, mouseX, mouseY, alpha);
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

    /** Only errors are shown, along the bottom of the player. */
    private void extractStatusLine(GuiGraphicsExtractor graphics) {
        MediaService.Status status = service.status();
        if (status == null) {
            return;
        }
        int lineWidth = compact ? panelWidth - 2 * PADDING : COLUMN_WIDTH;
        int x = compact ? left + PADDING : infoX;
        String line = GuiText.plain(font, status.text().getString(), lineWidth);
        graphics.text(font, line, x, top + panelHeight - 11, fade(COLOR_ERROR), false);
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

    /** Whether the lyrics are on screen (the card's right column, or the compact side panel's tab). */
    private boolean lyricsVisible() {
        return compact ? sideShowsLyrics() : rightShowsLyrics();
    }

    private int timelineY() {
        return top + PADDING + coverSize + 6;
    }
}
