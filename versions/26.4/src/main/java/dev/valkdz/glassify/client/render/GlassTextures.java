package dev.valkdz.glassify.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * 26.4 version: DynamicTexture is gone. Textures are uploaded once as TextureResources and handed to the texture
 * manager through an ExternalTextureProvider, which never frees them, so they are closed here on release.
 */
public final class GlassTextures {
    private static final Map<Identifier, TextureResources> OWNED = new HashMap<>();
    private static final Map<Identifier, Solid> SOLIDS = new HashMap<>();

    private GlassTextures() {
    }

    /** Registers an image under the id and takes ownership of it. Smooth images are filtered and clamped. */
    public static void register(Identifier id, NativeImage image, boolean smooth) {
        TextureResources resources;
        try {
            resources = smooth
                    ? TextureResources.from2dImage(() -> "glassify " + id.getPath(), image,
                            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR))
                    : TextureResources.from2dImage(() -> "glassify " + id.getPath(), image);
        } finally {
            image.close();
        }
        release(id);
        OWNED.put(id, resources);
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(resources));
    }

    public static void release(Identifier id) {
        Minecraft.getInstance().getTextureManager().release(id);
        TextureResources resources = OWNED.remove(id);
        if (resources != null) {
            resources.close();
        }
    }

    /** A 1x1 texture of one colour, created on first use and updated in place when the colour changes. */
    public static Identifier solid(Identifier id, int argb) {
        Solid solid = SOLIDS.get(id);
        if (solid == null) {
            NativeImage image = new NativeImage(1, 1, false);
            image.setPixel(0, 0, argb);
            TextureResources resources = TextureResources.from2dImage(() -> "glassify " + id.getPath(), image);
            SOLIDS.put(id, new Solid(image, resources));
            Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(resources));
        } else if (solid.image.getPixel(0, 0) != argb) {
            solid.image.setPixel(0, 0, argb);
            solid.image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), solid.resources.texture());
        }
        return id;
    }

    private record Solid(NativeImage image, TextureResources resources) {
    }
}
