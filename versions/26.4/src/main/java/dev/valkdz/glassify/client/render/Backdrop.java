package dev.valkdz.glassify.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.valkdz.glassify.Glassify;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;

/**
 * 26.4 version: AbstractTexture is gone, so the copy of the frame is a TextureHandle of its own, handed to the
 * texture manager once through an ExternalTextureProvider. The handle keeps pointing at the current GPU texture
 * when the window is resized.
 */
public final class Backdrop {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "backdrop");

    private static final BackdropTexture TEXTURE = new BackdropTexture();
    private static boolean registered;
    private static boolean requested;
    private static boolean captured;
    private static boolean disabled;

    private Backdrop() {
    }

    public static boolean prepare() {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GpuTexture source = main.getColorTexture();
        if (source == null) {
            return false;
        }
        if (TEXTURE.resize(source)) {
            captured = false;
        }
        if (!registered) {
            Minecraft.getInstance().getTextureManager().registerProvider(ID, new ExternalTextureProvider(TEXTURE, (id, path) -> {
            }));
            registered = true;
        }
        requested = true;
        return captured;
    }

    public static void capture() {
        if (!requested) {
            return;
        }
        requested = false;
        GpuTexture source = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
        GpuTexture target = TEXTURE.texture;
        if (disabled || source == null || target == null
                || source.getWidth(0) != target.getWidth(0) || source.getHeight(0) != target.getHeight(0)) {
            return;
        }
        if ((source.usage() & GpuTexture.USAGE_COPY_SRC) == 0) {
            disable("the main framebuffer can't be copied");
            return;
        }
        try {
            RenderSystem.getDevice().createCommandEncoder()
                    .copyTextureToTexture(source, target, 0, 0, 0, 0, 0, source.getWidth(0), source.getHeight(0));
            captured = true;
        } catch (RuntimeException e) {
            disable(e.toString());
        }
    }

    private static void disable(String reason) {
        disabled = true;
        captured = false;
        Glassify.LOGGER.warn("Liquid glass disabled: {}", reason);
    }

    private static final class BackdropTexture implements TextureHandle {
        private GpuTexture texture;
        private GpuTextureView view;
        private GpuSampler sampler;

        @Override
        public GpuTextureView textureView() {
            return view;
        }

        @Override
        public GpuSampler sampler() {
            return sampler;
        }

        boolean resize(GpuTexture source) {
            int width = source.getWidth(0);
            int height = source.getHeight(0);
            if (texture != null && texture.getWidth(0) == width && texture.getHeight(0) == height
                    && texture.getFormat() == source.getFormat()) {
                return false;
            }
            if (view != null) {
                view.close();
                view = null;
            }
            if (texture != null) {
                texture.close();
                texture = null;
            }
            GpuDevice device = RenderSystem.getDevice();
            texture = device.createTexture(() -> "glassify backdrop",
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, source.getFormat(), width, height, 1, 1);
            view = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            return true;
        }
    }
}
