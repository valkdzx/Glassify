package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.lyrics.Lyrics;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/** The player opened with /player: glass panel with cover, track info, timeline, controls and volume. */
public class PlayerScreen extends Screen {
    private static final int PANEL_WIDTH = 320;
    private static final int PANEL_HEIGHT = 156;
    private static final int COVER_SIZE = 96;
    private static final int PADDING = 10;
    private static final int BUTTON_SIZE = 20;
    private static final int BUTTON_GAP = 4;
    private static final int PANEL_RADIUS = 14;
    private static final int GEAR_SIZE = 16;
    private static final long OPEN_MS = 420;
    private static final long CLOSE_MS = 160;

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
    private int lyricIndex = -2;
    private String previousLyric = "";
    private long lyricChangedAt;

    private IconButton shuffleButton;
    private IconButton previousButton;
    private IconButton playButton;
    private IconButton nextButton;
    private IconButton repeatButton;
    private GlassSlider volumeSlider;
    private IconButton likeButton;
    /** Spotify track behind the current Windows media track, for the heart; looked up when the track changes. */
    private volatile LibraryProvider.Track likeTrack;
    private volatile boolean liked;
    private String likeKey;

    private long openedAt;
    private long closingAt = -1;
    private boolean closed;
    /** Current animation values, updated once per frame. */
    private float alpha = 1;
    private float panelScale = 1;

    public PlayerScreen() {
        super(Component.translatable("glassify.screen.title"));
    }

    @Override
    protected void init() {
        left = (width - PANEL_WIDTH) / 2;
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
        likeButton = addRenderableWidget(new IconButton(left + PANEL_WIDTH - PADDING - 3 * GEAR_SIZE - 8, top + PADDING - 2, GEAR_SIZE,
                Icon.HEART_OUTLINE, Component.translatable("glassify.button.like"), this::toggleLike));
        // The list icon opens the library, the gear all settings.
        addRenderableWidget(new IconButton(left + PANEL_WIDTH - PADDING - 2 * GEAR_SIZE - 4, top + PADDING - 2, GEAR_SIZE,
                Icon.LIBRARY, Component.translatable("glassify.library.title"),
                () -> minecraft.gui.setScreen(new LibraryScreen(this))));
        addRenderableWidget(new IconButton(left + PANEL_WIDTH - PADDING - GEAR_SIZE, top + PADDING - 2, GEAR_SIZE,
                Icon.SETTINGS, Component.translatable("glassify.settings.title"),
                () -> minecraft.gui.setScreen(new SettingsScreen(this))));
        updateWidgets();
    }

    @Override
    public void added() {
        super.added();
        openedAt = System.currentTimeMillis();
        service.startWatching();
    }

    @Override
    public void removed() {
        service.stopWatching();
        super.removed();
    }

    /** Esc and the close key play a short fade-out first; the screen is removed when it ends. */
    @Override
    public void onClose() {
        if (closingAt < 0) {
            closingAt = System.currentTimeMillis();
        }
    }

    /** iOS-like: open with a small springy zoom and fade in, close with a quick shrink and fade out. */
    private void updateAnimation() {
        long now = System.currentTimeMillis();
        if (closingAt >= 0) {
            float t = Math.min(1, (now - closingAt) / (float) CLOSE_MS);
            float eased = t * t * t;
            panelScale = 1 - 0.06f * eased;
            alpha = 1 - eased;
            if (t >= 1 && !closed) {
                closed = true;
                super.onClose();
            }
        } else {
            float t = Math.min(1, (now - openedAt) / (float) OPEN_MS);
            panelScale = 0.88f + 0.12f * Anim.easeOutBack(t);
            float fadeT = Math.min(1, t * 1.6f);
            alpha = 1 - (1 - fadeT) * (1 - fadeT) * (1 - fadeT);
        }
        for (var child : children()) {
            if (child instanceof AbstractWidget widget) {
                widget.setAlpha(alpha);
            }
        }
    }

    /** Scales everything drawn until {@link #endTransform} around the panel centre. */
    private void beginTransform(GuiGraphicsExtractor graphics) {
        float centerX = left + PANEL_WIDTH / 2f;
        float centerY = top + PANEL_HEIGHT / 2f;
        graphics.pose().pushMatrix();
        graphics.pose().translate(centerX, centerY);
        graphics.pose().scale(panelScale, panelScale);
        graphics.pose().translate(-centerX, -centerY);
    }

    private static void endTransform(GuiGraphicsExtractor graphics) {
        graphics.pose().popMatrix();
    }

    private int fade(int color) {
        int a = Math.round((color >>> 24) * Math.max(0, Math.min(1, alpha)));
        return a << 24 | color & 0xFFFFFF;
    }

    @Override
    public void tick() {
        updateWidgets();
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

        updateLike(state);
        volumeSlider.active = has && state.hasVolume();
        if (has && state.hasVolume() && !volumeSlider.isDragging()) {
            volumeSlider.sync(state.volume() / 100.0);
        }
    }

    private boolean likeAvailable() {
        return SpotifyLibrary.get().isLoggedIn() && "spotify".equals(GlassifyConfig.get().sourceApp);
    }

    private void updateLike(MediaState state) {
        likeButton.visible = likeAvailable();
        likeButton.active = likeTrack != null;
        likeButton.setIcon(liked ? Icon.HEART : Icon.HEART_OUTLINE);
        likeButton.setHighlighted(liked);
        String key = state != null ? state.key() : null;
        if (!likeButton.visible || java.util.Objects.equals(key, likeKey)) {
            return;
        }
        likeKey = key;
        likeTrack = null;
        liked = false;
        if (key == null) {
            return;
        }
        SpotifyLibrary spotify = SpotifyLibrary.get();
        spotify.currentTrack().thenCompose(track -> {
            if (track == null) {
                return java.util.concurrent.CompletableFuture.completedFuture(false);
            }
            likeTrack = track;
            return spotify.isLiked(track);
        }).whenComplete((isLiked, failure) -> {
            if (failure == null && isLiked != null) {
                liked = isLiked;
            }
        });
    }

    private void toggleLike() {
        LibraryProvider.Track track = likeTrack;
        if (track == null) {
            return;
        }
        boolean target = !liked;
        liked = target;
        SpotifyLibrary.get().setLiked(track, target).whenComplete((ignored, failure) -> {
            if (failure != null) {
                liked = !target;
            }
        });
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // No vanilla blur or dimming: the glass panel itself blurs what's behind it.
        if (minecraft.level == null) {
            super.extractBackground(graphics, mouseX, mouseY, partialTick);
        }
        updateAnimation();
        beginTransform(graphics);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, PANEL_RADIUS, alpha);
        // The album's colors seep through the glass, like Apple Music.
        Identifier cover = service.state() != null && GlassifyConfig.get().coverBackground
                ? CoverArt.INSTANCE.current(service.thumbnail()) : null;
        if (cover != null) {
            IslandRendering.coverBackground(graphics, cover, left, top, PANEL_WIDTH, PANEL_HEIGHT, 0.55f * alpha);
        }
        endTransform(graphics);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        beginTransform(graphics);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        extractPlayer(graphics, mouseX, mouseY);
        extractStatusLine(graphics);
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
        // The first two lines stop short of the settings gear in the corner.
        int besideGear = infoWidth - 3 * GEAR_SIZE - 12;
        graphics.text(font, GuiText.bold(font, title, besideGear), infoX, textY, fade(COLOR_WHITE), false);
        if (state.artist() != null) {
            graphics.text(font, GuiText.plain(font, state.artist(), besideGear), infoX, textY + 12, fade(CoverArt.INSTANCE.secondaryText()), false);
        }
        if (state.album() != null) {
            graphics.text(font, GuiText.plain(font, state.album(), infoWidth), infoX, textY + 24, fade(CoverArt.INSTANCE.secondaryText() & 0xFFFFFF | 0xB0000000), false);
        }

        extractTimeline(graphics, state, mouseX, mouseY);
        if (GlassifyConfig.get().showLyrics) {
            extractLyrics(graphics, state);
        }
    }

    /** The current synced lyric line, crossfading when it changes. */
    private void extractLyrics(GuiGraphicsExtractor graphics, MediaState state) {
        List<Lyrics.Line> lines = Lyrics.get().lines(state.title(), state.artist(), state.durationMs());
        if (lines == null || lines.isEmpty()) {
            return;
        }
        int index = Lyrics.indexAt(lines, state.currentProgress());
        if (index != lyricIndex) {
            previousLyric = lyricIndex >= 0 && lyricIndex < lines.size() ? lines.get(lyricIndex).text() : "";
            lyricIndex = index;
            lyricChangedAt = System.currentTimeMillis();
        }
        String current = index >= 0 ? lines.get(index).text() : "";
        float t = Math.min(1, (System.currentTimeMillis() - lyricChangedAt) / 250f);
        int y = timelineY() + 14;
        int centerX = infoX + infoWidth / 2;
        if (t < 1 && !previousLyric.isEmpty()) {
            Component old = Component.literal(GuiText.plain(font, previousLyric, infoWidth));
            graphics.centeredText(font, old, centerX, Math.round(y - 4 * t), fade(Anim.withAlpha(0xFFFFFFFF, 1 - t)));
        }
        if (!current.isEmpty()) {
            Component line = Component.literal(GuiText.plain(font, current, infoWidth));
            graphics.centeredText(font, line, centerX, Math.round(y + 4 * (1 - t)), fade(Anim.withAlpha(0xFFFFFFFF, t)));
        }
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
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && timeline.mousePressed(event.x(), event.y())) {
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return timeline.mouseDragged(event.x()) || super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return timeline.mouseReleased() || super.mouseReleased(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int timelineY() {
        return top + PADDING + 48;
    }

}
