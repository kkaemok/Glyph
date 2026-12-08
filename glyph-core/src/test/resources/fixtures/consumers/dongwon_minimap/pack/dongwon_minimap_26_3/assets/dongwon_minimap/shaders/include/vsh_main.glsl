// Dongwon minimap: vertex main body. Original code (Phase 1).
// Standalone: inserted at the top of main() in text.vsh; returns early for minimap vertices.
// Glyph host (MM_HOST_GLYPH): inserted where Glyph runs GenerateOtherMainMethod, after its fog
// distances are written and before `gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0)`.
// Instead of returning, it rewrites Glyph's `pos` so that line reproduces the target position;
// every other vertex is left untouched.
mmA = ivec4(0); mmB = ivec4(0); mmLocal = vec2(0.0); mmCam = vec4(0.0); mmBasis = vec4(0.0);
#if !defined(IS_GUI)
{
    ivec2 mmTs = textureSize(Sampler0, 0);
    ivec2 mmUv = ivec2(round(UV0 * vec2(mmTs)));
    bool mmHit = false;
    vec4 mmClip = vec4(0.0);

    // ---- map quad: the vertex is the texture corner whose origin carries the header magic
    int mmCorner = -1;
    ivec2 mmOrg = ivec2(0);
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
    int mmMarker = -1;
    ivec2 mmMOrg = ivec2(0);
    if (mmCorner < 0) {
        for (int c = 0; c < 4; c++) {
            ivec2 o = mmUv - ivec2(c & 1, c >> 1) * 16;
            if (any(lessThan(o, ivec2(0))) || any(greaterThan(o + ivec2(1, 0), mmTs - 1))) continue;
            if (mm_is_rgb(o, MM_MARKER_MAGIC)) { mmMarker = c; mmMOrg = o; break; }
        }
    }

    if (mmCorner >= 0 || mmMarker >= 0) {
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
        mmHit = true;
    }

    if (mmHit) {
        texCoord0 = UV0;
        vertexColor = vec4(1.0);
#if !defined(IS_SEE_THROUGH)
        // Below every fog start (vanilla linear_fog_value returns 0 for distance <= start), so neither
        // environmental fog (water, lava, blindness) nor render-distance fog tints the minimap.
        sphericalVertexDistance = MM_NO_FOG;
        cylindricalVertexDistance = MM_NO_FOG;
#endif
#ifdef MM_HOST_GLYPH
        vec4 mmWorld = inverse(ProjMat * ModelViewMat) * mmClip;
        pos = mmWorld.xyz / mmWorld.w;
#else
        gl_Position = mmClip;
        return;
#endif
    }
}
#endif
