// Dongwon minimap: vertex main body. Original code (Phase 1).
// Standalone: inserted at the top of main() in text.vsh; returns early for minimap vertices.
// Glyph before 2.0 (MM_HOST_GLYPH): inserted where Glyph runs GenerateOtherMainMethod, after its fog
// distances are written and before `gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0)`.
// Instead of returning, it rewrites Glyph's `pos` so that line reproduces the target position;
// every other vertex is left untouched. Glyph 2.0 calls mm_detect()/mm_place() from its own stages instead.
mmA = ivec4(0); mmB = ivec4(0); mmLocal = vec2(0.0); mmCam = vec4(0.0); mmBasis = vec4(0.0);
#if !defined(IS_GUI)
if (mm_detect()) {
    vec4 mmClip = mm_place();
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
#endif
