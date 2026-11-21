package dev.valkdz.glassify.client.hud;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.GuiText;
import static dev.valkdz.glassify.client.util.Anim.*;
import dev.valkdz.glassify.client.gui.CoverArt;
import dev.valkdz.glassify.client.gui.HoverAnimation;
import dev.valkdz.glassify.client.gui.IconSwap;
import dev.valkdz.glassify.client.gui.Timeline;
import dev.valkdz.glassify.client.gui.Icon;
import dev.valkdz.glassify.client.gui.LyricLine;
import dev.valkdz.glassify.client.gui.TrackLine;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * iOS Dynamic Island style now-playing pill. Normally it only shows the cover and the visualizer;
 * while the expand key (Alt) is held it grows into a glass version of the iOS media player: cover, title and
 * album, the timeline with elapsed / remaining time, and big previous / play / next buttons.
 * Shapes are drawn by the island shader; text and icons use the regular GUI rendering.
 */
public final class DynamicIsland implements HudElement {
    private static final int COMPACT_WIDTH = 44;
    /** Compact width with only the equalizer (cover turned off in the settings). */
    private static final int COMPACT_WIDTH_BARS_ONLY = 30;
    /** Where the vanilla boss bars start (their name text), see {@link #reservedTop()}. */
    private static final float BOSS_BARS_TOP = 3;
    private static final int COMPACT_HEIGHT = 18;
    private static final int EXPANDED_WIDTH = 240;
    private static final int EXPANDED_HEIGHT = 96;
    /** Corner radius once expanded; the compact island is a pill because this exceeds half its height. */
    private static final float EXPANDED_CORNER = 22;

    // Layout, in GUI pixels from the island's top-left. Compact values morph into the expanded ones.
    private static final float COMPACT_PADDING = 4;
    private static final float EXPANDED_PADDING = 12;
    private static final float COMPACT_COVER = 12;
    private static final float EXPANDED_COVER = 30;
    private static final float EXPANDED_COVER_TOP = 11;
    private static final float TEXT_GAP = 9;
    private static final float TIMELINE_TOP = 52;
    private static final float CONTROLS_CENTER = 77;
    /** With lyrics the expanded island grows by one line below the controls. */
    private static final float LYRICS_HEIGHT = 14;
    private static final float LYRICS_TOP = 94;
    private static final float COMPACT_BARS_INSET = 6;
    private static final float EXPANDED_BARS_INSET = 14;
    private static final float COMPACT_BAR_WIDTH = 2;
    private static final float EXPANDED_BAR_WIDTH = 2.5f;
    private static final float COMPACT_BAR_GAP = 1;
    private static final float EXPANDED_BAR_GAP = 1.5f;
    private static final float COMPACT_BAR_HEIGHT = 10;
    private static final float EXPANDED_BAR_HEIGHT = 14;

    private static final int COMPACT_BARS = 5;
    private static final int EXPANDED_BARS = 6;
    // Fallback animation when only the overall level is known (no spectrum capture).
    private static final float[] BAR_SPEED = {7.1f, 9.3f, 5.7f, 8.2f, 6.4f};
    private static final float[] BAR_WEIGHT = {0.75f, 1.0f, 0.9f, 0.65f, 0.8f};

    private static final int BUTTON_SIZE = 24;
    private static final float BUTTON_SPACING = 40;

    /** A clickable control of the expanded island, in GUI coordinates. */
    public record Control(float x, float y, float size, Runnable action) {
        boolean contains(double px, double py) {
            return px >= x && px < x + size && py >= y && py < y + size;
        }
    }

    /** How far boss bars move down so they sit below the island (read by BossHealthOverlayMixin). */
    private static float reservedTop;

    private static final float HOVER_MARGIN = 3;
    private static final long COLLAPSE_DELAY_MS = 250;

    private final List<Control> controls = new ArrayList<>();
    /** When the volume was last changed by scrolling (the percent popup shows for a moment after). */
    private long volumeShownAt;
    private static final long VOLUME_POPUP_MS = 1200;
    private static final int VOLUME_POPUP_WIDTH = 50;
    private static final int VOLUME_POPUP_HEIGHT = 14;
    /** An inventory or the chat the island is drawn over, with the mouse position it reported. */
    private Screen host;
    private double hostMouseX = -1;
    private double hostMouseY = -1;
    private boolean hoverExpanded;
    private long leftAt = -1;
    /** Last drawn bounds, for hover tests in the next frame. */
    private float lastX;
    private float lastY;
    private float lastWidth;
    private float lastHeight;
    private final Timeline timeline = new Timeline();
    private boolean timelineVisible;
    private final LyricLine lyric = new LyricLine();
    private final TrackLine titleLine = new TrackLine(true);
    private final TrackLine artistLine = new TrackLine(false);
    private final IconSwap playIcon = new IconSwap(Icon.PLAY);
    private final HoverAnimation[] controlHover = {new HoverAnimation(), new HoverAnimation(), new HoverAnimation()};

    private final float[] bars = new float[EXPANDED_BARS];
    private float width = COMPACT_WIDTH * 0.6f;
    private float height = COMPACT_HEIGHT;
    private float visibility;
    private MediaState shown;
    private long lastPlayingAt;
    private long lastFrame;

    /** How much bigger the island is drawn than its layout (the size setting); its mouse input is scaled back. */
    public static float scale() {
        return Math.clamp(GlassifyConfig.get().islandScale, 0.5f, 2f);
    }

    /** The island's area in GUI pixels (left, top, right, bottom + a small gap) while shown at the top, or null. */
    private static volatile float[] topArea;
    /** Whether the top area overlaps the centered player list. */
    private static volatile boolean centeredAtTop;

    /** Where the vanilla player list (Tab) starts. */
    private static final float TAB_LIST_TOP = 10;

    /** GUI pixels the player list moves down so it starts below the island at the top centre (0 elsewhere). */
    public static float tabListShift() {
        float[] area = topArea;
        return area != null && centeredAtTop ? Math.max(0, area[3] - TAB_LIST_TOP) : 0;
    }

    /** Where the island is at the top of the screen, for other overlays (Jade) to move out of its way; or null. */
    public static float[] topArea() {
        return topArea;
    }

    /** GUI pixels the boss bars shift down while the island is shown at the top centre (it follows the expansion). */
    public static float reservedTop() {
        return reservedTop;
    }

    private double mouseX() {
        return (IslandControl.active() ? IslandControl.guiX() : host != null ? hostMouseX : -1) / scale();
    }

    private double mouseY() {
        return (IslandControl.active() ? IslandControl.guiY() : host != null ? hostMouseY : -1) / scale();
    }

    /**
     * Draws the island over an inventory or the chat (instead of under it in the HUD). There the mouse is free,
     * so hovering the island expands it and leaving collapses it again; clicks reach it through {@link #hostClick}.
     */
    public void drawOver(Screen over, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        host = over;
        hostMouseX = mouseX;
        hostMouseY = mouseY;
        long now = System.currentTimeMillis();
        boolean inside = mouseX() >= lastX - HOVER_MARGIN && mouseX() < lastX + lastWidth + HOVER_MARGIN
                && mouseY() >= lastY - HOVER_MARGIN && mouseY() < lastY + lastHeight + HOVER_MARGIN;
        if (inside && visibility > 0.5f && GlassifyConfig.get().islandHoverExpand && GlassifyConfig.get().hudEnabled) {
            hoverExpanded = true;
            leftAt = -1;
        } else if (hoverExpanded && !timeline.isDragging()) {
            // A short grace period, so brushing past the edge doesn't snap it shut.
            if (leftAt < 0) {
                leftAt = now;
            } else if (now - leftAt > COLLAPSE_DELAY_MS) {
                hoverExpanded = false;
            }
        }
        draw(graphics);
    }

    /** The inventory / chat closed. */
    public void hostRemoved(Screen over) {
        if (host == over) {
            timeline.mouseReleased();
            host = null;
            hoverExpanded = false;
        }
    }

    /** Clicks in the inventory / chat; true when they hit the expanded island (and must not reach the screen). */
    public boolean hostClick(double mouseX, double mouseY) {
        return hoverExpanded && click(mouseX, mouseY);
    }

    /** Timeline drags in the inventory / chat. */
    public boolean hostDrag(double mouseX) {
        return host != null && drag(mouseX);
    }

    public boolean hostRelease() {
        return host != null && release();
    }

    /** Scrolling over the island in the inventory / chat changes the volume; true when it was over the island. */
    public boolean hostScroll(double mouseX, double mouseY, double amount) {
        return host != null && scroll(mouseX, mouseY, amount);
    }

    /** Scrolling over the shown island changes the player's volume in 5% steps, with a short percent popup. */
    boolean scroll(double guiX, double guiY, double amount) {
        double mouseX = guiX / scale();
        double mouseY = guiY / scale();
        boolean inside = mouseX >= lastX - HOVER_MARGIN && mouseX < lastX + lastWidth + HOVER_MARGIN
                && mouseY >= lastY - HOVER_MARGIN && mouseY < lastY + lastHeight + HOVER_MARGIN;
        MediaState state = MediaService.get().state();
        if (!inside || visibility < 0.5f || amount == 0 || state == null || !state.hasVolume()) {
            return false;
        }
        int volume = Math.clamp(Math.round(state.volume() / 5f) * 5 + (amount > 0 ? 5 : -5), 0, 100);
        MediaService.get().setVolume(volume);
        volumeShownAt = System.currentTimeMillis();
        return true;
    }

    /** The volume keys: changes the player's volume by {@code delta} percent and shows the island's volume popup. */
    public void nudgeVolume(int delta) {
        MediaState state = MediaService.get().state();
        if (state == null || !state.hasVolume() || delta == 0) {
            return;
        }
        MediaService.get().setVolume(Math.clamp(state.volume() + delta, 0, 100));
        volumeShownAt = System.currentTimeMillis();
    }

    /** Clicks while held open ({@link IslandControl}); returns true when a control or the timeline was hit. */
    public boolean click(double guiX, double guiY) {
        double mouseX = guiX / scale();
        double mouseY = guiY / scale();
        if (timelineVisible && timeline.mousePressed(mouseX, mouseY)) {
            return true;
        }
        for (Control control : controls) {
            if (control.contains(mouseX, mouseY)) {
                control.action().run();
                return true;
            }
        }
        return false;
    }

    boolean drag(double mouseX) {
        return timeline.mouseDragged(mouseX / scale());
    }

    /** Ends a timeline drag (also when Alt is let go mid-drag) and seeks. */
    boolean release() {
        return timeline.mouseReleased();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        // Over an inventory or the chat the island is drawn by drawOver, on top of the screen.
        if (host != null && Minecraft.getInstance().gui.screen() == host) {
            return;
        }
        draw(graphics);
    }

    private void draw(GuiGraphicsExtractor graphics) {
        MediaService service = MediaService.get();
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        controls.clear();
        timelineVisible = false;

        // A hidden island (toggled off) still opens while the expand key is held.
        boolean hidden = !GlassifyConfig.get().hudEnabled;
        MediaState state = service.state();
        if (state != null && state.playing()) {
            lastPlayingAt = now;
        }
        boolean overScreen = host != null && Minecraft.getInstance().gui.screen() == host;
        boolean expanded = state != null && (IslandControl.active() || !hidden && overScreen && hoverExpanded);
        // In an inventory or the chat it stays visible (also paused), so it can be hovered.
        int linger = GlassifyConfig.get().islandLingerSeconds;
        boolean recent = linger >= GlassifyConfig.ISLAND_ALWAYS || now - lastPlayingAt < linger * 1000L;
        boolean show = state != null && (expanded || !hidden && (overScreen || recent));
        if (state != null) {
            // Keep drawing the last track while fading out.
            shown = state;
        }

        visibility = approach(visibility, show ? 1 : 0, dt, 10);
        GlassifyConfig config = GlassifyConfig.get();
        float[] spectrum = service.spectrum();
        IslandPosition position = IslandPosition.current();
        boolean withCover = config.islandCover;
        float k = scale();
        boolean centeredTop = config.islandFreePlace
                ? config.islandFreeY < 0.08f && Math.abs(config.islandFreeX - 0.5f) < 0.1f
                : position == IslandPosition.TOP;
        reservedTop = config.bossBarShift && centeredTop && shown != null
                ? Math.max(0, config.islandOffset + height * k + 2 - BOSS_BARS_TOP) * visibility : 0;
        if (visibility < 0.02f || shown == null) {
            topArea = null;
            centeredAtTop = false;
            // Start small again so the island grows in next time.
            width = COMPACT_WIDTH * 0.6f;
            height = COMPACT_HEIGHT;
            return;
        }
        int compactWidth = withCover ? COMPACT_WIDTH : COMPACT_WIDTH_BARS_ONLY;
        width = approach(width, expanded ? EXPANDED_WIDTH : compactWidth, dt, 11);
        boolean lyrics = expanded && GlassifyConfig.get().showLyrics && GlassifyConfig.get().islandLyrics
                && LyricLine.available(shown);
        height = approach(height, expanded ? EXPANDED_HEIGHT + (lyrics ? LYRICS_HEIGHT : 0) : COMPACT_HEIGHT, dt, 11);

        float e = clamp01((height - COMPACT_HEIGHT) / (EXPANDED_HEIGHT - COMPACT_HEIGHT));
        // Anchored to its edge or corner, so it grows away from it when expanded.
        // Everything below is laid out in island units (GUI pixels / k); the offset stays in GUI pixels.
        graphics.pose().pushMatrix();
        graphics.pose().scale(k, k);
        int screenWidth = Math.round(graphics.guiWidth() / k);
        int screenHeight = Math.round(graphics.guiHeight() / k);
        float margin = config.islandOffset / k;
        float x = config.islandFreePlace
                ? margin + clamp01(config.islandFreeX) * Math.max(0, screenWidth - width - 2 * margin)
                : position.x(screenWidth, width, margin);
        float y = config.islandFreePlace
                ? margin + clamp01(config.islandFreeY) * Math.max(0, screenHeight - height - 2 * margin)
                : position.y(screenHeight, height, margin);
        lastX = x;
        lastY = y;
        lastWidth = width;
        lastHeight = height;
        boolean nearTop = config.islandFreePlace ? config.islandFreeY < 0.08f : position.top();
        centeredAtTop = centeredTop && nearTop;
        topArea = nearTop && visibility > 0.05f ? new float[]{x * k, y * k, (x + width) * k, (y + height) * k + 4} : null;
        // Physical pixels per island unit.
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale() * k;
        int accent = CoverArt.INSTANCE.accent();
        Font font = UiFont.get();

        // Compact: cover and bars centred vertically. Expanded (iOS media player): cover top-left,
        // bars top-right, then the timeline row and the big transport buttons.
        float coverSize = lerp(withCover ? COMPACT_COVER : 0, EXPANDED_COVER, e);
        float coverX = x + lerp(COMPACT_PADDING, EXPANDED_PADDING, e);
        float coverY = lerp(y + (COMPACT_HEIGHT - COMPACT_COVER) / 2f, y + EXPANDED_COVER_TOP, e);
        int barCount = e > 0.5f ? EXPANDED_BARS : COMPACT_BARS;
        float barWidth = lerp(COMPACT_BAR_WIDTH, EXPANDED_BAR_WIDTH, e);
        float barGap = lerp(COMPACT_BAR_GAP, EXPANDED_BAR_GAP, e);
        float barsWidth = barCount * barWidth + (barCount - 1) * barGap;
        float expandedBarsX = x + width - EXPANDED_BARS_INSET - barsWidth;
        // Without a cover the compact bars are centred in the pill.
        float compactBarsX = withCover ? x + width - COMPACT_BARS_INSET - barsWidth : x + (width - barsWidth) / 2f;
        float barsX = lerp(compactBarsX, expandedBarsX, e);
        float barsCenterY = lerp(y + COMPACT_HEIGHT / 2f, y + EXPANDED_COVER_TOP + EXPANDED_COVER / 2f, e);
        updateBars(spectrum, service.peak(), shown.playing(), barCount, dt, now);

        float detailAlpha = visibility * clamp01((e - 0.55f) / 0.45f);
        float controlsAlpha = visibility * clamp01((e - 0.65f) / 0.35f);
        float textX = coverX + coverSize + TEXT_GAP;
        float textRight = barsX - 10;
        float timelineY = y + TIMELINE_TOP;
        List<Control> layout = controlsAlpha > 0.05f ? layoutControls(x + width / 2f, y + CONTROLS_CENTER, service) : List.of();

        // Shapes are drawn in physical pixels so the animation moves smoothly instead of in GUI-pixel steps.
        graphics.pose().pushMatrix();
        graphics.pose().scale(1 / scale, 1 / scale);
        int px = Math.round(x * scale);
        int py = Math.round(y * scale);
        int pw = Math.round(width * scale);
        int ph = Math.round(height * scale);
        IslandRendering.glass(graphics, IslandRendering.Glass.ISLAND, px, py, pw, ph, EXPANDED_CORNER * scale,
                visibility, Math.round(scale));
        drawCompactProgress(graphics, shown, px, py, pw, ph, scale, accent, visibility * (1 - e));
        drawBars(graphics, barCount, barsX * scale, barsCenterY * scale, barWidth * scale, barGap * scale,
                lerp(COMPACT_BAR_HEIGHT, EXPANDED_BAR_HEIGHT, e) * scale, withAlpha(accent, visibility));

        int coverPx = Math.round(coverSize * scale);
        int coverLeft = Math.round(coverX * scale);
        int coverTop = Math.round(coverY * scale);
        if (coverPx > 1 && !CoverArt.INSTANCE.drawRounded(graphics, service.thumbnail(), coverLeft, coverTop, coverPx,
                withAlpha(0xFFFFFFFF, visibility))) {
            IslandRendering.shape(graphics, IslandRendering.SOLID, coverLeft, coverTop, coverPx, coverPx, withAlpha(0xFF2A2A2E, visibility));
        }

        for (int i = 0; i < layout.size(); i++) {
            Control control = layout.get(i);
            // Like iOS the transport buttons have no background; a soft glass bubble fades in on hover.
            float hover = controlHover[i].update(control.contains(mouseX(), mouseY()));
            IslandRendering.hoverBubble(graphics, Math.round(control.x() * scale), Math.round(control.y() * scale),
                    Math.round(control.size() * scale), Math.round(control.size() * scale), hover, controlsAlpha);
        }
        graphics.pose().popMatrix();

        if (detailAlpha > 0.05f) {
            extractTitle(graphics, font, Math.round(textX), Math.round(coverY + 4), Math.round(textRight), detailAlpha);
            // Same draggable timeline as /glassify; it only takes input while held open (Alt).
            timeline.draw(graphics, font, shown, Math.round(x + EXPANDED_PADDING), Math.round(timelineY),
                    Math.round(width - 2 * EXPANDED_PADDING),
                    (int) mouseX(), (int) mouseY(), detailAlpha);
            timelineVisible = detailAlpha > 0.9f;
        }
        float lyricsAlpha = detailAlpha * clamp01((height - EXPANDED_HEIGHT) / LYRICS_HEIGHT);
        if (lyricsAlpha > 0.05f) {
            lyric.draw(graphics, font, shown, Math.round(x + width / 2f), Math.round(y + LYRICS_TOP),
                    Math.round(width - 2 * EXPANDED_PADDING), lyricsAlpha);
        }
        if (controlsAlpha > 0.05f) {
            extractIcons(graphics, layout, controlsAlpha);
            controls.addAll(layout);
        }
        drawVolumePopup(graphics, font, x, y, config.islandFreePlace ? config.islandFreeY < 0.5f : position.top(), now);
        graphics.pose().popMatrix();
    }

    /** Thin accent line on the compact pill; the expanded island already has its own elapsed-time timeline. */
    private static void drawCompactProgress(GuiGraphicsExtractor graphics, MediaState state, int x, int y,
                                            int width, int height, float scale, int accent, float alpha) {
        if (!GlassifyConfig.get().islandProgress || state == null || !state.hasTimeline() || alpha <= 0.01f) {
            return;
        }
        int inset = Math.round(6 * scale);
        int left = x + inset;
        int trackWidth = Math.max(0, width - 2 * inset);
        int thickness = Math.max(1, Math.round(scale));
        int bottomInset = Math.max(1, Math.round(2 * scale));
        int top = y + height - bottomInset - thickness;
        float progress = Math.clamp((float) state.currentProgress() / state.durationMs(), 0, 1);
        IslandRendering.shape(graphics, IslandRendering.SOLID, left, top, trackWidth, thickness,
                withAlpha(0xFFFFFFFF, alpha * 0.28f));
        IslandRendering.shape(graphics, IslandRendering.SOLID, left, top, Math.round(trackWidth * progress), thickness,
                withAlpha(accent, alpha));
    }

    /** A small glass pill with the volume next to the island (below it at the top), fading out after scrolling. */
    private void drawVolumePopup(GuiGraphicsExtractor graphics, Font font, float x, float y, boolean top, long now) {
        long age = now - volumeShownAt;
        if (age > VOLUME_POPUP_MS || shown == null || !shown.hasVolume()) {
            return;
        }
        float alpha = visibility * clamp01((VOLUME_POPUP_MS - age) / 250f) * clamp01(age / 80f + 0.3f);
        int left = Math.round(x + (width - VOLUME_POPUP_WIDTH) / 2f);
        int popupTop = Math.round(top ? y + height + 4 : y - VOLUME_POPUP_HEIGHT - 4);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.ISLAND, left, popupTop, VOLUME_POPUP_WIDTH,
                VOLUME_POPUP_HEIGHT, VOLUME_POPUP_HEIGHT / 2f, alpha);
        int color = withAlpha(0xFFFFFFFF, alpha);
        Icon.VOLUME.draw(graphics, left + 5, popupTop + 3, 8, color);
        String text = MediaService.get().state() != null ? MediaService.get().state().volume() + "%" : "";
        graphics.text(font, text, left + 16, popupTop + 3, color, false);
    }

    /** Previous, play/pause, next, centred on the bottom row. */
    private List<Control> layoutControls(float centerX, float centerY, MediaService service) {
        Runnable[] actions = {service::previous, service::togglePlay, service::next};
        List<Control> layout = new ArrayList<>();
        for (int i = 0; i < actions.length; i++) {
            float cx = centerX + (i - 1) * BUTTON_SPACING;
            layout.add(new Control(cx - BUTTON_SIZE / 2f, centerY - BUTTON_SIZE / 2f, BUTTON_SIZE, actions[i]));
        }
        return layout;
    }

    /** Smooth vector icons, the play/pause one larger, like the iOS player. */
    private void extractIcons(GuiGraphicsExtractor graphics, List<Control> layout, float alpha) {
        playIcon.set(shown.playing() ? Icon.PAUSE : Icon.PLAY);
        int[] sizes = {16, 20, 16};
        for (int i = 0; i < layout.size(); i++) {
            Control control = layout.get(i);
            int size = sizes[i];
            int ix = Math.round(control.x() + (control.size() - size) / 2f);
            int iy = Math.round(control.y() + (control.size() - size) / 2f);
            IslandRendering.beginHoverScale(graphics, control.x() + control.size() / 2f, control.y() + control.size() / 2f,
                    controlHover[i].value());
            int color = withAlpha(0xFFFFFFFF, alpha);
            if (i == 1) {
                playIcon.draw(graphics, ix, iy, size, color);
            } else {
                (i == 0 ? Icon.PREVIOUS : Icon.NEXT).draw(graphics, ix, iy, size, color);
            }
            graphics.pose().popMatrix();
        }
    }

    /** The title in bold, the artists below it. */
    private void extractTitle(GuiGraphicsExtractor graphics, Font font, int textX, int top, int textRight, float alpha) {
        int maxWidth = textRight - textX;
        if (maxWidth < 20) {
            return;
        }
        String title = shown.title() != null ? shown.title() : Component.translatable("glassify.unknown_title").getString();
        titleLine.draw(graphics, font, title, textX, top, maxWidth, withAlpha(0xFFFFFFFF, alpha));
        artistLine.draw(graphics, font, shown.artist(), textX, top + 12, maxWidth,
                withAlpha(CoverArt.INSTANCE.secondaryText(), alpha));
    }

    private void updateBars(float[] spectrum, float peak, boolean playing, int count, float dt, long now) {
        float level = playing ? (float) Math.pow(Math.min(1, peak * 1.4f), 0.7) : 0;
        for (int i = 0; i < count; i++) {
            float target;
            if (spectrum != null && spectrum.length > 0) {
                // Each bar shows the average of the frequency bands that fall into it, low to high.
                int from = i * spectrum.length / count;
                int to = Math.max(from + 1, (i + 1) * spectrum.length / count);
                float sum = 0;
                for (int band = from; band < to; band++) {
                    sum += spectrum[band];
                }
                target = playing ? sum / (to - from) : 0;
            } else {
                // Only the overall level is known: let each bar wobble at its own speed around it.
                int k = i % BAR_SPEED.length;
                float wobble = 0.55f + 0.45f * (float) Math.sin(now / 1000.0 * BAR_SPEED[k] + i * 1.7);
                target = level * wobble * BAR_WEIGHT[k];
            }
            target = Math.max(0.12f, Math.min(1, target * GlassifyConfig.get().equalizerGain));
            bars[i] = approach(bars[i], target, dt, target > bars[i] ? 35 : 10);
        }
    }

    private void drawBars(GuiGraphicsExtractor graphics, int count, float x, float centerY, float barWidth, float gap,
                          float maxHeight, int color) {
        int w = Math.max(1, Math.round(barWidth));
        for (int i = 0; i < count; i++) {
            float barHeight = Math.max(w, bars[i] * maxHeight);
            float left = x + i * (barWidth + gap);
            IslandRendering.shape(graphics, IslandRendering.SOLID, Math.round(left), Math.round(centerY - barHeight / 2f),
                    w, Math.round(barHeight), color);
        }
    }

}
