package dev.valkdz.glassify.mixin;

import com.mojang.blaze3d.systems.SamplerCache;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import dev.valkdz.glassify.Glassify;
import net.minecraft.client.gui.font.FontTexture;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Linear filtering for Glassify's Inter atlases (see UiFont). They are rasterized at the GUI scale, so unscaled
 * text still samples texel centres and stays pixel-exact, while scaled text (hover growth, screen animations)
 * is interpolated smoothly instead of NEAREST's uneven, noisy pixel duplication.
 * 26.4 version: FontTexture is no longer an AbstractTexture, it asks the sampler cache for its sampler.
 */
@Mixin(FontTexture.class)
public abstract class FontTextureMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/SamplerCache;getRepeat(Lcom/mojang/renderpearl/api/textures/FilterMode;)Lcom/mojang/renderpearl/api/textures/GpuSampler;"))
    private GpuSampler glassify$linearInter(SamplerCache cache, FilterMode filter, TextureManager textureManager,
                                            Identifier textureId, GlyphRenderTypes renderTypes, boolean colored) {
        boolean inter = textureId.getNamespace().equals(Glassify.MOD_ID) && textureId.getPath().startsWith("font/");
        return cache.getRepeat(inter ? FilterMode.LINEAR : filter);
    }
}
