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
    /** The animation's alpha for this frame. */
    private float alpha = 1;

    public PlayerScreen() {
        super(Component.translatable("glassify.screen.title"));
    }

    @Override
    protected void scaledInit() {
        font = UiFont.get();
        lyricsShown = GlassifyConfig.get().showLyrics && GlassifyConfig.get().lyricsPanel
                && width >= PANEL_WIDTH + LYRICS_GAP + LyricsPanel.WIDTH + 16;
        int total = PANEL_WIDTH + (lyricsShown ? LYRICS_GAP + LyricsPanel.WIDTH : 0);
        left = (width - total) / 2;
        lyricsX = left + PANEL_WIDTH + LYRICS_GAP;
        top = (height - PANEL_HEIGHT) / 2;
        infoX = left + PADDING + COVER_SIZE + PADDING;
        infoWidth = left + PANEL_WIDTH - PADDING - infoX;

        int rowWidth = 5 * BUTTON_SIZE + 4 * BUTTON_GAP;
        int x = infoX + (infoWidth - rowWidth) / 2;
        int y = top + PADDING + COVER_SIZE - BUTTON_SIZE;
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

        MediaState state = service.state();
        int sliderX = left + PADDING + GlassSlider.ICON_SPACE;
        int sliderWidth = PANEL_WIDTH - 2 * PADDING - GlassSlider.ICON_SPACE - GlassSlider.VALUE_SPACE;
        volumeSlider = addRenderableWidget(new GlassSlider(sliderX, top + PADDING + COVER_SIZE + 12, sliderWidth, 16,
                Icon.VOLUME, null, state != null && state.hasVolume() ? state.volume() / 100.0 : 1.0,
                v -> Math.round(v * 100) + "%", v -> service.setVolume((int) Math.round(v * 100))));
        // The heart saves the playing track to Spotify's liked songs (when logged in to the Spotify library).
        // Shows or hides the lyrics panel on the right.
        int settingsX = left + PANEL_WIDTH - PADDING - GEAR_SIZE;
        int libraryX = settingsX - GEAR_SIZE - BUTTON_GAP;
        likeIconX = libraryX - GEAR_SIZE - BUTTON_GAP;
        lyricsIconX = likeIconX - GEAR_SIZE - 4;
        if (GlassifyConfig.get().showLyrics) {
            lyricsButton = addRenderableWidget(new IconButton(lyricsIconX,
                    top + PADDING - 2, GEAR_SIZE, Icon.LYRICS, Component.translatable("glassify.library.lyrics"), () -> {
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
            lyricsButton.setHighlighted(lyricsShown);
        }
        yandexControlButton = addRenderableWidget(new GlassTextButton(left + (PANEL_WIDTH - 230) / 2, top + PANEL_HEIGHT + 8,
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
        updateWidgets();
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

    private void beginTransform(GuiGraphicsExtractor graphics) {
        float total = PANEL_WIDTH + (lyricsShown ? LYRICS_GAP + LyricsPanel.WIDTH : 0);
        animation.begin(graphics, left + total / 2f, top + PANEL_HEIGHT / 2f);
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
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, PANEL_RADIUS, alpha);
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
        List<LibraryProvider.Track> next = upNext.tracks(service.state());
        long now = System.nanoTime();
        float dt = upNextFrame == 0 ? 0 : Math.min(0.1f, (now - upNextFrame) / 1e9f);
        upNextFrame = now;
        if (!next.isEmpty()) {
            upNextCount = next.size();
        }
        upNextAlpha = Anim.approach(upNextAlpha, next.isEmpty() ? 0 : 1, dt, 10);
        if (upNextAlpha > 0.01f && upNextCount > 0) {
            IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, upNextTop(), PANEL_WIDTH, upNextHeight(),
                    PANEL_RADIUS, alpha * upNextAlpha);
        }
        endTransform(graphics);
    }

    private int upNextTop() {
        return top + PANEL_HEIGHT + UP_NEXT_GAP;
    }

    private int upNextHeight() {
        return UP_NEXT_HEADER + upNextCount * UP_NEXT_ROW + 4;
    }

    /** "Up next" and the following tracks: cover, title in bold, artists after it. */
    private void extractUpNext(GuiGraphicsExtractor graphics) {
        float a = alpha * upNextAlpha;
        List<LibraryProvider.Track> next = upNext.tracks(service.state());
        if (a < 0.02f || next.isEmpty()) {
            return;
        }
        int panelTop = upNextTop();
        int x = left + PADDING;
        graphics.text(font, UiFont.bold(Component.translatable("glassify.player.up_next")), x, panelTop + 8,
                Anim.withAlpha(0xFFFFFFFF, a), false);
        int textX = x + UP_NEXT_COVER + 8;
        int textWidth = left + PANEL_WIDTH - PADDING - textX;
        for (int i = 0; i < next.size(); i++) {
            LibraryProvider.Track track = next.get(i);
            int rowTop = panelTop + UP_NEXT_HEADER + i * UP_NEXT_ROW;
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
        if (lyricsShown) {
            lyricsPanel.draw(graphics, font, service.state(), lyricsX, top, LyricsPanel.WIDTH, PANEL_HEIGHT, mouseX, mouseY,
                    lyricsAlpha());
        }
        extractStatusLine(graphics);
        extractUpNext(graphics);
        endTransform(graphics);
    }

    private void extractPlayer(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        MediaState state = service.state();
        int coverX = left + PADDING;
        int coverY = top + PADDING;

        boolean hasCover = state != null
                && CoverArt.INSTANCE.drawRounded(graphics, service.thumbnail(), coverX, coverY, COVER_SIZE, fade(0xFFFFFFFF));
        if (!hasCover) {
            graphics.fill(coverX, coverY, coverX + COVER_SIZE, coverY + COVER_SIZE, fade(COLOR_PLACEHOLDER));
            graphics.centeredText(font, "♪", coverX + COVER_SIZE / 2, coverY + COVER_SIZE / 2 - 4, fade(COLOR_DARK_GRAY));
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
        timeline.draw(graphics, font, state, infoX, timelineY(), infoWidth, mouseX, mouseY, alpha);
    }

    /** Only errors are shown; there is no "connected" line any more. */
    private void extractStatusLine(GuiGraphicsExtractor graphics) {
        MediaService.Status status = service.status();
        if (status == null) {
            return;
        }
        String line = GuiText.plain(font, status.text().getString(), PANEL_WIDTH - 2 * PADDING);
        graphics.text(font, line, left + PADDING, top + PANEL_HEIGHT - 12, fade(COLOR_ERROR), false);
    }

    @Override
    protected boolean scaledMouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && timeline.mousePressed(event.x(), event.y())) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && lyricsShown && lyricsPanel.click(event.x(), event.y(), service.state())) {
            return true;
        }
        return super.scaledMouseClicked(event, doubleClick);
    }

    @Override
    protected boolean scaledMouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        return lyricsShown && lyricsPanel.scrolled(mouseX, mouseY, vertical)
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

    private int timelineY() {
        return top + PADDING + 48;
    }

}
