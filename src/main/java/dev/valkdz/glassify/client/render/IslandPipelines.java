package dev.valkdz.glassify.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.valkdz.glassify.Glassify;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Builds the island shader pipelines. Kept apart from IslandRendering because the pipeline API differs between
 * Minecraft versions: a port can replace this one class.
 */
final class IslandPipelines {
    private IslandPipelines() {
    }

    static RenderPipeline icon(String name, int id) {
        return RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "pipeline/icon_" + name))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "core/island"))
                .withShaderDefine("MODE_ICON")
                .withShaderDefine("ICON_ID", id)
                .build());
    }

    /** Defines come in pairs: a name, then a Float value or null for a flag. */
    static RenderPipeline island(String name, String mode, Object... defines) {
        RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "pipeline/island_" + name))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "core/island"))
                .withShaderDefine(mode);
        for (int i = 0; i + 1 < defines.length; i += 2) {
            if (defines[i + 1] == null) {
                builder.withShaderDefine((String) defines[i]);
            } else {
                builder.withShaderDefine((String) defines[i], (Float) defines[i + 1]);
            }
        }
        return RenderPipelines.register(builder.build());
    }
}
