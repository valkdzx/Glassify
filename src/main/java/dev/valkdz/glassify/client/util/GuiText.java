package dev.valkdz.glassify.client.util;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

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
        Component full = style(text, bold);
        if (font.width(full) <= maxWidth) {
            return full;
        }
        String cut = text;
        while (!cut.isEmpty()) {
            Component candidate = style(cut.stripTrailing() + ELLIPSIS, bold);
            if (font.width(candidate) <= maxWidth) {
                return candidate;
            }
            cut = cut.substring(0, cut.length() - 1);
        }
        return style(ELLIPSIS, bold);
    }

    private static Component style(String text, boolean bold) {
        return bold ? Component.literal(text).withStyle(ChatFormatting.BOLD) : Component.literal(text);
    }
}
