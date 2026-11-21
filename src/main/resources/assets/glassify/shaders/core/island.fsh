#version 330

// Glassify island shapes. One file, four modes picked by a define on the pipeline:
//   MODE_GLASS    stadium with glass shading (body tint, top sheen, light rim)
//   MODE_SHADOW   soft blurred stadium, drawn on a quad SHADOW_MARGIN px larger than the shape
//   MODE_SOLID    plain anti-aliased stadium (visualizer bars, progress line)
//   MODE_TEXTURE  texture masked to a rounded square (album artwork)
//   MODE_LIQUID   refracting, blurred, lit glass over a copy of the world
// Shapes come from a signed distance field in screen pixels. The quad size in pixels is recovered
// from the UV derivatives, so no extra uniforms are needed and edges stay smooth at any GUI scale.

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

#moj_import <glassify:island_body.glsl>
