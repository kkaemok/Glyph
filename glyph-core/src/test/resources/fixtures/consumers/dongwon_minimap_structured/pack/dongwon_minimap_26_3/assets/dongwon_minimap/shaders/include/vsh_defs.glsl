// Dongwon minimap: vertex declarations. Original code (Phase 1).
// Inserted at file scope of minecraft:core/text.vsh by the standalone patcher, or by Glyph releases before 2.0
// through the GenerateOtherDefinedMethod tag. Glyph 2.0 declares these itself and includes vsh_core.glsl directly.
// Reserved varying locations: 4..8.
#ifndef DW_MM_VSH_DEFS_GLSL
#define DW_MM_VSH_DEFS_GLSL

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

#if !defined(IS_GUI)
#include <dongwon_minimap:vsh_core.glsl>
#endif

#endif
