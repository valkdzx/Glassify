#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.3 header of the island shader: explicit locations and the reordered DynamicTransforms block, as in
// the vanilla 26.3 GUI shaders. The shader itself is shared (include/island_body.glsl).

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

#include <glassify:island_body.glsl>
