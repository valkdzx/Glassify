#version 330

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
