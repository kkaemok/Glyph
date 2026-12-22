#version 330
#extension GL_ARB_separate_shader_objects : require
#CreateConstant

#ifndef AFFECTED_BY_FOG_AND_LIGHT
#define IS_GUI
#endif

#ifdef AFFECTED_BY_FOG_AND_LIGHT
#include <minecraft:fog.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#ifdef AFFECTED_BY_FOG_AND_LIGHT
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

#GlyphDeclarations
#GenerateOtherDefinedMethod

// An exempt fragment must still pass through accumulation on 26.4.
#ifdef AFFECTED_BY_FOG_AND_LIGHT
vec4 glyphWorldFog(vec4 color) {
    #GlyphFragmentFog
    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef AFFECTED_BY_FOG_AND_LIGHT
    color = glyphWorldFog(color);
    #endif
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif
    return color;
}

void main() {
    #ifdef IS_GRAYSCALE
    vec4 texColor = texture(Sampler0, texCoord0).rrrr;
    #else
    vec4 texColor = texture(Sampler0, texCoord0);
    #endif

    vec4 color = texColor * vertexColor * ColorModulator;

    #GlyphFragmentShade
    #GenerateOtherMainMethod
    if (color.a < 0.1) {
        discard;
    }

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
