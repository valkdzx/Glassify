package dev.valkdz.glassify.client.util;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Fitting text into a width with "...", measuring the styled text (bold glyphs are a pixel wider). */
public final class GuiText {
    private static final String ELLIPSIS = "...";

    private GuiText() {
    }

    public static String plain(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width(ELLIPSIS))).stripTrailing() + ELLIPSIS;
    }

    public static Component bold(Font font, String text, int maxWidth) {
        return fit(font, text, maxWidth, true);
    }

    public static Component fit(Font font, String text, int maxWidth, boolean bold) {
        // Lists fit the same few dozen strings every frame: remember the results.
        FitKey key = new FitKey(font, text, maxWidth, bold);
        Component cached = FITTED.get(key);
        if (cached == null) {
            cached = fitUncached(font, text, maxWidth, bold);
            FITTED.put(key, cached);
        }
        return cached;
    }

    private static Component fitUncached(Font font, String text, int maxWidth, boolean bold) {
        Component full = style(text, bold);
        if (font.width(full) <= maxWidth) {
            return full;
        }
        // Longest prefix that still fits with the ellipsis (binary search instead of one character at a time).
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) / 2;
            if (font.width(style(text.substring(0, mid).stripTrailing() + ELLIPSIS, bold)) <= maxWidth) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return style(low == 0 ? ELLIPSIS : text.substring(0, low).stripTrailing() + ELLIPSIS, bold);
    }

    private record FitKey(Font font, String text, int maxWidth, boolean bold) {
    }

    private static final Map<FitKey, Component> FITTED = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<FitKey, Component> eldest) {
            return size() > 1024;
        }
    };

    private static Component style(String text, boolean bold) {
        return bold ? UiFont.bold(Component.literal(text)) : Component.literal(text);
    }
}
