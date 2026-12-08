// Dongwon minimap: fragment functions shared by every host. Original code (Phase 1).
// Included at file scope of minecraft:core/text.fsh after the varyings mmA..mmBasis are declared:
// by fsh_defs.glsl (standalone, Glyph before 2.0) or by Glyph 2.0's FRAGMENT_DECLARATIONS stage.
#ifndef DW_MM_FSH_CORE_GLSL
#define DW_MM_FSH_CORE_GLSL
#include <dongwon_minimap:config.glsl>
#include <dongwon_minimap:layout.glsl>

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

// Colour of a minimap fragment, computed after `color = texColor * vertexColor * ColorModulator` and before the
// alpha test. Fragments that are not part of the minimap (mmA.x == 0) keep [color].
vec4 mm_shade(vec4 color) {
    if (mmA.x == 1) return mm_shade_map();
    if (mmA.x == 2) {
        if ((mmA.y & 2) != 0) {
            vec4 self = mm_shade_self();
            if (self.a < 0.5) discard;
            return self;
        }
        ivec2 mmT = ivec2(floor(texCoord0 * vec2(textureSize(Sampler0, 0))));
        if (mmT.y == mmB.y) discard;                       // the sprite's data row is never drawn
        vec4 sprite = texture(Sampler0, texCoord0);
        if ((mmA.y & 1) != 0) sprite.rgb *= 0.7;           // off-map markers are dimmed
        return sprite;
    }
    return color;
}
#endif
