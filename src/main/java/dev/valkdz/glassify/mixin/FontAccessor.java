package dev.valkdz.glassify.mixin;

import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The glyph provider behind a Font, so {@link dev.valkdz.glassify.client.util.UiFont} can wrap it. */
@Mixin(Font.class)
public interface FontAccessor {
    @Accessor("provider")
    Font.Provider glassify$provider();
}
