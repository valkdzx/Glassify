package dev.valkdz.glassify.client.util;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import com.mojang.blaze3d.platform.TextureUtil;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.mixin.FontAccessor;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Set;

/**
 * The font for all of Glassify's text: the Minecraft font, or Inter when enabled in the settings.
 * <p>
 * Vanilla TTF fonts are rasterized once at a fixed oversample and drawn from a NEAREST-filtered atlas, so at any
 * other GUI scale the glyphs get resampled unevenly (some letters wider than others, like an image stretched in
 * Paint). Here Inter is rasterized at exactly the GUI scale instead (rebuilt when it changes), so every glyph pixel
 * lands on one screen pixel, and FreeType's hinted advances keep the letters on whole pixels.
 * Characters Inter lacks fall back to the Minecraft font.
 */
public final class UiFont {
    /** Marks bold text for Inter SemiBold; only ever reaches the Inter font (see {@link #bold}). */
    private static final FontDescription INTER_BOLD = new FontDescription.Resource(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "inter_bold"));
    /** Text height in GUI pixels; the Minecraft font is about 8. */
    private static final float SIZE = 8.5f;

    private static Font base;
    private static Font inter;
    private static int builtScale;
    private static Face regular;
    private static Face bold;
    private static boolean failed;

    private UiFont() {
    }

    /** Bold text: real Inter SemiBold with Inter (the fake bold smears it), the usual bold with the Minecraft font. */
    public static MutableComponent bold(MutableComponent text) {
        return useInter() ? text.withStyle(style -> style.withFont(INTER_BOLD)) : text.withStyle(ChatFormatting.BOLD);
    }

    /** Centred text; the Minecraft font keeps its drop shadow, Inter is drawn flat like the rest of the UI. */
    public static void centered(GuiGraphicsExtractor graphics, Font font, Component text, int centerX, int y, int color) {
        graphics.text(font, text, centerX - font.width(text) / 2, y, color, !useInter());
    }

    private static boolean useInter() {
        return GlassifyConfig.get().interFont && !failed;
    }

    /** Whether {@code font} is the Inter font from {@link #get} (for the soft text shadow). */
    public static boolean isInter(Font font) {
        return font != null && font == inter;
    }

    public static Font get() {
        Font vanilla = Minecraft.getInstance().font;
        if (!useInter()) {
            return vanilla;
        }
        int scale = Math.max(1, (int) Math.round(Minecraft.getInstance().getWindow().getGuiScale()));
        if (inter == null || base != vanilla || scale != builtScale) {
            try {
                build(vanilla, scale);
            } catch (Exception e) {
                Glassify.LOGGER.error("Could not load the Inter font, using the Minecraft font", e);
                failed = true;
                return vanilla;
            }
        }
        return inter;
    }

    private static void build(Font vanilla, int scale) throws Exception {
        close();
        regular = new Face("inter", scale);
        bold = new Face("inter_bold", scale);
        base = vanilla;
        builtScale = scale;
        Font.Provider provider = ((FontAccessor) vanilla).glassify$provider();
        GlyphSource fallback = provider.glyphs(FontDescription.DEFAULT);
        GlyphSource regularSource = regular.source(fallback);
        GlyphSource boldSource = bold.source(fallback);
        inter = new Font(new Font.Provider() {
            @Override
            public GlyphSource glyphs(FontDescription font) {
                if (FontDescription.DEFAULT.equals(font)) {
                    return regularSource;
                }
                return INTER_BOLD.equals(font) ? boldSource : provider.glyphs(font);
            }

            @Override
            public EffectGlyph effect() {
                return provider.effect();
            }
        });
    }

    private static void close() {
        if (regular != null) {
            regular.close();
            regular = null;
        }
        if (bold != null) {
            bold.close();
            bold = null;
        }
        inter = null;
    }

    /** One Inter weight rasterized for one GUI scale, with its own glyph atlas. */
    private static final class Face implements AutoCloseable {
        private final TrueTypeGlyphProvider glyphs;
        /**
         * The characters Inter has, built once: TrueTypeGlyphProvider.getSupportedGlyphs() copies all ~2500 of them
         * into a new set on every call, which per drawn character capped the game at ~120 fps.
         */
        private final it.unimi.dsi.fastutil.ints.IntSet supported;
        private final FontSet set;

        Face(String name, int scale) throws Exception {
            Identifier file = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "font/" + name + ".ttf");
            ByteBuffer data;
            try (InputStream stream = Minecraft.getInstance().getResourceManager().open(file)) {
                data = TextureUtil.readResource(stream);
            }
            FT_Face face;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer pointer = stack.mallocPointer(1);
                FreeTypeUtil.assertError(FreeType.FT_New_Memory_Face(FreeTypeUtil.getLibrary(), data, 0, pointer), "Initializing font face");
                face = FT_Face.create(pointer.get());
            } catch (Exception e) {
                MemoryUtil.memFree(data);
                throw e;
            }
            FreeTypeUtil.assertError(FreeType.FT_Select_Charmap(face, FreeType.FT_ENCODING_UNICODE), "Find unicode charmap");
            // Oversample = GUI scale: one bitmap pixel per screen pixel.
            glyphs = new TrueTypeGlyphProvider(data, face, SIZE, scale, 0, 0, "");
            supported = glyphs.getSupportedGlyphs();
            set = new FontSet(new GlyphStitcher(Minecraft.getInstance().getTextureManager(),
                    Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "font/" + name + "_" + scale)));
            set.reload(List.of(new GlyphProvider.Conditional(glyphs, FontOption.Filter.ALWAYS_PASS)), Set.of());
        }

        /** Inter's glyphs, and the Minecraft font's for characters Inter doesn't have. */
        GlyphSource source(GlyphSource fallback) {
            GlyphSource own = set.source(false);
            return new GlyphSource() {
                @Override
                public BakedGlyph getGlyph(int codepoint) {
                    return supported.contains(codepoint) || codepoint == ' '
                            ? own.getGlyph(codepoint) : fallback.getGlyph(codepoint);
                }

                @Override
                public BakedGlyph getRandomGlyph(RandomSource random, int width) {
                    return own.getRandomGlyph(random, width);
                }
            };
        }

        @Override
        public void close() {
            // The set only releases its atlas; the provider frees the FreeType face and the font data.
            set.close();
            glyphs.close();
        }
    }
}
