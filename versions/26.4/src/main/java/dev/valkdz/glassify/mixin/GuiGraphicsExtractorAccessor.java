package dev.valkdz.glassify.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 26.4 only: widgets read the mouse from the extractor, so ScaledScreen has to rewrite it (see GuiMouse). */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiGraphicsExtractorAccessor {
    @Accessor("mouseX")
    int glassify$mouseX();

    @Accessor("mouseY")
    int glassify$mouseY();

    @Mutable
    @Accessor("mouseX")
    void glassify$setMouseX(int mouseX);

    @Mutable
    @Accessor("mouseY")
    void glassify$setMouseY(int mouseY);
}
