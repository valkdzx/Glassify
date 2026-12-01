package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.lyrics.Lyrics;
import dev.valkdz.glassify.media.MediaState;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;

public final class LyricLine {
    private static final long FADE_MS = 250;

    private int index = -1;
    private String previous = "";
    private long changedAt;

    public static boolean available(MediaState state) {
        if (state == null) {
            return false;
        }
        List<Lyrics.Line> lines = Lyrics.get().lines(state.title(), state.artist(), state.durationMs());
        return lines != null && !lines.isEmpty();
    }

    public void draw(GuiGraphicsExtractor graphics, Font font, MediaState state, int centerX, int y, int maxWidth, float alpha) {
        List<Lyrics.Line> lines = state == null ? null : Lyrics.get().lines(state.title(), state.artist(), state.durationMs());
        if (lines == null || lines.isEmpty()) {
            return;
        }
        int current = Lyrics.indexAt(lines, state.currentProgress());
        if (current != index) {
            previous = index >= 0 && index < lines.size() ? lines.get(index).text() : "";
            index = current;
            changedAt = System.currentTimeMillis();
        }
        String text = current >= 0 ? lines.get(current).text() : "";
        float t = Math.min(1, (System.currentTimeMillis() - changedAt) / (float) FADE_MS);
        if (t < 1 && !previous.isEmpty()) {
            UiFont.centered(graphics, font, Component.literal(GuiText.plain(font, previous, maxWidth)), centerX,
                    Math.round(y - 4 * t), Anim.withAlpha(0xFFFFFFFF, (1 - t) * alpha));
        }
        if (!text.isEmpty()) {
            UiFont.centered(graphics, font, Component.literal(GuiText.plain(font, text, maxWidth)), centerX,
                    Math.round(y + 4 * (1 - t)), Anim.withAlpha(0xFFFFFFFF, t * alpha));
        }
    }
}
