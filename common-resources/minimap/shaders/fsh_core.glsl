// Glyph minimap: fragment functions of the built-in minimap shader extension (GLYPH_MINIMAP.md).
// Included at file scope of minecraft:core/text.fsh by the FRAGMENT_DECLARATIONS stage, after the varyings
// mmA..mmBasis are declared. `NS` below is replaced by Glyph's configured namespace when the pack is generated.
#ifndef MM_FSH_CORE_GUARD
#define MM_FSH_CORE_GUARD
#include <NS:minimap/config.glsl>
#include <NS:minimap/layout.glsl>

// Floored modulo. GLSL leaves % undefined for negative operands (Mesa's OpenGL path treats them as unsigned),
// so % only ever sees non-negative values here.
int mm_fmod(int a, int m) { return a >= 0 ? a % m : m - 1 - (-a - 1) % m; }

// Definition index written by mm_place() into mmCam.w.
int mm_def() { return clamp(int(mmCam.w + 0.5), 0, MM_DEFS - 1); }

float mm_tri(vec2 p, vec2 a, vec2 b, vec2 c) {
    float d1 = (p.x - b.x) * (a.y - b.y) - (a.x - b.x) * (p.y - b.y);
    float d2 = (p.x - c.x) * (b.y - c.y) - (b.x - c.x) * (p.y - c.y);
    float d3 = (p.x - a.x) * (c.y - a.y) - (c.x - a.x) * (p.y - a.y);
    bool neg = d1 < 0.0 || d2 < 0.0 || d3 < 0.0, pos = d1 > 0.0 || d2 > 0.0 || d3 > 0.0;
    return (neg && pos) ? 0.0 : 1.0;
}

// Returns alpha 0 for fragments outside a circular minimap; the caller discards them.
vec4 mm_shade_map(int d) {
    float px = MM_BORDER_PX[d] * 2.0 / mmCam.z;
    bool circle = MM_SHAPE[d] == 1;
    float r = length(mmLocal);
    if (circle && r > 1.0) return vec4(0.0);
    vec2 off = mmLocal * float(mmA.z);                              // cells, x right, y up
    vec2 w = mmCam.xy + off.x * mmBasis.xy + off.y * mmBasis.zw;    // cells relative to the window centre
    ivec2 ci = ivec2(floor(w));
    vec4 c;
    if (ci.x < -64 || ci.x > 63 || ci.y < -63 || ci.y > 63) {
        c = vec4(MM_BG_RGB[d], 1.0);                                // outside the server window
    } else {
        ivec2 t = ivec2(mm_fmod(mmB.z + ci.x, 128), 1 + mm_fmod(mmB.w + ci.y, 127));
        c = texelFetch(Sampler0, mmB.xy + t, 0);
        if (c.a < 0.5) c = vec4(MM_UNLOADED_RGB[d], 1.0);           // not sampled yet / void
        c.a = 1.0;
    }
    bool border = circle ? r > 1.0 - px : (abs(mmLocal.x) > 1.0 - px || abs(mmLocal.y) > 1.0 - px);
    if (border) c = vec4(MM_BORDER_RGB[d], 1.0);
    return c;
}

// Player marker drawn procedurally inside its quad. Returns alpha 0 outside the shape.
vec4 mm_shade_self(int d) {
    vec2 p = mmLocal;
    int style = MM_PLAYER_STYLE[d];
    if (style == 1) {
        // Notched arrowhead pointing along mmCam.xy (screen space, y up); the outline is the same shape scaled up.
        vec2 dir = normalize(mmCam.xy), n = vec2(-dir.y, dir.x);
        for (int k = 0; k < 2; k++) {
            float s = k == 0 ? 0.72 : 1.0;
            vec2 tip = dir * 0.95 * s, l = (-dir * 0.75 + n * 0.62) * s, r = (-dir * 0.75 - n * 0.62) * s, notch = -dir * 0.32 * s;
            if (mm_tri(p, tip, l, notch) > 0.5 || mm_tri(p, tip, notch, r) > 0.5)
                return vec4(k == 0 ? MM_PLAYER_RGB[d] : MM_PLAYER_OUTLINE_RGB[d], 1.0);
        }
    } else if (style == 2) {
        float r = length(p);
        if (r < 0.55) return vec4(MM_PLAYER_RGB[d], 1.0);
        if (r < 0.8) return vec4(MM_PLAYER_OUTLINE_RGB[d], 1.0);
    }
    return vec4(0.0);
}

// Colour of a minimap fragment, computed after `color = texColor * vertexColor * ColorModulator` and before the
// alpha test. Fragments that are not part of the minimap (mmA.x == 0) keep [color].
vec4 mm_shade(vec4 color) {
    if (mmA.x == 1) {
        vec4 map = mm_shade_map(mm_def());
        if (map.a < 0.5) discard;
        return map;
    }
    if (mmA.x == 2) {
        if ((mmA.y & 2) != 0) {
            vec4 self = mm_shade_self(mm_def());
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
