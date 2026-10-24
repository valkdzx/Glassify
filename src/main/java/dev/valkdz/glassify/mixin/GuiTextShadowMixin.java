package dev.valkdz.glassify.mixin;

import dev.valkdz.glassify.client.util.UiFont;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A soft shadow under text drawn with Glassify's Inter font: the same text in half-transparent black, one screen
 * pixel down and right. Vanilla's shadow is a whole GUI pixel (3-4 screen pixels) and looks smeared on Inter,
 * but without any shadow white text gets lost on bright liquid glass.
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class GuiTextShadowMixin {
    @Unique
    private boolean glassify$inShadow;

    @Inject(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V", at = @At("HEAD"))
    private void glassify$softShadow(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow,
                                     CallbackInfo ci) {
        if (glassify$inShadow || shadow || !UiFont.isInter(font) || (color >>> 24) == 0) {
            return;
        }
        GuiGraphicsExtractor graphics = (GuiGraphicsExtractor) (Object) this;
        float pixel = 1f / (float) Minecraft.getInstance().getWindow().getGuiScale();
        int shadowColor = Math.round((color >>> 24) * 0.45f) << 24;
        glassify$inShadow = true;
        try {
            graphics.pose().pushMatrix();
            graphics.pose().translate(pixel, pixel);
            graphics.text(font, text, x, y, shadowColor, false);
            graphics.pose().popMatrix();
        } finally {
            glassify$inShadow = false;
        }
    }
}
