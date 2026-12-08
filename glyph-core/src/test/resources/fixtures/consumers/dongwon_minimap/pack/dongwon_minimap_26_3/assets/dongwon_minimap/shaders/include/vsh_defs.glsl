// Dongwon minimap: vertex declarations. Original code (Phase 1).
// Inserted at file scope of minecraft:core/text.vsh, either by the standalone patcher or through
// Glyph's GenerateOtherDefinedMethod tag. Reserved varying locations: 4..8.
#ifndef DW_MM_VSH_DEFS_GLSL
#define DW_MM_VSH_DEFS_GLSL

#include <dongwon_minimap:config.glsl>
#include <dongwon_minimap:palette.glsl>
#include <dongwon_minimap:layout.glsl>

#if !defined(IS_GUI)
// Globals only in world variants: GUI text passes of some client mods do not bind it (see Glyph's
// GLYPH_SHADER_COMPATIBILITY.md). The minimap never draws in GUI variants.
#include <minecraft:globals.glsl>
#ifndef DW_SAMPLER0_DECLARED
#define DW_SAMPLER0_DECLARED
uniform sampler2D Sampler0;
#endif
#endif

layout(location = 4) flat out ivec4 mmA;     // kind (1 map, 2 marker), flags, radius|icon, scale exponent
layout(location = 5) flat out ivec4 mmB;     // texel origin xy, window centre cell u, v
layout(location = 6) out vec2 mmLocal;       // -1..1 across the quad, x right, y up
layout(location = 7) flat out vec4 mmCam;    // map: viewer offset from the window centre (cells), side px; marker: arrow dir
layout(location = 8) flat out vec4 mmBasis;  // map: screen-right and screen-up as world (x, z)

int mm_mod(int a, int m) { return ((a % m) + m) % m; }

#if !defined(IS_GUI)
int mm_digit(ivec2 p) {
    vec4 t = texelFetch(Sampler0, p, 0);
    if (t.a < 0.99) return -1;
    ivec3 c = ivec3(round(t.rgb * 255.0));
    for (int i = 0; i < 16; i++) if (c == MM_DIGIT_RGB[i]) return i;
    return -1;
}

bool mm_is_rgb(ivec2 p, ivec3 rgb) {
    vec4 t = texelFetch(Sampler0, p, 0);
    return t.a > 0.99 && ivec3(round(t.rgb * 255.0)) == rgb;
}

// Screen rectangle of the minimap in pixels, y down: xy = top-left, z = side.
vec3 mm_rect() {
    float side = floor(ScreenSize.y * MM_SIZE_FRAC);
    return vec3(ScreenSize.x - floor(ScreenSize.y * MM_MARGIN_RIGHT) - side, floor(ScreenSize.y * MM_MARGIN_TOP), side);
}

vec4 mm_ndc(vec2 px, float depth) {
    return vec4(px.x / ScreenSize.x * 2.0 - 1.0, 1.0 - px.y / ScreenSize.y * 2.0, depth, 1.0);
}

// Heading on the ground plane from the view matrix (world x, z): forward when looking ahead,
// camera-up when looking straight down or up.
vec2 mm_heading() {
    mat3 r = mat3(ModelViewMat);
    vec3 fwd = -vec3(r[0][2], r[1][2], r[2][2]);
    vec3 up = vec3(r[0][1], r[1][1], r[2][1]);
    vec2 h = length(fwd.xz) > 0.05 ? fwd.xz : up.xz * (fwd.y < 0.0 ? 1.0 : -1.0);
    return length(h) > 1e-4 ? normalize(h) : vec2(0.0, -1.0);
}
#endif

#endif
