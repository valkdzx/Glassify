package dev.valkdz.glassify.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import dev.valkdz.glassify.Glassify;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

/**
 * A copy of the rendered world, taken right before the GUI is drawn (see GameRendererMixin), so the
 * liquid glass shader can refract and blur what is behind the island without sampling the target it draws into.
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

    /**
     * Called while the HUD is extracted, before the frame is drawn. Makes sure the texture matches the window
     * size (resizing here, never during drawing, so the GUI never holds a closed texture) and asks for a copy.
     * @return true when the backdrop holds a usable image.
     */
    public static boolean prepare() {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GpuTexture source = main.getColorTexture();
        if (source == null) {
            return false;
        }
        if (!registered) {
            Minecraft.getInstance().getTextureManager().register(ID, TEXTURE);
            registered = true;
        }
        if (TEXTURE.resize(source)) {
            captured = false;
        }
        requested = true;
        return captured;
    }

    /** Called by the mixin between world rendering and GUI rendering. */
    public static void capture() {
        if (!requested) {
            return;
        }
        requested = false;
        GpuTexture source = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
        GpuTexture target = TEXTURE.gpuTexture();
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

    /** The island then keeps using the flat glass look. */
    private static void disable(String reason) {
        disabled = true;
        captured = false;
        Glassify.LOGGER.warn("Liquid glass disabled: {}", reason);
    }

    private static final class BackdropTexture extends AbstractTexture {
        GpuTexture gpuTexture() {
            return texture;
        }

        /** @return true when the texture had to be (re)created. */
        boolean resize(GpuTexture source) {
            int width = source.getWidth(0);
            int height = source.getHeight(0);
            if (texture != null && texture.getWidth(0) == width && texture.getHeight(0) == height
                    && texture.getFormat() == source.getFormat()) {
                return false;
            }
            // Closed by hand: AbstractTexture.releaseTextures() only exists since 26.2.
            if (textureView != null) {
                textureView.close();
                textureView = null;
            }
            if (texture != null) {
                texture.close();
                texture = null;
            }
            GpuDevice device = RenderSystem.getDevice();
            texture = device.createTexture(() -> "glassify backdrop",
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, source.getFormat(), width, height, 1, 1);
            textureView = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            return true;
        }
    }
}
