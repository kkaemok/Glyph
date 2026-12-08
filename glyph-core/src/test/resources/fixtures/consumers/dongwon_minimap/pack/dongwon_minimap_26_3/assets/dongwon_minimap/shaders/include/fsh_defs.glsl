// Dongwon minimap: fragment declarations. Original code (Phase 1).
#ifndef DW_MM_FSH_DEFS_GLSL
#define DW_MM_FSH_DEFS_GLSL
#include <dongwon_minimap:config.glsl>
#include <dongwon_minimap:layout.glsl>

layout(location = 4) flat in ivec4 mmA;
layout(location = 5) flat in ivec4 mmB;
layout(location = 6) in vec2 mmLocal;
layout(location = 7) flat in vec4 mmCam;
layout(location = 8) flat in vec4 mmBasis;

int mm_fmod(int a, int m) { return ((a % m) + m) % m; }

float mm_tri(vec2 p, vec2 a, vec2 b, vec2 c) {
    float d1 = (p.x - b.x) * (a.y - b.y) - (a.x - b.x) * (p.y - b.y);
    float d2 = (p.x - c.x) * (b.y - c.y) - (b.x - c.x) * (p.y - c.y);
    float d3 = (p.x - a.x) * (c.y - a.y) - (c.x - a.x) * (p.y - a.y);
    bool neg = d1 < 0.0 || d2 < 0.0 || d3 < 0.0, pos = d1 > 0.0 || d2 > 0.0 || d3 > 0.0;
    return (neg && pos) ? 0.0 : 1.0;
}

vec4 mm_shade_map() {
    vec2 off = mmLocal * float(mmA.z);                              // cells, x right, y up
    vec2 w = mmCam.xy + off.x * mmBasis.xy + off.y * mmBasis.zw;    // cells relative to the window centre
    ivec2 ci = ivec2(floor(w));
    vec4 c;
    if (ci.x < -64 || ci.x > 63 || ci.y < -63 || ci.y > 63) {
        c = vec4(MM_BG_RGB, 1.0);                                   // outside the server window
    } else {
        ivec2 t = ivec2(mm_fmod(mmB.z + ci.x, 128), 1 + mm_fmod(mmB.w + ci.y, 127));
        c = texelFetch(Sampler0, mmB.xy + t, 0);
        if (c.a < 0.5) c = vec4(MM_UNLOADED_RGB, 1.0);              // not sampled yet / void
        c.a = 1.0;
    }
    float px = MM_BORDER_PX * 2.0 / mmCam.z;
    if (abs(mmLocal.x) > 1.0 - px || abs(mmLocal.y) > 1.0 - px) c = vec4(MM_BORDER_RGB, 1.0);
    return c;
}

// Player marker drawn procedurally inside its quad. Returns alpha 0 outside the shape.
vec4 mm_shade_self() {
    vec2 p = mmLocal;
#if MM_PLAYER_STYLE == 1
    // Notched arrowhead pointing along mmCam.xy (screen space, y up); the outline is the same shape scaled up.
    vec2 d = normalize(mmCam.xy), n = vec2(-d.y, d.x);
    for (int k = 0; k < 2; k++) {
        float s = k == 0 ? 0.72 : 1.0;
        vec2 tip = d * 0.95 * s, l = (-d * 0.75 + n * 0.62) * s, r = (-d * 0.75 - n * 0.62) * s, notch = -d * 0.32 * s;
        if (mm_tri(p, tip, l, notch) > 0.5 || mm_tri(p, tip, notch, r) > 0.5)
            return vec4(k == 0 ? MM_PLAYER_RGB : MM_PLAYER_OUTLINE_RGB, 1.0);
    }
#elif MM_PLAYER_STYLE == 2
    float r = length(p);
    if (r < 0.55) return vec4(MM_PLAYER_RGB, 1.0);
    if (r < 0.8) return vec4(MM_PLAYER_OUTLINE_RGB, 1.0);
#endif
    return vec4(0.0);
}
#endif
