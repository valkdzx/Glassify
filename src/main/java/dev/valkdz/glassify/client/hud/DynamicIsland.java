package dev.valkdz.glassify.client.hud;

import dev.valkdz.glassify.client.gui.CoverArt;
import dev.valkdz.glassify.client.gui.HoverAnimation;
import dev.valkdz.glassify.client.gui.IconSwap;
import dev.valkdz.glassify.client.gui.Timeline;
import dev.valkdz.glassify.client.gui.Icon;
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
    private static final int COMPACT_HEIGHT = 18;
    private static final int EXPANDED_WIDTH = 240;
    private static final int EXPANDED_HEIGHT = 96;
    /** Corner radius once expanded; the compact island is a pill because this exceeds half its height. */
    private static final float EXPANDED_CORNER = 22;
    /** After a pause the island stays a little before it hides, like a Live Activity. */
    private static final long PAUSED_LINGER_MS = 8000;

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

    private static final List<Control> controls = new ArrayList<>();
    private static final Timeline TIMELINE = new Timeline();
    private static boolean timelineVisible;
    private final IconSwap playIcon = new IconSwap(Icon.PLAY);
    private final HoverAnimation[] controlHover = {new HoverAnimation(), new HoverAnimation(), new HoverAnimation()};

    private final float[] bars = new float[EXPANDED_BARS];
    private float width = COMPACT_WIDTH * 0.6f;
    private float height = COMPACT_HEIGHT;
    private float visibility;
    private MediaState shown;
    private long lastPlayingAt;
    private long lastFrame;

    /** Clicks from {@link IslandScreen}; returns true when a control or the timeline was hit. */
    public static boolean click(double mouseX, double mouseY) {
        if (timelineVisible && TIMELINE.mousePressed(mouseX, mouseY)) {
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

    public static boolean drag(double mouseX) {
        return TIMELINE.mouseDragged(mouseX);
    }

    /** Ends a timeline drag (also when Alt is let go mid-drag) and seeks. */
    public static boolean release() {
        return TIMELINE.mouseReleased();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        MediaService service = MediaService.get();
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        controls.clear();
        timelineVisible = false;

        MediaState state = GlassifyConfig.get().hudEnabled ? service.state() : null;
        if (state != null && state.playing()) {
            lastPlayingAt = now;
        }
        boolean expanded = state != null && IslandScreen.isOpen();
        boolean show = state != null && (expanded || now - lastPlayingAt < PAUSED_LINGER_MS);
        if (state != null) {
            // Keep drawing the last track while fading out.
            shown = state;
        }

        visibility = approach(visibility, show ? 1 : 0, dt, 10);
        if (visibility < 0.02f || shown == null) {
            // Start small again so the island grows in next time.
            width = COMPACT_WIDTH * 0.6f;
            height = COMPACT_HEIGHT;
            return;
        }
        width = approach(width, expanded ? EXPANDED_WIDTH : COMPACT_WIDTH, dt, 11);
        height = approach(height, expanded ? EXPANDED_HEIGHT : COMPACT_HEIGHT, dt, 11);

        float e = clamp01((height - COMPACT_HEIGHT) / (EXPANDED_HEIGHT - COMPACT_HEIGHT));
        float x = (graphics.guiWidth() - width) / 2f;
        float y = GlassifyConfig.get().islandOffset;
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        int accent = CoverArt.INSTANCE.accent();
        Font font = Minecraft.getInstance().font;

        // Compact: cover and bars centred vertically. Expanded (iOS media player): cover top-left,
        // bars top-right, then the timeline row and the big transport buttons.
        float coverSize = lerp(12, 30, e);
        float coverX = x + lerp(4, 12, e);
        float coverY = lerp(y + (COMPACT_HEIGHT - 12) / 2f, y + 11, e);
        int barCount = e > 0.5f ? EXPANDED_BARS : COMPACT_BARS;
        float barWidth = lerp(2, 2.5f, e);
        float barGap = lerp(1, 1.5f, e);
        float barsWidth = barCount * barWidth + (barCount - 1) * barGap;
        float barsX = x + width - lerp(6, 14, e) - barsWidth;
        float barsCenterY = coverY + coverSize / 2f;
        updateBars(service.spectrum(), service.peak(), shown.playing(), barCount, dt, now);

        float detailAlpha = visibility * clamp01((e - 0.55f) / 0.45f);
        float controlsAlpha = visibility * clamp01((e - 0.65f) / 0.35f);
        float textX = coverX + coverSize + 9;
        float textRight = barsX - 10;
        float timelineY = y + 52;
        List<Control> layout = controlsAlpha > 0.05f ? layoutControls(x + width / 2f, y + 77, service) : List.of();

        // Shapes are drawn in physical pixels so the animation moves smoothly instead of in GUI-pixel steps.
        graphics.pose().pushMatrix();
        graphics.pose().scale(1 / scale, 1 / scale);
        int px = Math.round(x * scale);
        int py = Math.round(y * scale);
        int pw = Math.round(width * scale);
        int ph = Math.round(height * scale);
        IslandRendering.glass(graphics, IslandRendering.Glass.ISLAND, px, py, pw, ph, EXPANDED_CORNER * scale,
                visibility, Math.round(scale));
        drawBars(graphics, barCount, barsX * scale, barsCenterY * scale, barWidth * scale, barGap * scale,
                lerp(10, 14, e) * scale, withAlpha(accent, visibility));

        Identifier cover = CoverArt.INSTANCE.get(service.thumbnail());
        int coverPx = Math.round(coverSize * scale);
        int coverLeft = Math.round(coverX * scale);
        int coverTop = Math.round(coverY * scale);
        if (cover != null) {
            IslandRendering.roundedTexture(graphics, cover, coverLeft, coverTop, coverPx, withAlpha(0xFFFFFFFF, visibility));
        } else {
            IslandRendering.shape(graphics, IslandRendering.SOLID, coverLeft, coverTop, coverPx, coverPx, withAlpha(0xFF2A2A2E, visibility));
        }

        for (int i = 0; i < layout.size(); i++) {
            Control control = layout.get(i);
            // Like iOS the transport buttons have no background; a soft glass bubble fades in on hover.
            float hover = controlHover[i].update(control.contains(IslandScreen.mouseX(), IslandScreen.mouseY()));
            IslandRendering.hoverBubble(graphics, Math.round(control.x() * scale), Math.round(control.y() * scale),
                    Math.round(control.size() * scale), Math.round(control.size() * scale), hover, controlsAlpha);
        }
        graphics.pose().popMatrix();

        if (detailAlpha > 0.05f) {
            extractTitle(graphics, font, Math.round(textX), Math.round(coverY + 4), Math.round(textRight), detailAlpha);
            // Same draggable timeline as /player; it only takes input while IslandScreen (Alt) is open.
            TIMELINE.draw(graphics, font, shown, Math.round(x + 12), Math.round(timelineY), Math.round(width - 24),
                    (int) IslandScreen.mouseX(), (int) IslandScreen.mouseY(), detailAlpha);
            timelineVisible = detailAlpha > 0.9f;
        }
        if (controlsAlpha > 0.05f) {
            extractIcons(graphics, layout, controlsAlpha);
            controls.addAll(layout);
        }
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

    /** "Title • Artist" in bold, the album below it. */
    private void extractTitle(GuiGraphicsExtractor graphics, Font font, int textX, int top, int textRight, float alpha) {
        int maxWidth = textRight - textX;
        if (maxWidth < 20) {
            return;
        }
        String title = shown.title() != null ? shown.title() : Component.translatable("glassify.unknown_title").getString();
        if (shown.artist() != null) {
            title += " \u2022 " + shown.artist();
        }
        graphics.text(font, boldEllipsized(font, title, maxWidth),
                textX, top, withAlpha(0xFFFFFFFF, alpha), false);
        if (shown.album() != null) {
            graphics.text(font, ellipsize(font, shown.album(), maxWidth), textX, top + 12, withAlpha(CoverArt.INSTANCE.secondaryText(), alpha), false);
        }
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
            target = Math.max(0.12f, target);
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

    /** Bold text is a pixel wider per glyph, so measure the styled text, not the plain string. */
    private static Component boldEllipsized(Font font, String text, int maxWidth) {
        Component full = Component.literal(text).withStyle(ChatFormatting.BOLD);
        if (font.width(full) <= maxWidth) {
            return full;
        }
        String cut = text;
        while (!cut.isEmpty() && font.width(Component.literal(cut + "...").withStyle(ChatFormatting.BOLD)) > maxWidth) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return Component.literal(cut.stripTrailing() + "...").withStyle(ChatFormatting.BOLD);
    }

    private static String ellipsize(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        return font.plainSubstrByWidth(text, maxWidth - font.width("...")) + "...";
    }

    private static float approach(float current, float target, float dt, float speed) {
        return current + (target - current) * (1 - (float) Math.exp(-speed * dt));
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    private static float clamp01(float value) {
        return Math.max(0, Math.min(1, value));
    }

    private static int withAlpha(int argb, float alpha) {
        int a = Math.round((argb >>> 24) * clamp01(alpha));
        return a << 24 | argb & 0xFFFFFF;
    }
}
