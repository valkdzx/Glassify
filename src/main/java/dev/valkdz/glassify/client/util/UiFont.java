package dev.valkdz.glassify.client.util;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.mixin.FontAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/**
 * The font for all of Glassify's text: the Minecraft font, or Inter when enabled in the settings.
 * The Inter font draws all text that would use the default font with assets/glassify/font/inter.json,
 * which falls back to the default font for missing glyphs.
 */
public final class UiFont {
    private static final FontDescription INTER = new FontDescription.Resource(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "inter"));
    private static final FontDescription INTER_BOLD = new FontDescription.Resource(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "inter_bold"));
    private static Font base;
    private static Font inter;

    private UiFont() {
    }

    /** Bold text: real Inter SemiBold with Inter (the fake bold smears it), the usual bold with the Minecraft font. */
    public static MutableComponent bold(MutableComponent text) {
        return GlassifyConfig.get().interFont ? text.withStyle(style -> style.withFont(INTER_BOLD)) : text.withStyle(ChatFormatting.BOLD);
    }

    /** Centred text; the Minecraft font keeps its drop shadow, Inter is drawn flat like the rest of the UI. */
    public static void centered(GuiGraphicsExtractor graphics, Font font, Component text, int centerX, int y, int color) {
        graphics.text(font, text, centerX - font.width(text) / 2, y, color, !GlassifyConfig.get().interFont);
    }

    public static Font get() {
        Font vanilla = Minecraft.getInstance().font;
        if (!GlassifyConfig.get().interFont) {
            return vanilla;
        }
        if (inter == null || base != vanilla) {
            base = vanilla;
            Font.Provider provider = ((FontAccessor) vanilla).glassify$provider();
            inter = new Font(new Font.Provider() {
                @Override
                public GlyphSource glyphs(FontDescription font) {
                    return provider.glyphs(FontDescription.DEFAULT.equals(font) ? INTER : font);
                }

                @Override
                public EffectGlyph effect() {
                    return provider.effect();
                }
            });
        }
        return inter;
    }
}
