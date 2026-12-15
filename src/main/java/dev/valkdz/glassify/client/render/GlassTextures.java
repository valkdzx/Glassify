package dev.valkdz.glassify.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * The few textures Glassify makes at runtime (covers and 1x1 colours). Kept apart because the texture API differs
 * between Minecraft versions: a port can replace this one class.
 */
public final class GlassTextures {
    private static final Map<Identifier, DynamicTexture> SOLIDS = new HashMap<>();

    private GlassTextures() {
    }

    /** Registers an image under the id and takes ownership of it. Smooth images are filtered and clamped. */
    public static void register(Identifier id, NativeImage image, boolean smooth) {
        Minecraft.getInstance().getTextureManager().register(id, new Texture(id, image, smooth));
    }

    public static void release(Identifier id) {
        Minecraft.getInstance().getTextureManager().release(id);
    }

    /** A 1x1 texture of one colour, created on first use and updated in place when the colour changes. */
    public static Identifier solid(Identifier id, int argb) {
        DynamicTexture texture = SOLIDS.get(id);
        if (texture == null) {
            NativeImage image = new NativeImage(1, 1, false);
            image.setPixel(0, 0, argb);
            texture = new Texture(id, image, false);
            SOLIDS.put(id, texture);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        } else if (texture.getPixels().getPixel(0, 0) != argb) {
            texture.getPixels().setPixel(0, 0, argb);
            texture.upload();
        }
        return id;
    }

    private static final class Texture extends DynamicTexture {
        Texture(Identifier id, NativeImage image, boolean smooth) {
            super(() -> "glassify " + id.getPath(), image);
            if (smooth) {
                this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            }
        }
    }
}
