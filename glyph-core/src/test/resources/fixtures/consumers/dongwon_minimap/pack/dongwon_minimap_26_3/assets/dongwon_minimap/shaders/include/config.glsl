// Dongwon minimap: fixed protocol constants (docs/SHADER-CONTRACT.md). Original code.
#ifndef DW_MM_CONFIG_GLSL
#define DW_MM_CONFIG_GLSL
#define MM_CAM_SIGN (-1.0)      // camera = CameraBlockPos + MM_CAM_SIGN * CameraOffset (Phase 0, E1)
#define MM_DEPTH 0.9999         // NDC depth of the minimap (26.3 uses reversed depth: larger is nearer)
#define MM_HEADER_VERSION 2
#define MM_SELF_ICON 4
#define MM_NO_FOG (-1.0e6)      // vertex distance that is below every fog start, including underwater
const ivec3 MM_MARKER_MAGIC = ivec3(233, 17, 201);
#endif
