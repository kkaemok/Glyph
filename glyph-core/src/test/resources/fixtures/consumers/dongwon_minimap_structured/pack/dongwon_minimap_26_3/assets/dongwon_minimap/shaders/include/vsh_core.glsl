// Dongwon minimap: vertex functions shared by every host. Original code.
// Included at file scope of minecraft:core/text.vsh in the world and see-through variants, after the host has
// declared Globals, Sampler0, the vertex inputs and the varyings mmA..mmBasis (locations 4..8):
//  - standalone and Glyph before 2.0: by vsh_defs.glsl;
//  - Glyph 2.0 structured extension: by Glyph's VERTEX_DECLARATIONS stage, which declares the rest itself.
#ifndef DW_MM_VSH_CORE_GLSL
#define DW_MM_VSH_CORE_GLSL

#include <dongwon_minimap:config.glsl>
#include <dongwon_minimap:palette.glsl>
#include <dongwon_minimap:layout.glsl>

int mm_mod(int a, int m) { return ((a % m) + m) % m; }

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

// What mm_detect() found for the current vertex; read by mm_place().
int mmCorner;     // map quad: texture corner 0..3, or -1
ivec2 mmOrg;      // map quad: texel origin of the 128x128 map texture
int mmMarker;     // marker glyph: sprite corner 0..3, or -1
ivec2 mmMOrg;     // marker glyph: texel origin of the 16x16 sprite

// Whether the current vertex belongs to a minimap quad: a map texture whose origin carries the header magic,
// or a marker sprite with the signature texel at its top-left.
bool mm_detect() {
    ivec2 mmTs = textureSize(Sampler0, 0);
    ivec2 mmUv = ivec2(round(UV0 * vec2(mmTs)));
    mmCorner = -1; mmOrg = ivec2(0); mmMarker = -1; mmMOrg = ivec2(0);

    // ---- map quad: the vertex is the texture corner whose origin carries the header magic
    if (mmTs.x >= 128 && mmTs.y >= 128) {
        for (int c = 0; c < 4; c++) {
            ivec2 o = mmUv - ivec2(c & 1, c >> 1) * 128;
            if (any(lessThan(o, ivec2(0))) || any(greaterThan(o + ivec2(127), mmTs - 1))) continue;
            if (mm_digit(o) == 10 && mm_digit(o + ivec2(1, 0)) == 5 && mm_digit(o + ivec2(2, 0)) == 12
                    && mm_digit(o + ivec2(3, 0)) == 3 && mm_digit(o + ivec2(4, 0)) == MM_HEADER_VERSION) {
                mmCorner = c; mmOrg = o; break;
            }
        }
    }

    // ---- marker glyph: 16x16 sprite with the magic texel at its top-left
    if (mmCorner < 0) {
        for (int c = 0; c < 4; c++) {
            ivec2 o = mmUv - ivec2(c & 1, c >> 1) * 16;
            if (any(lessThan(o, ivec2(0))) || any(greaterThan(o + ivec2(1, 0), mmTs - 1))) continue;
            if (mm_is_rgb(o, MM_MARKER_MAGIC)) { mmMarker = c; mmMOrg = o; break; }
        }
    }
    return mmCorner >= 0 || mmMarker >= 0;
}

// For a vertex mm_detect() accepted: writes mmA..mmBasis and returns the vertex's clip-space position.
vec4 mm_place() {
    vec4 mmClip;
    vec3 mmR = mm_rect();
    vec2 mmH = mm_heading();
    vec2 mmRight = vec2(-mmH.y, mmH.x);
    vec3 mmFrac = MM_CAM_SIGN * CameraOffset;

    if (mmCorner >= 0) {
        int scaleExp = mm_digit(mmOrg + ivec2(5, 0));
        int flags = mm_digit(mmOrg + ivec2(6, 0));
        int cu = 0, cv = 0;
        for (int i = 0; i < 8; i++) {
            cu = (cu << 4) | mm_digit(mmOrg + ivec2(8 + i, 0));
            cv = (cv << 4) | mm_digit(mmOrg + ivec2(16 + i, 0));
        }
        int s = 1 << scaleExp;
        // Viewer position relative to the window centre cell, exact integer part plus fraction,
        // so precision holds far from the origin.
        vec2 rel = (vec2(CameraBlockPos.xz - ivec2(cu, cv) * s) + mmFrac.xz) / float(s);
        ivec2 cc = ivec2(mmCorner & 1, mmCorner >> 1);
        mmClip = mm_ndc(mmR.xy + vec2(cc) * mmR.z, MM_DEPTH);
        mmLocal = vec2(float(cc.x) * 2.0 - 1.0, 1.0 - float(cc.y) * 2.0);
        mmA = ivec4(1, flags, int(MM_RADIUS), scaleExp);
        mmB = ivec4(mmOrg, cu, cv);
        mmCam = vec4(rel, mmR.z, 0.0);
        mmBasis = (flags & 1) != 0 ? vec4(mmRight, mmH) : vec4(1.0, 0.0, 0.0, -1.0);
    } else {
        ivec3 data = ivec3(round(texelFetch(Sampler0, mmMOrg + ivec2(1, 0), 0).rgb * 255.0)); // icon, scale exp, rotate
        int s = 1 << data.g;
        bool mmSelfM = data.r == MM_SELF_ICON;
        vec2 cells;
        if (mmSelfM) {
            // The self glyph rides the player at ~zero scale: its camera-relative Position is the
            // player's true offset from the camera (third person, spectating).
            cells = Position.xz / float(s);
        } else {
            // Marker position from the glyph colour: 12 bits per axis in units of s/16 blocks.
            ivec3 col = ivec3(round(Color.rgb * 255.0));
            vec2 mmM = vec2(float((col.r << 4) | (col.g >> 4)), float(((col.g & 15) << 8) | col.b));
            vec2 cam = vec2(float(mm_mod(CameraBlockPos.x, 256 * s)), float(mm_mod(CameraBlockPos.z, 256 * s))) * 16.0 / float(s)
                    + mmFrac.xz * 16.0 / float(s);
            vec2 d = mod(mmM - cam + 2048.0, 4096.0) - 2048.0;
            cells = d / 16.0;
        }
        vec2 scr = data.b != 0 ? vec2(dot(cells, mmRight), dot(cells, mmH)) : vec2(cells.x, -cells.y); // x right, y up
        vec2 local = scr / MM_RADIUS;
        float m = max(abs(local.x), abs(local.y));
        bool off = m > 0.94;
        if (off) local *= 0.94 / m;
        ivec2 cc = ivec2(mmMarker & 1, mmMarker >> 1);
        float icon = floor(mmR.z * (mmSelfM ? MM_PLAYER_FRAC : MM_MARKER_FRAC));
        vec2 centre = mmR.xy + vec2(0.5 * mmR.z) + vec2(local.x, -local.y) * 0.5 * mmR.z;
        mmClip = mm_ndc(floor(centre - 0.5 * icon) + vec2(cc) * icon, MM_DEPTH + (mmSelfM ? 0.00002 : 0.00001));
        mmLocal = vec2(float(cc.x) * 2.0 - 1.0, 1.0 - float(cc.y) * 2.0);
        mmA = ivec4(2, (off ? 1 : 0) | (mmSelfM ? 2 : 0), data.r, data.g);
        mmB = ivec4(mmMOrg, 0, 0);
        vec2 dir = data.b != 0 ? vec2(0.0, 1.0) : vec2(mmH.x, -mmH.y); // arrow direction on screen, y up
        mmCam = vec4(dir, icon, 0.0);
    }
    return mmClip;
}

#endif
