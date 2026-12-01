package dev.valkdz.glassify.client.render;

import static dev.valkdz.glassify.client.util.Anim.clamp01;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.client.gui.Icon;
import dev.valkdz.glassify.config.GlassifyConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Pipelines for the shader-drawn shapes (see assets/glassify/shaders/core/island.fsh).
 * Every shape is a textured quad: the shader turns its UVs into a signed distance field.
 */
public final class IslandRendering {
    /** Extra pixels around a shape that the shadow quad needs; must match SHADOW_MARGIN in island.fsh. */
    public static final int SHADOW_MARGIN = 10;

    /** Which liquid glass look to use: the island is lighter, panels blur and tint more for readable text. */
    public enum Glass { ISLAND, PANEL }

    public static final RenderPipeline GLASS = register("glass", "MODE_GLASS");
    /** Rounded-square glass for buttons. */
    public static final RenderPipeline GLASS_BUTTON = register("glass_button", "MODE_GLASS", "CORNER_RATIO", 0.55f);
    /** Glass bubble with a per-draw corner radius (red channel), for large areas like sidebars. */
    public static final RenderPipeline GLASS_RECT = register("glass_rect", "MODE_GLASS", "DYNAMIC_CORNER", null);
    /** Liquid glass with per-draw corner, refraction and blur (packed into the vertex color, see the shader). */
    public static final RenderPipeline LIQUID_ISLAND = register("liquid_island", "MODE_LIQUID", "DYNAMIC_CORNER", null);
    public static final RenderPipeline LIQUID_PANEL = register("liquid_panel", "MODE_LIQUID", "DYNAMIC_CORNER", null,
            "TINT_STRENGTH", 0.52f);
    /** Opaque themes: a flat fill (a 1x1 texture of the theme color) with the glass rim light. */
    public static final RenderPipeline LIQUID_OPAQUE = register("liquid_opaque", "MODE_LIQUID", "DYNAMIC_CORNER", null,
            "OPAQUE_FILL", null);
    public static final RenderPipeline SHADOW_MORPH = register("shadow_morph", "MODE_SHADOW", "DYNAMIC_CORNER", null);
    /** The island attached to a screen edge like a drop (see {@link #glass} with a drop side). */
    public static final RenderPipeline LIQUID_ISLAND_DROP = register("liquid_island_drop", "MODE_LIQUID", "DYNAMIC_CORNER", null,
            "DROP", null);
    public static final RenderPipeline LIQUID_OPAQUE_DROP = register("liquid_opaque_drop", "MODE_LIQUID", "DYNAMIC_CORNER", null,
            "OPAQUE_FILL", null, "DROP", null);
    public static final RenderPipeline SHADOW_DROP = register("shadow_drop", "MODE_SHADOW", "DYNAMIC_CORNER", null, "DROP", null);
    /** The drop's fillet radius as a share of its corner radius; must match DROP_FILLET in island_body.glsl. */
    public static final float DROP_FILLET = 0.6f;
    /** Screen edges a drop can hang from. */
    public static final int DROP_NONE = -1;
    public static final int DROP_TOP = 0;
    public static final int DROP_BOTTOM = 1;
    public static final int DROP_LEFT = 2;
    public static final int DROP_RIGHT = 3;
    public static final RenderPipeline SHADOW = register("shadow", "MODE_SHADOW");
    public static final RenderPipeline SOLID = register("solid", "MODE_SOLID");
    public static final RenderPipeline ROUNDED_TEXTURE = register("rounded_texture", "MODE_TEXTURE");
    /** Solid shape with exactly the corners of {@link #ROUNDED_TEXTURE} (ARTWORK_RADIUS 0.22 of the side), for cover overlays. */
    public static final RenderPipeline SOLID_ARTWORK = register("solid_artwork", "MODE_SOLID", "CORNER_RATIO", 0.44f);

    private static final Identifier WHITE = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "white");
    /** Stand-in backdrop while no world copy exists: the glass then looks like dark smoked glass. */
    private static final Identifier BLACK = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "black");
    private static final Identifier FILL = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "theme_fill");
    private static boolean solidTexturesRegistered;
    private static DynamicTexture fillTexture;
    private static int fillColor = -1;

    private IslandRendering() {
    }

    /** Forces the static pipelines (including the icon ones) to register during mod init, before shaders load. */
    public static void init() {
        Icon.values();
    }

    public static RenderPipeline registerIcon(String name, int id) {
        return RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "pipeline/icon_" + name))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "core/island"))
                .withShaderDefine("MODE_ICON")
                .withShaderDefine("ICON_ID", id)
                .build());
    }

    /** @param values pairs of define name and float value (null for a flag) overriding the shader defaults */
    private static RenderPipeline register(String name, String mode, Object... values) {
        RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "pipeline/island_" + name))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "core/island"))
                .withShaderDefine(mode);
        for (int i = 0; i + 1 < values.length; i += 2) {
            if (values[i + 1] == null) {
                builder.withShaderDefine((String) values[i]);
            } else {
                builder.withShaderDefine((String) values[i], (Float) values[i + 1]);
            }
        }
        return RenderPipelines.register(builder.build());
    }

    /**
     * Liquid glass with a soft shadow, in physical pixels (call inside a 1/guiScale transform).
     * {@code radius} is the corner radius in pixels; anything at or above half the height gives a pill.
     */
    public static void glass(GuiGraphicsExtractor graphics, Glass kind, int x, int y, int width, int height,
                             float radius, float alpha, int shadowOffset) {
        glass(graphics, kind, x, y, width, height, radius, alpha, shadowOffset, DROP_NONE);
    }

    /**
     * {@link #glass} that, with a {@code dropSide} ({@link #DROP_TOP} ...), flows into that screen edge through round
     * fillets like a drop or a MacBook notch. The rectangle is the body, which the caller puts flush with the edge;
     * the fillets are drawn beside it.
     */
    public static void glass(GuiGraphicsExtractor graphics, Glass kind, int x, int y, int width, int height,
                             float radius, float alpha, int shadowOffset, int dropSide) {
        if (width <= 0 || height <= 0) {
            return;
        }
        if (dropSide != DROP_NONE) {
            drop(graphics, x, y, width, height, radius, alpha, shadowOffset, dropSide);
            return;
        }
        GlassifyConfig config = GlassifyConfig.get();
        float blur = kind == Glass.PANEL ? config.glassBlur * 2 : config.glassBlur;
        int corner = channel(radius / (Math.min(width, height) / 2f));
        int refraction = channel(config.glassRefraction);
        int a = channel(alpha);
        int blurLevel = Math.round(clamp01(blur) * 15);
        int tintLevel = Math.round(clamp01(config.glassTint) * 15);
        int params = corner << 16 | refraction << 8 | blurLevel << 4 | tintLevel;
        // Integer UV offsets carry the rest (the shader takes the fraction for the shape).
        // Saturation level 7 (0.5) is neutral in the shader.
        float extraU = level(config.glassDispersion) << 4 | Math.round(clamp01(config.glassSaturation) * 14);
        float extraV = level(config.glassRim);
        float shadow = clamp01(config.glassShadow) * 2;

        shape(graphics, SHADOW_MORPH, x - SHADOW_MARGIN, y - SHADOW_MARGIN + shadowOffset, width + 2 * SHADOW_MARGIN,
                height + 2 * SHADOW_MARGIN, Math.min(255, Math.round(a * shadow * (kind == Glass.PANEL ? 0.28f : 0.22f))) << 24 | params);
        Theme theme = Theme.current();
        if (theme.opaque()) {
            graphics.blit(LIQUID_OPAQUE, fillTexture(theme.fill()), x, y, extraU, extraV, width, height, 1, 1, 1, 1, a << 24 | params);
            return;
        }
        Identifier backdrop = Backdrop.prepare() ? Backdrop.ID : solidTexture(BLACK);
        graphics.blit(kind == Glass.PANEL ? LIQUID_PANEL : LIQUID_ISLAND, backdrop, x, y, extraU, extraV, width, height,
                1, 1, 1, 1, a << 24 | params);
    }

    private static void drop(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float radius, float alpha,
                             int shadowOffset, int side) {
        GlassifyConfig config = GlassifyConfig.get();
        float bodyRadius = Math.min(radius, Math.min(width, height) / 2f);
        int corner = channel(bodyRadius / (Math.min(width, height) / 2f));
        // The fillets widen the quad along the edge.
        int fillet = Math.round(DROP_FILLET * bodyRadius);
        boolean horizontal = side == DROP_TOP || side == DROP_BOTTOM;
        int qx = horizontal ? x - fillet : x;
        int qy = horizontal ? y : y - fillet;
        int qw = horizontal ? width + 2 * fillet : width;
        int qh = horizontal ? height : height + 2 * fillet;
        int refraction = channel(config.glassRefraction);
        int a = channel(alpha);
        int params = corner << 16 | refraction << 8 | Math.round(clamp01(config.glassBlur) * 15) << 4
                | Math.round(clamp01(config.glassTint) * 15);
        // Saturation level 7 (0.5) is neutral in the shader.
        float extraU = level(config.glassDispersion) << 4 | Math.round(clamp01(config.glassSaturation) * 14);
        // The side rides above the rim light in the V integer part (16 per side).
        float extraV = side * 16 + level(config.glassRim);
        float shadow = clamp01(config.glassShadow) * 2;
        // The shadow falls away from the edge.
        int shadowX = side == DROP_LEFT ? shadowOffset : side == DROP_RIGHT ? -shadowOffset : 0;
        int shadowY = side == DROP_TOP ? shadowOffset : side == DROP_BOTTOM ? -shadowOffset : 0;
        int shadowColor = Math.min(255, Math.round(a * shadow * 0.22f)) << 24 | params;
        if ((shadowColor >>> 24) > 0) {
            graphics.blit(SHADOW_DROP, solidTexture(WHITE), qx - SHADOW_MARGIN + shadowX, qy - SHADOW_MARGIN + shadowY, 0,
                    side * 16, qw + 2 * SHADOW_MARGIN, qh + 2 * SHADOW_MARGIN, 1, 1, 1, 1, shadowColor);
        }
        Theme theme = Theme.current();
        if (theme.opaque()) {
            graphics.blit(LIQUID_OPAQUE_DROP, fillTexture(theme.fill()), qx, qy, extraU, extraV, qw, qh, 1, 1, 1, 1,
                    a << 24 | params);
            return;
        }
        Identifier backdrop = Backdrop.prepare() ? Backdrop.ID : solidTexture(BLACK);
        graphics.blit(LIQUID_ISLAND_DROP, backdrop, qx, qy, extraU, extraV, qw, qh, 1, 1, 1, 1, a << 24 | params);
    }

    /** {@link #glass} for GUI coordinates: converts to physical pixels so blur and shadow sizes match the shader. */
    public static void glassGui(GuiGraphicsExtractor graphics, Glass kind, float x, float y, float width, float height,
                                float radius, float alpha) {
        glassGui(graphics, kind, x, y, width, height, radius, alpha, DROP_NONE);
    }

    /** {@link #glassGui} as a drop hanging from {@code dropSide} (see {@link #glass}). */
    public static void glassGui(GuiGraphicsExtractor graphics, Glass kind, float x, float y, float width, float height,
                                float radius, float alpha, int dropSide) {
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        graphics.pose().pushMatrix();
        graphics.pose().scale(1 / scale, 1 / scale);
        glass(graphics, kind, Math.round(x * scale), Math.round(y * scale), Math.round(width * scale),
                Math.round(height * scale), radius * scale, alpha, Math.round(2 * scale), dropSide);
        graphics.pose().popMatrix();
    }

    /** Draws an untextured shape (glass, shadow, solid or icon) covering the given rectangle. */
    public static void shape(GuiGraphicsExtractor graphics, RenderPipeline pipeline, int x, int y, int width, int height, int color) {
        if (width <= 0 || height <= 0 || (color >>> 24) == 0) {
            return;
        }
        graphics.blit(pipeline, solidTexture(WHITE), x, y, 0, 0, width, height, 1, 1, 1, 1, color);
    }

    /**
     * Rounded-square glass button background: a translucent white bubble with sheen and rim from the glass shader.
     * Works in any coordinate space (the shader measures in screen pixels itself).
     */
    public static void glassButton(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                                   float hover, boolean active, float alpha) {
        float h = active ? clamp01(hover) : 0;
        // Hovering brightens the bubble; callers scale the whole button with beginHoverScale.
        float base = !active ? 0x10 : 0x24 + (0x4A - 0x24) * h;
        shape(graphics, GLASS_BUTTON, x, y, width, height, Math.round(base * clamp01(alpha)) << 24 | 0xFFFFFF);
    }

    /** Translucent glass area with a fixed corner {@code radius} (GUI or physical pixels, same space as the rest). */
    public static void glassRect(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float radius, float alpha) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int corner = channel(radius / (Math.min(width, height) / 2f));
        shape(graphics, GLASS_RECT, x, y, width, height, Math.round(0x24 * clamp01(alpha)) << 24 | corner << 16);
    }

    /**
     * Glass bubble that only exists on hover (island and pause menu buttons): it grows from 80% to 106%
     * and fades in with {@code hover} (0..1, already eased by the caller).
     */
    public static void hoverBubble(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float hover, float alpha) {
        float h = clamp01(hover);
        if (h <= 0.01f) {
            return;
        }
        // Sub-pixel scaling through the pose, so the growth is smooth and even on both axes.
        beginScale(graphics, x + width / 2f, y + height / 2f, 0.8f + 0.3f * h);
        shape(graphics, GLASS_BUTTON, x, y, width, height, Math.round(0x4A * h * clamp01(alpha)) << 24 | 0xFFFFFF);
        graphics.pose().popMatrix();
    }

    /** Hover growth of a whole button (bubble, icon and text): up to 10% larger. Pair with popMatrix(). */
    public static void beginHoverScale(GuiGraphicsExtractor graphics, float centerX, float centerY, float hover) {
        beginScale(graphics, centerX, centerY, 1 + 0.1f * clamp01(hover));
    }

    /** Pushes a pose that scales around the given point. Pair with popMatrix(). */
    public static void beginScale(GuiGraphicsExtractor graphics, float centerX, float centerY, float scale) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(centerX, centerY);
        graphics.pose().scale(scale, scale);
        graphics.pose().translate(-centerX, -centerY);
    }

    /** Soft shadow under a stadium shape at the given rectangle. */
    public static void shadow(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        shape(graphics, SHADOW, x - SHADOW_MARGIN, y - SHADOW_MARGIN, width + 2 * SHADOW_MARGIN, height + 2 * SHADOW_MARGIN, color);
    }

    /** Draws a whole texture into the rectangle with rounded corners. */
    public static void roundedTexture(GuiGraphicsExtractor graphics, Identifier texture, int x, int y, int size, int color) {
        graphics.blit(ROUNDED_TEXTURE, texture, x, y, 0, 0, size, size, size, size, size, size, color);
    }

    /** 0..1 to the shader's 4-bit levels. */
    private static int level(float value) {
        return Math.round(clamp01(value) * 15);
    }

    private static int channel(float value) {
        return Math.round(clamp01(value) * 255);
    }

    private static Identifier solidTexture(Identifier id) {
        if (!solidTexturesRegistered) {
            register(WHITE, 0xFFFFFFFF);
            register(BLACK, 0xFF000000);
            solidTexturesRegistered = true;
        }
        return id;
    }

    /** The 1x1 texture holding the opaque theme color, re-uploaded when the color changes. */
    private static Identifier fillTexture(int rgb) {
        if (fillTexture == null) {
            NativeImage image = new NativeImage(1, 1, false);
            fillTexture = new DynamicTexture(() -> "glassify theme fill", image);
            Minecraft.getInstance().getTextureManager().register(FILL, fillTexture);
        }
        if (rgb != fillColor) {
            fillColor = rgb;
            fillTexture.getPixels().setPixel(0, 0, 0xFF000000 | rgb);
            fillTexture.upload();
        }
        return FILL;
    }

    private static void register(Identifier id, int argb) {
        NativeImage image = new NativeImage(1, 1, false);
        image.setPixel(0, 0, argb);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "glassify " + id.getPath(), image));
    }
}
