// Dongwon minimap: fragment declarations. Original code (Phase 1).
// Inserted at file scope of minecraft:core/text.fsh by the standalone patcher, or by Glyph releases before 2.0
// through the GenerateOtherDefinedMethod tag. Glyph 2.0 declares the varyings itself and includes fsh_core.glsl.
#ifndef DW_MM_FSH_DEFS_GLSL
#define DW_MM_FSH_DEFS_GLSL

layout(location = 4) flat in ivec4 mmA;
layout(location = 5) flat in ivec4 mmB;
layout(location = 6) in vec2 mmLocal;
layout(location = 7) flat in vec4 mmCam;
layout(location = 8) flat in vec4 mmBasis;

#include <dongwon_minimap:fsh_core.glsl>
#endif
