package dev.valkdz.glassify.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.valkdz.glassify.Glassify;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.GuiRenderPipelineVariant;
import net.minecraft.resources.Identifier;

/**
 * 26.4 version: pipelines are no longer registered from a GUI snippet. They are built like the vanilla textured
 * GUI pipeline (position_tex_color vertex shader, projection, dynamic transforms and one sampler) and wrapped in a
 * GuiPipeline, which is what GuiGraphicsExtractor.blit takes now.
 */
final class IslandPipelines {
    private IslandPipelines() {
    }

    static GuiPipeline icon(String name, int id) {
        RenderPipeline pipeline = builder("pipeline/icon_" + name)
                .withShaderDefine("MODE_ICON")
                .withShaderDefine("ICON_ID", id)
                .build();
        return GuiPipeline.of(() -> pipeline);
    }

    /** Defines come in pairs: a name, then a Float value or null for a flag. */
    static GuiPipeline island(String name, String mode, Object... defines) {
        RenderPipeline.Builder builder = builder("pipeline/island_" + name).withShaderDefine(mode);
        for (int i = 0; i + 1 < defines.length; i += 2) {
            if (defines[i + 1] == null) {
                builder.withShaderDefine((String) defines[i]);
            } else {
                builder.withShaderDefine((String) defines[i], (Float) defines[i + 1]);
            }
        }
        RenderPipeline pipeline = builder.build();
        return GuiPipeline.of(() -> pipeline);
    }

    private static RenderPipeline.Builder builder(String location) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withColorTargetState(GuiRenderPipelineVariant.TEXTURED.colorTargetState())
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withVertexShader("core/position_tex_color")
                .withFragmentShader(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "core/island"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withLocation(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, location));
    }
}
