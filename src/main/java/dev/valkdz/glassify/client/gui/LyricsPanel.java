package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.lyrics.Lyrics;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Apple Music style synced lyrics next to the player: the playing line is bright and kept a little above the
 * middle, sung lines fade back, upcoming ones wait in between. The list glides to each new line; clicking a line
 * seeks there. Scrolling by hand pauses the following for a few seconds.
 */
public final class LyricsPanel {
    public static final int WIDTH = 200;
    private static final int PADDING = 12;
    private static final int LINE_HEIGHT = 10;
    private static final int LINE_GAP = 6;
    /** Where the playing line sits, as a fraction of the panel height. */
    private static final float FOCUS = 0.38f;
    private static final int EDGE_FADE = 18;
    private static final long MANUAL_SCROLL_MS = 3000;

    /** One lyric line, wrapped to the panel width, at {@code top} in list coordinates. */
    private record Row(Lyrics.Line line, List<FormattedCharSequence> wrapped, int top, int height) {
    }

    private List<Lyrics.Line> laidOutFor;
    private int laidOutWidth;
    private Font laidOutFont;
    private List<Row> rows = List.of();
    private float[] brightness = new float[0];
    private float scroll;
    private float manualOffset;
    private long manualAt;
    private long lastFrame;
    private int x;
    private int y;
    private int width;
    private int height;

    public void draw(GuiGraphicsExtractor graphics, Font font, MediaState state, int x, int y, int width, int height,
                     int mouseX, int mouseY, float alpha) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;

        List<Lyrics.Line> lines = state == null ? List.of() : Lyrics.get().lines(state.title(), state.artist(), state.durationMs());
        if (lines == null || lines.isEmpty()) {
            Component message = Component.translatable(lines == null ? "glassify.lyrics.loading" : "glassify.lyrics.none");
            UiFont.centered(graphics, font, message, x + width / 2, y + height / 2 - 4, Anim.withAlpha(0xB0FFFFFF, alpha));
            laidOutFor = null;
            return;
        }
        layout(font, lines, width - 2 * PADDING);

        int current = Lyrics.indexAt(lines, state.currentProgress());
        Row focus = rows.get(Math.max(0, current));
        float target = focus.top() + focus.height() / 2f - height * FOCUS;
        if (now - manualAt > MANUAL_SCROLL_MS) {
            manualOffset = Anim.approach(manualOffset, 0, dt, 6);
        }
        scroll = Anim.approach(scroll, target, dt, 7);
        float offset = scroll + manualOffset;

        graphics.enableScissor(x, y + 4, x + width, y + height - 4);
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float top = y + row.top() - offset;
            if (top + row.height() < y || top > y + height) {
                continue;
            }
            boolean hovered = contains(mouseX, mouseY) && mouseY >= top - LINE_GAP / 2f && mouseY < top + row.height() + LINE_GAP / 2f;
            // Playing line bright, sung lines dimmer than the ones still to come.
            float wanted = i == current ? 1 : hovered ? 0.85f : i < current ? 0.35f : 0.55f;
            brightness[i] = Anim.approach(brightness[i], wanted, dt, 9);
            float edge = Math.min(Anim.clamp01((top - y) / EDGE_FADE), Anim.clamp01((y + height - top - row.height()) / EDGE_FADE));
            int color = Anim.withAlpha(0xFFFFFFFF, brightness[i] * alpha * (0.25f + 0.75f * edge));
            int lineY = Math.round(top);
            for (FormattedCharSequence part : row.wrapped()) {
                graphics.text(font, part, x + PADDING, lineY, color, false);
                lineY += LINE_HEIGHT;
            }
        }
        graphics.disableScissor();
    }

    private void layout(Font font, List<Lyrics.Line> lines, int textWidth) {
        if (lines == laidOutFor && textWidth == laidOutWidth && font == laidOutFont) {
            return;
        }
        List<Row> laidOut = new ArrayList<>();
        int top = 0;
        for (Lyrics.Line line : lines) {
            // Empty lines are instrumental breaks: shown as a short pause mark.
            String text = line.text().isEmpty() ? "♪" : line.text();
            List<FormattedCharSequence> wrapped = font.split(UiFont.bold(Component.literal(text)), textWidth);
            int rowHeight = Math.max(1, wrapped.size()) * LINE_HEIGHT;
            laidOut.add(new Row(line, wrapped, top, rowHeight));
            top += rowHeight + LINE_GAP;
        }
        boolean newTrack = laidOutFor == null || laidOutFor.isEmpty() || laidOutFor.getFirst() != lines.getFirst();
        rows = laidOut;
        brightness = new float[laidOut.size()];
        laidOutFor = lines;
        laidOutWidth = textWidth;
        laidOutFont = font;
        if (newTrack) {
            scroll = -height * FOCUS;
            manualOffset = 0;
        }
    }

    public boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    /** Seeks to the clicked line; returns true when a line was hit. */
    public boolean click(double mouseX, double mouseY, MediaState state) {
        if (state == null || !state.canSeek() || !contains(mouseX, mouseY)) {
            return false;
        }
        float offset = scroll + manualOffset;
        for (Row row : rows) {
            float top = y + row.top() - offset;
            if (mouseY >= top - LINE_GAP / 2f && mouseY < top + row.height() + LINE_GAP / 2f) {
                MediaService.get().seek(row.line().timeMs());
                // Follow the music again right away.
                manualOffset = 0;
                manualAt = 0;
                return true;
            }
        }
        return false;
    }

    public boolean scrolled(double mouseX, double mouseY, double amount) {
        if (!contains(mouseX, mouseY) || rows.isEmpty()) {
            return false;
        }
        manualOffset -= (float) amount * 3 * (LINE_HEIGHT + LINE_GAP);
        manualAt = System.currentTimeMillis();
        return true;
    }
}
