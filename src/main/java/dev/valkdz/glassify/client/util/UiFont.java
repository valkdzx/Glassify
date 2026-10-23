package dev.valkdz.glassify.client.util;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.mixin.FontAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;

/**
 * The font for all of Glassify's text: the Minecraft font, or Inter when enabled in the settings.
 * The Inter font draws all text that would use the default font with assets/glassify/font/inter.json,
 * which falls back to the default font for missing glyphs.
 */
public final class UiFont {
    private static final FontDescription INTER = new FontDescription.Resource(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "inter"));
    private static Font base;
    private static Font inter;

    private UiFont() {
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
